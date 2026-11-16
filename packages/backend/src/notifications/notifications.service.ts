import { AppError, ErrorCodes } from '@timeleaf/shared';
import * as repo from './notifications.repo.js';
import { dispatchPushToUser } from './ntfy.js';
import { getEvent } from '../events/events.service.js';
import { getTask } from '../tasks/tasks.service.js';
import { notificationPushTags } from './notification-target.js';

function safeFallbackPayload(notification: repo.DbNotification): Record<string, unknown> {
  const payload: Record<string, unknown> = {};
  if (notification.calendar_reminder) {
    payload.calendar_reminder = true;
    payload.occurrence_start = notification.occurrence_start?.toISOString()
      ?? notification.payload.occurrence_start;
    payload.confirmed_at = notification.confirmed_at?.toISOString() ?? notification.confirmed_at;
    payload.next_reminder_at = notification.next_reminder_at?.toISOString() ?? notification.next_reminder_at;
  }
  return payload;
}

export async function projectNotifications(notifications: repo.DbNotification[], userId: string) {
  const projected = [];
  for (const notification of notifications) {
    if (notification.reference_type !== 'event' && notification.reference_type !== 'task') {
      projected.push(notification);
      continue;
    }
    const target = notification.reference_type === 'event'
      ? await getEvent(notification.reference_id, userId).catch(() => null)
      : await getTask(notification.reference_id, userId).catch(() => null);
    if (!target) {
      projected.push({ ...notification, payload: safeFallbackPayload(notification), target_unavailable: true });
      continue;
    }

    const occurrenceStart = notification.occurrence_start?.toISOString()
      ?? notification.payload.occurrence_start;
    projected.push({ ...notification, payload: {
      ...notification.payload,
      title: target.title,
      ...(occurrenceStart ? { occurrence_start: occurrenceStart } : {}),
      ...(notification.calendar_reminder ? {
        calendar_reminder: true,
        confirmed_at: notification.confirmed_at,
        next_reminder_at: notification.next_reminder_at,
      } : {}),
    } });
  }
  return projected;
}

const NOTIFICATION_MESSAGES: Record<string, { title: string; message: string }> = {
  invite: { title: 'Calendar Invite', message: 'You have been invited to a shared calendar' },
  reminder: { title: 'Reminder', message: 'You have an upcoming event' },
  update: { title: 'Calendar Update', message: 'A shared calendar has been updated' },
};

const DEFAULT_NOTIFICATION_MESSAGE = { title: 'TimeLeaf', message: 'You have a new notification' };

export async function listNotifications(userId: string) {
  return projectNotifications(await repo.listNotifications(userId), userId);
}

export async function markRead(id: string, userId: string) {
  const notification = await repo.markNotificationRead(id, userId);
  if (!notification) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Notification not found', 404);
  const [projected] = await projectNotifications([notification], userId);
  if (!projected) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Notification not found', 404);
  return projected;
}

export async function createAndDispatch(params: Parameters<typeof repo.createNotification>[0]): Promise<Awaited<ReturnType<typeof repo.createNotification>>> {
  const notification = await repo.createNotification(params);

  // Best-effort push notification via UnifiedPush/ntfy. Dispatches to every
  // registered device endpoint for the user; per-endpoint failures are
  // logged but never thrown so notification creation always succeeds.
  const { title, message } = NOTIFICATION_MESSAGES[notification.type] ?? DEFAULT_NOTIFICATION_MESSAGE;
  await dispatchPushToUser(notification.user_id, {
    title,
    message,
    priority: 3,
    tags: notificationPushTags(notification),
  });

  return notification;
}
