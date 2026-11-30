const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

interface NotificationTargetMetadata {
  id?: string;
  user_id?: string;
  reference_type?: string;
  reference_id?: string;
  type?: string;
  payload?: Record<string, unknown>;
  occurrence_start?: Date | string | null;
  trigger_at?: Date | string | null;
}

function isUuid(value: unknown): value is string {
  return typeof value === 'string' && UUID_PATTERN.test(value);
}

function occurrenceIso(value: unknown): string | null {
  if (value instanceof Date) return Number.isNaN(value.getTime()) ? null : value.toISOString();
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}T/.test(value)) return null;
  const parsed = new Date(value);
  return Number.isNaN(parsed.getTime()) ? null : parsed.toISOString();
}

export function notificationPushTags(notification: NotificationTargetMetadata): string[] {
  const tags: string[] = [];
  if (isUuid(notification.id)) tags.push(`notification:${notification.id}`);
  if (isUuid(notification.user_id)) tags.push(`account:${notification.user_id}`);
  if (typeof notification.type === 'string' && /^[a-z_]{1,32}$/.test(notification.type)) {
    tags.push(`type:${notification.type}`);
  }
  const referenceType = notification.reference_type;
  if (
    (referenceType === 'event' || referenceType === 'task' || referenceType === 'calendar')
    && isUuid(notification.reference_id)
  ) {
    tags.push(`target:${referenceType}`, `${referenceType}:${notification.reference_id}`);
  }
  const inviteId = notification.payload?.member_id;
  if (referenceType === 'calendar' && isUuid(inviteId)) tags.push(`invite:${inviteId}`);

  const occurrence = occurrenceIso(notification.occurrence_start)
    ?? occurrenceIso(notification.payload?.occurrence_start);
  if (referenceType === 'event' && occurrence) tags.push(`occurrence:${occurrence}`);

  // Per-item reminders are also scheduled on the device. The scheduled trigger
  // instant lets a client match the push to its local alarm and show it once.
  const trigger = occurrenceIso(notification.trigger_at);
  if (
    notification.type === 'reminder'
    && (referenceType === 'event' || referenceType === 'task')
    && typeof notification.payload?.offset_min === 'number'
    && trigger
  ) {
    tags.push(`trigger:${trigger}`);
  }
  return tags;
}
