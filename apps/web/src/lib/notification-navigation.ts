export const NOTIFICATION_OPENED_EVENT = 'timeleaf:notification-opened';
export const NOTIFICATION_NAVIGATION_REQUEST_EVENT = 'timeleaf:notification-navigation-request';

export interface NotificationNavigationInput {
  id: string;
  user_id: string;
  type: string;
  reference_type: string;
  reference_id: string;
  payload: Record<string, unknown>;
  occurrence_start?: string | null;
  target_unavailable?: boolean;
}

export interface NotificationDestination {
  kind: 'event' | 'task' | 'invite' | 'calendar';
  targetId: string;
  url: string;
  occurrenceStart?: string;
  inviteId?: string;
}

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

export function isNotificationUuid(value: unknown): value is string {
  return typeof value === 'string' && UUID_PATTERN.test(value);
}

function isoInstant(value: unknown): string | undefined {
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}T/.test(value)) return undefined;
  const parsed = new Date(value);
  return Number.isNaN(parsed.getTime()) ? undefined : parsed.toISOString();
}

function notificationParams(notification: NotificationNavigationInput, userId: string) {
  return new URLSearchParams({
    notificationId: notification.id,
    notificationUser: userId,
  });
}

export function resolveNotificationDestination(
  notification: NotificationNavigationInput,
  currentUserId: string | null | undefined,
): NotificationDestination | null {
  if (!currentUserId || notification.user_id !== currentUserId || notification.target_unavailable) return null;
  if (!isNotificationUuid(notification.id) || !isNotificationUuid(notification.reference_id)) return null;

  if (notification.reference_type === 'event') {
    const rawOccurrence = notification.occurrence_start ?? notification.payload.occurrence_start;
    const occurrenceStart = isoInstant(rawOccurrence);
    if (rawOccurrence != null && !occurrenceStart) return null;
    const params = notificationParams(notification, currentUserId);
    params.set('notificationEvent', notification.reference_id);
    if (occurrenceStart) params.set('occurrenceStart', occurrenceStart);
    return {
      kind: 'event',
      targetId: notification.reference_id,
      url: `/calendar?${params.toString()}`,
      ...(occurrenceStart ? { occurrenceStart } : {}),
    };
  }

  if (notification.reference_type === 'task') {
    const params = notificationParams(notification, currentUserId);
    params.set('notificationTask', notification.reference_id);
    return { kind: 'task', targetId: notification.reference_id, url: `/tasks?${params.toString()}` };
  }

  if (notification.reference_type === 'calendar' && (notification.type === 'invite' || notification.type === 'calendar_invite')) {
    const inviteId = notification.payload.member_id;
    if (!isNotificationUuid(inviteId)) return null;
    const params = notificationParams(notification, currentUserId);
    params.set('notificationInvite', inviteId);
    params.set('notificationCalendar', notification.reference_id);
    return {
      kind: 'invite',
      targetId: notification.reference_id,
      inviteId,
      url: `/calendar?${params.toString()}`,
    };
  }

  if (notification.reference_type === 'calendar' &&
      (notification.type === 'update' || notification.type === 'calendar_membership')) {
    const params = notificationParams(notification, currentUserId);
    params.set('notificationCalendar', notification.reference_id);
    return { kind: 'calendar', targetId: notification.reference_id, url: `/calendar?${params.toString()}` };
  }

  return null;
}
