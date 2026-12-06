import { AppError, ErrorCodes } from '@timeleaf/shared';
import * as repo from './notifications.repo.js';
import { dispatchPushToUser } from './ntfy.js';
import { getEvent } from '../events/events.service.js';
import { getTask } from '../tasks/tasks.service.js';
import { notificationPushTags } from './notification-target.js';
import { listCalendarsForUser } from '../calendars/calendars.repo.js';
import { broadcastToUser } from '../sync/sse.js';

type InvitationOutcome =
  | 'pending'
  | 'accepted'
  | 'declined'
  | 'withdrawn'
  | 'deleted_calendar'
  | 'unknown';

export function broadcastNotificationChange(userId: string, notification?: repo.DbNotification): void {
  broadcastToUser(userId, {
    type: 'notification_created',
    payload: {
      action: notification ? 'created' : 'invalidate',
      ...(notification ? {
        notification_id: notification.id,
        notification_type: notification.type,
        type: notification.type,
      } : {}),
    },
  });
}

export function notificationCategory(type: string): keyof repo.NotificationPushPreferences {
  switch (type) {
    case 'new_event':
    case 'event_invite':
      return 'new_event';
    case 'event_update':
    case 'update':
      return 'event_update';
    case 'calendar_invite':
    case 'invite':
      return 'calendar_invite';
    case 'task_assignment':
      return 'task_assignment';
    case 'event_activity':
    case 'comment':
    case 'reaction':
      return 'event_activity';
    case 'calendar_membership':
    case 'event_unavailable':
      return 'calendar_membership';
    default:
      return 'reminder';
  }
}

export async function projectNotifications(notifications: repo.DbNotification[], userId: string) {
  const isUuid = (value: unknown): value is string =>
    typeof value === 'string' &&
    /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(value);
  const invitationIds = [...new Set(notifications.flatMap((notification) =>
    notification.reference_type === 'calendar' &&
    (notification.type === 'invite' || notification.type === 'calendar_invite') &&
    isUuid(notification.payload.member_id)
      ? [notification.payload.member_id]
      : [],
  ))];
  const calendarIds = [...new Set(notifications.flatMap((notification) =>
    notification.reference_type === 'calendar' &&
    (notification.type === 'invite' || notification.type === 'calendar_invite')
      ? [notification.reference_id]
      : [],
  ))];
  const eventIds = [...new Set(notifications.flatMap((notification) =>
    notification.reference_type === 'event' ? [notification.reference_id] : [],
  ))];
  const [invitationRows, deletedCalendarIds, explicitlyRevokedEventIds] = await Promise.all([
    repo.listCalendarInvitationStates(userId, invitationIds),
    repo.listDeletedCalendarIds(calendarIds),
    repo.listExplicitlyRevokedEventIds(userId, eventIds),
  ]);
  const invitationStates = new Map(invitationRows.map((state) => [state.invitation_id, state]));
  const projected = [];
  for (const notification of notifications) {
    if (notification.reference_type === 'calendar') {
      if (notification.type === 'invite' || notification.type === 'calendar_invite') {
        const invitationId = isUuid(notification.payload.member_id)
          ? notification.payload.member_id
          : null;
        const state = invitationId ? invitationStates.get(invitationId) : undefined;
        const outcome: InvitationOutcome = state?.outcome === 'accepted'
          || state?.outcome === 'declined'
          || state?.outcome === 'withdrawn'
          ? state.outcome
          : state?.outcome === 'deleted_calendar' || deletedCalendarIds.has(notification.reference_id)
            ? 'deleted_calendar'
            : state?.accepted_at
              ? 'accepted'
              : state?.outcome === 'pending' && state.member_exists
                ? 'pending'
                : 'unknown';
        projected.push({
          ...notification,
          payload: invitationId
            ? { member_id: notification.payload.member_id }
            : {},
          invitation_outcome: outcome,
          target_unavailable: outcome !== 'pending',
        });
        continue;
      }
      if (notification.type === 'calendar_membership' || notification.type === 'event_unavailable') {
        const calendars = await listCalendarsForUser(userId).catch(() => []);
        projected.push({
          ...notification,
          payload: {},
          ...(notification.type === 'event_unavailable' ||
            !calendars.some((calendar) => calendar.id === notification.reference_id)
            ? { target_unavailable: true }
            : {}),
        });
        continue;
      }
      projected.push({ ...notification, payload: {} });
      continue;
    }
    if (notification.reference_type !== 'event' && notification.reference_type !== 'task') {
      projected.push({ ...notification, payload: {} });
      continue;
    }
    if (notification.reference_type === 'event' && notification.type === 'event_unavailable') {
      const payload: Record<string, unknown> = {};
      if (typeof notification.payload.recurrence_scope === 'string') {
        payload.recurrence_scope = notification.payload.recurrence_scope;
      }
      if (typeof notification.payload.occurrence_start === 'string') {
        payload.occurrence_start = notification.payload.occurrence_start;
      }
      projected.push({
        ...notification,
        payload,
        target_unavailable: true,
        calendar_reminder: false,
        occurrence_start: null,
        next_reminder_at: null,
        confirmed_at: null,
      });
      continue;
    }
    const target = notification.reference_type === 'event'
      ? await getEvent(notification.reference_id, userId).catch(() => null)
      : await getTask(notification.reference_id, userId).catch(() => null);
    if (!target) {
      if (notification.type === 'reminder' && explicitlyRevokedEventIds.has(notification.reference_id)) continue;
      projected.push({
        ...notification,
        payload: {},
        target_unavailable: true,
        ...(notification.reference_type === 'event' ? {
          calendar_reminder: false,
          occurrence_start: null,
          next_reminder_at: null,
          confirmed_at: null,
        } : {}),
      });
      continue;
    }

    const occurrenceStart = notification.occurrence_start?.toISOString()
      ?? notification.payload.occurrence_start;
    const payload: Record<string, unknown> = {
      title: notification.reference_type === 'event' && 'visibility' in target && target.visibility === 'busy'
        ? 'Busy'
        : target.title,
    };
    if (occurrenceStart) payload.occurrence_start = occurrenceStart;
    if (notification.payload.recurrence_scope === 'series' || notification.payload.recurrence_scope === 'occurrence') {
      payload.recurrence_scope = notification.payload.recurrence_scope;
    }
    if (notification.payload.recurrence_scope === 'this_and_future') {
      payload.recurrence_scope = 'this_and_future';
    }
    if (notification.payload.series === true) payload.series = true;
    if (notification.reference_type === 'event' && 'participant' in target) {
      payload.participant = target.participant;
      payload.response_status = target.participant ? target.response_status : null;
    }
    if (notification.calendar_reminder) {
      payload.calendar_reminder = true;
      payload.confirmed_at = notification.confirmed_at?.toISOString() ?? notification.confirmed_at;
      payload.next_reminder_at = notification.next_reminder_at?.toISOString() ?? notification.next_reminder_at;
    }
    projected.push({ ...notification, payload: {
      ...payload,
    } });
  }
  return projected;
}

const NOTIFICATION_MESSAGES: Record<string, { title: string; message: string }> = {
  invite: { title: 'TimeLeaf', message: 'You have a new calendar notification' },
  calendar_invite: { title: 'TimeLeaf', message: 'You have a new calendar notification' },
  reminder: { title: 'TimeLeaf', message: 'You have an upcoming reminder' },
  update: { title: 'TimeLeaf', message: 'You have a new calendar notification' },
  new_event: { title: 'TimeLeaf', message: 'You have a new calendar notification' },
  event_update: { title: 'TimeLeaf', message: 'You have a new calendar notification' },
  task_assignment: { title: 'TimeLeaf', message: 'You have a new task notification' },
  event_activity: { title: 'TimeLeaf', message: 'You have a new calendar notification' },
  calendar_membership: { title: 'TimeLeaf', message: 'Your calendar access has changed' },
  event_unavailable: { title: 'TimeLeaf', message: 'A previously available item is no longer available' },
};

const DEFAULT_NOTIFICATION_MESSAGE = { title: 'TimeLeaf', message: 'You have a new notification' };

export async function listNotifications(userId: string) {
  const page = await repo.listNotifications(userId);
  return { ...page, items: await projectNotifications(page.items, userId) };
}

export async function listNotificationPage(userId: string, cursor?: string, limit = 50) {
  const page = await repo.listNotifications(userId, { cursor, limit });
  return { ...page, items: await projectNotifications(page.items, userId) };
}

export async function pushPreferences(userId: string) {
  return { push: await repo.getPushPreferences(userId) };
}

export async function savePushPreferences(
  userId: string,
  preferences: repo.NotificationPushPreferences,
) {
  return { push: await repo.savePushPreferences(userId, preferences) };
}

export async function shouldDispatchPush(userId: string, type: string): Promise<boolean> {
  try {
    const preferences = await repo.getPushPreferences(userId);
    return preferences[notificationCategory(type)];
  } catch {
    return false;
  }
}

export async function markRead(id: string, userId: string) {
  const notification = await repo.markNotificationRead(id, userId);
  if (!notification) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Notification not found', 404);
  const [projected] = await projectNotifications([notification], userId);
  if (!projected) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Notification not found', 404);
  broadcastNotificationChange(userId);
  return projected;
}

export async function markAllRead(userId: string): Promise<void> {
  await repo.markAllNotificationsRead(userId);
  broadcastNotificationChange(userId);
}

async function dispatchCreatedNotification(notification: repo.DbNotification): Promise<void> {
  // Best-effort push notification via UnifiedPush/ntfy. Dispatches to every
  // registered device endpoint for the user; per-endpoint failures are
  // logged but never thrown so notification creation always succeeds.
  try {
    if (notification.trigger_at <= new Date() &&
        await shouldDispatchPush(notification.user_id, notification.type)) {
      const { title, message } = NOTIFICATION_MESSAGES[notification.type] ?? DEFAULT_NOTIFICATION_MESSAGE;
      const sent = await dispatchPushToUser(notification.user_id, {
        title,
        message,
        priority: 3,
        tags: notificationPushTags(notification),
      });
      if (sent) await repo.markNotificationSent(notification.id);
    } else if (notification.trigger_at <= new Date()) {
      await repo.markNotificationSent(notification.id);
    }
  } catch {
    // A preference lookup failure must never suppress durable in-app history.
  }
}

export async function createAndDispatch(params: Parameters<typeof repo.createNotification>[0]): Promise<Awaited<ReturnType<typeof repo.createNotification>>> {
  const notification = await repo.createNotification(params);
  broadcastNotificationChange(notification.user_id, notification);
  await dispatchCreatedNotification(notification);
  return notification;
}

export async function createEventUnavailableAndDispatch(params: {
  user_id: string;
  reference_type: 'event';
  reference_id: string;
  type: 'event_unavailable';
  channel: string;
  payload: Record<string, unknown>;
  trigger_at: Date;
}): Promise<void> {
  const notification = await repo.createEventUnavailableNotification({
    user_id: params.user_id,
    reference_id: params.reference_id,
    channel: params.channel,
    payload: params.payload,
    trigger_at: params.trigger_at,
  });
  if (notification) {
    broadcastNotificationChange(notification.user_id, notification);
    await dispatchCreatedNotification(notification);
  }
}
