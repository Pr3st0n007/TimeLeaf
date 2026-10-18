import { getDb } from "../db/index.js";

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

export async function listNotifications(userId: string): Promise<DbNotification[]> {
  const sql = getDb();
  return sql<DbNotification[]>`
    WITH pinned_reminder_ids AS (
      SELECT id
      FROM notifications
      WHERE user_id = ${userId}
        AND created_at <= now()
        AND trigger_at <= now()
        AND calendar_reminder
        AND confirmed_at IS NULL
      ORDER BY created_at DESC
      LIMIT 50
    )
    SELECT
      n.id, n.user_id, n.reference_type, n.reference_id, n.type, n.channel, n.payload,
      n.trigger_at, n.sent_at, n.read_at, n.delivery_claimed_at, n.delivery_attempts,
      n.created_at, n.updated_at, n.calendar_reminder, n.occurrence_start, n.next_reminder_at, n.confirmed_at
    FROM notifications n
    WHERE n.user_id = ${userId}
      AND n.created_at <= now()
      AND n.trigger_at <= now()
      AND (NOT n.calendar_reminder OR n.confirmed_at IS NOT NULL OR n.id IN (SELECT id FROM pinned_reminder_ids))
    ORDER BY (n.calendar_reminder AND n.confirmed_at IS NULL) DESC, n.created_at DESC
    LIMIT 100
  `;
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
