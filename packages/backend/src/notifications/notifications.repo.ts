import { getDb } from "../db/index.js";
import type { z } from "zod";
import type { NotificationPushPreferencesSchema } from "@timeleaf/shared";
import { AppError, ErrorCodes } from "@timeleaf/shared";

export type NotificationPushPreferences = z.infer<typeof NotificationPushPreferencesSchema>;

export const DEFAULT_PUSH_PREFERENCES: NotificationPushPreferences = {
  new_event: true,
  event_update: true,
  calendar_invite: true,
  reminder: true,
  task_assignment: true,
  event_activity: true,
  calendar_membership: true,
};

interface NotificationCursor {
  priority: 0 | 1;
  created_at: string;
  id: string;
}

function encodeCursor(cursor: NotificationCursor): string {
  return Buffer.from(JSON.stringify(cursor)).toString("base64url");
}

function decodeCursor(cursor: string | undefined): NotificationCursor | null {
  if (!cursor) return null;
  try {
    if (!/^[A-Za-z0-9_-]+$/.test(cursor)) throw new Error("invalid cursor encoding");
    const encoded = Buffer.from(cursor, "base64url");
    if (encoded.toString("base64url") !== cursor) throw new Error("non-canonical cursor encoding");
    const parsed = JSON.parse(encoded.toString("utf8")) as Partial<NotificationCursor>;
    if (!parsed || typeof parsed !== "object" ||
        Object.keys(parsed).sort().join(",") !== "created_at,id,priority") {
      throw new Error("invalid cursor shape");
    }
    if ((parsed.priority !== 0 && parsed.priority !== 1) ||
        typeof parsed.created_at !== "string" ||
        Number.isNaN(Date.parse(parsed.created_at)) ||
        new Date(parsed.created_at).toISOString() !== parsed.created_at ||
        typeof parsed.id !== "string" ||
        !/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i.test(parsed.id)) {
      throw new Error("invalid cursor");
    }
    return parsed as NotificationCursor;
  } catch {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, "Invalid notification cursor", 400);
  }
}

export interface DbNotification {
  id: string;
  user_id: string;
  reference_type: string;
  reference_id: string;
  type: string;
  channel: string;
  payload: Record<string, unknown>;
  trigger_at: Date;
  sent_at: Date | null;
  read_at: Date | null;
  delivery_claimed_at: Date | null;
  delivery_attempts: number;
  created_at: Date;
  updated_at: Date;
  calendar_reminder?: boolean;
  occurrence_start?: Date | null;
  next_reminder_at?: Date | null;
  confirmed_at?: Date | null;
}

export interface DbDueEventReminder {
  reminder_id: string;
  event_id: string;
  user_id: string;
  offset_min: number;
  title: string;
  start_at: Date;
  recurrence_rule: string | null;
  recurrence_until: Date | null;
  recurrence_exceptions: Date[] | null;
}

export interface DbEventReminderDelivery {
  id: string;
  event_reminder_id: string;
  occurrence_start: Date;
  notification_id: string | null;
  delivery_claimed_at: Date | null;
  delivery_attempts: number;
  sent_at: Date | null;
  created_at: Date;
  updated_at: Date;
}

export interface DbCalendarInvitationState {
  invitation_id: string;
  outcome: 'pending' | 'accepted' | 'declined' | 'withdrawn' | 'deleted_calendar' | 'unknown' | null;
  accepted_at: Date | null;
  member_exists: boolean;
}

export async function listCalendarInvitationStates(
  userId: string,
  invitationIds: string[],
): Promise<DbCalendarInvitationState[]> {
  if (invitationIds.length === 0) return [];
  const sql = getDb();
  return sql<DbCalendarInvitationState[]>`
    SELECT
      invitations.invitation_id,
      cio.outcome,
      cm.accepted_at,
      cm.id IS NOT NULL AS member_exists
    FROM (SELECT unnest(${invitationIds}::uuid[]) AS invitation_id) invitations
    LEFT JOIN calendar_invitation_outcomes cio
      ON cio.invitation_id = invitations.invitation_id
      AND cio.user_id = ${userId}
    LEFT JOIN calendar_members cm
      ON cm.id = invitations.invitation_id
      AND cm.user_id = ${userId}
  `;
}

export async function listDeletedCalendarIds(calendarIds: string[]): Promise<Set<string>> {
  if (calendarIds.length === 0) return new Set();
  const rows = await getDb()<{
    id: string;
  }[]>`
    SELECT id
    FROM calendars
    WHERE id = ANY(${calendarIds}::uuid[])
      AND deleted_at IS NOT NULL
  `;
  return new Set(rows.map((row) => row.id));
}

export async function listExplicitlyRevokedEventIds(userId: string, eventIds: string[]): Promise<Set<string>> {
  if (eventIds.length === 0) return new Set();
  const rows = await getDb()<{ id: string }[]>`
    SELECT e.id
    FROM events e
    JOIN calendar_access_revocations revoked
      ON revoked.calendar_id = e.calendar_id AND revoked.user_id = ${userId}
    WHERE e.id = ANY(${eventIds}::uuid[])
  `;
  return new Set(rows.map((row) => row.id));
}

export async function listNotifications(
  userId: string,
  options: { cursor?: string; limit?: number } = {},
): Promise<{ items: DbNotification[]; next_cursor: string | null }> {
  const sql = getDb();
  const cursor = decodeCursor(options.cursor);
  const limit = Math.min(Math.max(1, Math.floor(options.limit ?? 50)), 100);
  const rows = await sql<(DbNotification & { priority: 0 | 1 })[]>`
    WITH visible AS (
      SELECT n.*,
        CASE WHEN n.calendar_reminder THEN 0 ELSE 1 END AS priority
      FROM notifications n
      WHERE n.user_id = ${userId}
        AND n.created_at <= now()
        AND n.trigger_at <= now()
    )
    SELECT
      n.id, n.user_id, n.reference_type, n.reference_id, n.type, n.channel, n.payload,
      n.trigger_at, n.sent_at, n.read_at, n.delivery_claimed_at, n.delivery_attempts,
      n.created_at, n.updated_at, n.calendar_reminder, n.occurrence_start, n.next_reminder_at, n.confirmed_at,
      n.priority
    FROM visible n
    WHERE (${cursor?.priority ?? null}::integer IS NULL
      OR n.priority > ${cursor?.priority ?? null}
      OR (n.priority = ${cursor?.priority ?? null}
        AND (n.created_at, n.id) < (${cursor?.created_at ?? null}::timestamptz, ${cursor?.id ?? null}::uuid)))
    ORDER BY n.priority ASC, n.created_at DESC, n.id DESC
    LIMIT ${limit + 1}
  `;
  const hasMore = rows.length > limit;
  const pageRows = hasMore ? rows.slice(0, limit) : rows;
  const last = pageRows.at(-1);
  return {
    items: pageRows.map(({ priority: _priority, ...notification }) => notification),
    next_cursor: hasMore && last
      ? encodeCursor({ priority: last.priority, created_at: last.created_at.toISOString(), id: last.id })
      : null,
  };
}

export async function getPushPreferences(userId: string): Promise<NotificationPushPreferences> {
  const [row] = await getDb()<{ push_preferences: NotificationPushPreferences }[]>`
    SELECT push_preferences FROM user_notification_preferences WHERE user_id = ${userId}
  `;
  return { ...DEFAULT_PUSH_PREFERENCES, ...(row?.push_preferences ?? {}) };
}

export async function savePushPreferences(
  userId: string,
  preferences: NotificationPushPreferences,
): Promise<NotificationPushPreferences> {
  const [row] = await getDb()<{ push_preferences: NotificationPushPreferences }[]>`
    INSERT INTO user_notification_preferences (user_id, push_preferences)
    VALUES (${userId}, ${getDb().json(preferences as Parameters<ReturnType<typeof getDb>["json"]>[0])})
    ON CONFLICT (user_id) DO UPDATE SET
      push_preferences = EXCLUDED.push_preferences,
      updated_at = now()
    RETURNING push_preferences
  `;
  return { ...DEFAULT_PUSH_PREFERENCES, ...row.push_preferences };
}

export async function markNotificationRead(id: string, userId: string): Promise<DbNotification | null> {
  const sql = getDb();
  const rows = await sql<DbNotification[]>`
    UPDATE notifications
    SET read_at = now(), updated_at = now()
    WHERE id = ${id}
      AND user_id = ${userId}
      AND created_at <= now()
      AND trigger_at <= now()
    RETURNING
      id, user_id, reference_type, reference_id, type, channel, payload,
      trigger_at, sent_at, read_at, delivery_claimed_at, delivery_attempts,
      created_at, updated_at
  `;
  return rows[0] ?? null;
}

export async function createNotification(params: {
  user_id: string;
  reference_type: string;
  reference_id: string;
  type: string;
  channel: string;
  payload: Record<string, unknown>;
  trigger_at: Date;
  created_at?: Date;
}): Promise<DbNotification> {
  const sql = getDb();
  const rows = await sql<DbNotification[]>`
    INSERT INTO notifications (
      user_id, reference_type, reference_id, type, channel, payload, trigger_at, created_at
    )
    VALUES (
      ${params.user_id}, ${params.reference_type}, ${params.reference_id},
      ${params.type}, ${params.channel}, ${sql.json(params.payload as Parameters<typeof sql.json>[0])},
      ${params.trigger_at}, ${params.created_at ?? new Date()}
    )
    RETURNING
      id, user_id, reference_type, reference_id, type, channel, payload,
      trigger_at, sent_at, read_at, delivery_claimed_at, delivery_attempts,
      created_at, updated_at
  `;
  return rows[0];
}

export async function createEventUnavailableNotification(params: {
  user_id: string;
  reference_id: string;
  channel: string;
  payload?: Record<string, unknown>;
  trigger_at: Date;
}): Promise<DbNotification | null> {
  const sql = getDb();
  const rows = await sql<DbNotification[]>`
    INSERT INTO notifications (
      user_id, reference_type, reference_id, type, channel, payload, trigger_at
    )
    VALUES (
      ${params.user_id}, 'event', ${params.reference_id}, 'event_unavailable',
      ${params.channel}, ${sql.json((params.payload ?? {}) as Parameters<typeof sql.json>[0])}, ${params.trigger_at}
    )
    ON CONFLICT (user_id, reference_id)
      WHERE reference_type = 'event' AND type = 'event_unavailable'
      DO NOTHING
    RETURNING
      id, user_id, reference_type, reference_id, type, channel, payload,
      trigger_at, sent_at, read_at, delivery_claimed_at, delivery_attempts,
      created_at, updated_at
  `;
  return rows[0] ?? null;
}

export async function markAllNotificationsRead(userId: string): Promise<void> {
  const sql = getDb();
  await sql`
    UPDATE notifications
    SET read_at = now(), updated_at = now()
    WHERE user_id = ${userId}
      AND read_at IS NULL
      AND created_at <= now()
      AND trigger_at <= now()
  `;
}

export async function countUnreadNotifications(userId: string): Promise<number> {
  const sql = getDb();
  const rows = await sql<[{ count: string }]>`
    SELECT COUNT(*) AS count
    FROM notifications
    WHERE user_id = ${userId}
      AND read_at IS NULL
      AND created_at <= now()
      AND trigger_at <= now()
  `;
  return parseInt(rows[0]?.count ?? "0", 10);
}

export async function listDueNotifications(limit = 100): Promise<DbNotification[]> {
  const sql = getDb();
  return sql<DbNotification[]>`
    SELECT
      id, user_id, reference_type, reference_id, type, channel, payload,
      trigger_at, sent_at, read_at, delivery_claimed_at, delivery_attempts,
      created_at, updated_at
    FROM notifications n
    WHERE n.sent_at IS NULL
      AND NOT n.calendar_reminder
      AND n.trigger_at <= now()
      AND NOT EXISTS (
        SELECT 1
        FROM event_reminder_deliveries erd
        WHERE erd.notification_id = n.id
      )
    ORDER BY n.trigger_at ASC
    LIMIT ${limit}
  `;
}

export async function claimNotificationDelivery(id: string): Promise<DbNotification | null> {
  const sql = getDb();
  const rows = await sql<DbNotification[]>`
    UPDATE notifications
    SET delivery_claimed_at = now(),
        delivery_attempts = delivery_attempts + 1,
        updated_at = now()
    WHERE id = ${id}
      AND sent_at IS NULL
      AND trigger_at <= now()
      AND (
        delivery_claimed_at IS NULL
        OR delivery_claimed_at < now() - make_interval(mins => 5)
      )
    RETURNING
      id, user_id, reference_type, reference_id, type, channel, payload,
      trigger_at, sent_at, read_at, delivery_claimed_at, delivery_attempts,
      created_at, updated_at
  `;
  return rows[0] ?? null;
}

export async function markNotificationSent(id: string): Promise<void> {
  const sql = getDb();
  await sql`
    UPDATE notifications
    SET sent_at = now(), delivery_claimed_at = NULL, updated_at = now()
    WHERE id = ${id} AND sent_at IS NULL
  `;
}

export async function releaseNotificationDelivery(id: string): Promise<void> {
  const sql = getDb();
  await sql`
    UPDATE notifications
    SET delivery_claimed_at = NULL, updated_at = now()
    WHERE id = ${id} AND sent_at IS NULL
  `;
}

export async function listEventRemindersForDispatch(): Promise<DbDueEventReminder[]> {
  const sql = getDb();
  return sql<DbDueEventReminder[]>`
    SELECT
      er.id AS reminder_id,
      er.event_id,
      er.user_id,
      er.offset_min,
      e.title,
      e.start_at,
      e.recurrence_rule,
      e.recurrence_until,
      e.recurrence_exceptions
    FROM event_reminders er
    JOIN events e ON e.id = er.event_id AND e.deleted_at IS NULL
    WHERE er.sent_at IS NULL OR e.recurrence_rule IS NOT NULL
  `;
}

export async function claimEventReminderDelivery(params: {
  reminder: DbDueEventReminder;
  occurrence_start: Date;
  trigger_at: Date;
}): Promise<DbEventReminderDelivery | null> {
  const sql = getDb();
  return sql.begin(async (tx) => {
    const claimed = await tx<DbEventReminderDelivery[]>`
      INSERT INTO event_reminder_deliveries (
        event_reminder_id, occurrence_start, delivery_claimed_at, delivery_attempts
      )
      VALUES (${params.reminder.reminder_id}, ${params.occurrence_start}, now(), 1)
      ON CONFLICT (event_reminder_id, occurrence_start) DO UPDATE
      SET delivery_claimed_at = now(),
          delivery_attempts = event_reminder_deliveries.delivery_attempts + 1,
          updated_at = now()
      WHERE event_reminder_deliveries.sent_at IS NULL
        AND (
          event_reminder_deliveries.delivery_claimed_at IS NULL
          OR event_reminder_deliveries.delivery_claimed_at < now() - make_interval(mins => 5)
        )
      RETURNING *
    `;
    const delivery = claimed[0];
    if (!delivery) return null;
    if (delivery.notification_id) return delivery;

    const notificationRows = await tx<{ id: string }[]>`
      INSERT INTO notifications (
        user_id, reference_type, reference_id, type, channel, payload, trigger_at, created_at
      )
      VALUES (
        ${params.reminder.user_id}, 'event', ${params.reminder.event_id}, 'reminder', 'push',
        ${tx.json({
          title: params.reminder.title,
          offset_min: params.reminder.offset_min,
          occurrence_start: params.occurrence_start.toISOString(),
        } as Parameters<typeof tx.json>[0])},
        ${params.trigger_at}, now()
      )
      RETURNING id
    `;
    const linked = await tx<DbEventReminderDelivery[]>`
      UPDATE event_reminder_deliveries
      SET notification_id = ${notificationRows[0].id}, updated_at = now()
      WHERE id = ${delivery.id}
      RETURNING *
    `;
    return linked[0] ?? null;
  });
}

export async function markEventReminderDeliverySent(deliveryId: string): Promise<void> {
  const sql = getDb();
  await sql.begin(async (tx) => {
    const rows = await tx<{ notification_id: string | null }[]>`
      UPDATE event_reminder_deliveries
      SET sent_at = now(), delivery_claimed_at = NULL, updated_at = now()
      WHERE id = ${deliveryId} AND sent_at IS NULL
      RETURNING notification_id
    `;
    if (rows[0]?.notification_id) {
      await tx`
        UPDATE notifications
        SET sent_at = now(), delivery_claimed_at = NULL, updated_at = now()
        WHERE id = ${rows[0].notification_id} AND sent_at IS NULL
      `;
    }
  });
}

export async function releaseEventReminderDelivery(deliveryId: string): Promise<void> {
  const sql = getDb();
  await sql`
    UPDATE event_reminder_deliveries
    SET delivery_claimed_at = NULL, updated_at = now()
    WHERE id = ${deliveryId} AND sent_at IS NULL
  `;
}
