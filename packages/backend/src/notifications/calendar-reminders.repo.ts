import { getDb } from '../db/index.js';
import type { DbEvent } from '../events/events.repo.js';
import type { CalendarReminderSettings, EventReminderPreference } from './calendar-reminders.schema.js';

export async function getSettings(calendarId: string) {
  const [settings] = await getDb()<CalendarReminderSettings[]>`
    SELECT days_before, reminder_offsets, time_of_day, repeat_minutes
    FROM calendar_reminder_settings WHERE calendar_id = ${calendarId}
  `;
  return settings ?? { days_before: null, reminder_offsets: [], time_of_day: '09:00', repeat_minutes: null };
}

export async function saveSettings(calendarId: string, settings: CalendarReminderSettings) {
  await getDb()`INSERT INTO calendar_reminder_settings (calendar_id, days_before, reminder_offsets, time_of_day, repeat_minutes)
    VALUES (${calendarId}, ${settings.days_before}, ${settings.reminder_offsets}, ${settings.time_of_day}, ${settings.repeat_minutes})
    ON CONFLICT (calendar_id) DO UPDATE SET days_before = EXCLUDED.days_before,
      reminder_offsets = EXCLUDED.reminder_offsets,
      time_of_day = EXCLUDED.time_of_day, repeat_minutes = EXCLUDED.repeat_minutes, updated_at = now()`;
}

export async function stoppedOccurrences(calendarId: string, userId?: string) {
  return getDb()<{
    id: string;
    event_id: string;
    user_id: string;
    occurrence_start: Date;
    all_day: boolean;
    reminder_offset_min: number;
    recurrence_rule: string | null;
    recurrence_until: Date | null;
    recurrence_exceptions: Date[] | null;
    timezone: string;
  }[]>`SELECT n.id, n.occurrence_start, n.user_id, e.all_day, e.id AS event_id,
      n.reminder_offset_min, e.recurrence_rule, e.recurrence_until, e.recurrence_exceptions, s.timezone
    FROM notifications n
    JOIN events e ON e.id = n.reference_id AND e.calendar_id = ${calendarId}
      AND e.deleted_at IS NULL AND e.status <> 'cancelled'
    JOIN calendar_reminder_subscriptions s ON s.calendar_id = e.calendar_id AND s.user_id = n.user_id AND s.enabled
    WHERE n.calendar_reminder AND n.reminder_stopped AND n.confirmed_at IS NULL AND n.next_reminder_at IS NULL
      AND (${userId ?? null}::uuid IS NULL OR n.user_id = ${userId ?? null})
      AND NOT EXISTS (SELECT 1 FROM calendar_access_revocations r WHERE r.calendar_id = e.calendar_id AND r.user_id = n.user_id)
    ORDER BY n.id`;
}

export async function resumeOccurrence(id: string, trigger: Date) {
  await getDb()`UPDATE notifications SET trigger_at = ${trigger},
      next_reminder_at = GREATEST(${trigger}, now()), reminder_stopped = FALSE, updated_at = now()
    WHERE id = ${id} AND calendar_reminder AND reminder_stopped
      AND confirmed_at IS NULL AND next_reminder_at IS NULL`;
}

export async function getSubscription(calendarId: string, userId: string) {
  const [subscription] = await getDb()<{ enabled: boolean; timezone: string }[]>`
    SELECT enabled, timezone FROM calendar_reminder_subscriptions WHERE calendar_id = ${calendarId} AND user_id = ${userId}
  `;
  return subscription ?? { enabled: false, timezone: 'UTC' };
}

export async function saveSubscription(calendarId: string, userId: string, enabled: boolean, timezone: string) {
  await getDb()`INSERT INTO calendar_reminder_subscriptions (calendar_id, user_id, enabled, timezone)
    VALUES (${calendarId}, ${userId}, ${enabled}, ${timezone})
    ON CONFLICT (calendar_id, user_id) DO UPDATE SET enabled = EXCLUDED.enabled, timezone = EXCLUDED.timezone,
      activated_at = CASE WHEN NOT calendar_reminder_subscriptions.enabled AND EXCLUDED.enabled THEN now() ELSE calendar_reminder_subscriptions.activated_at END,
      scanned_through = CASE WHEN NOT calendar_reminder_subscriptions.enabled AND EXCLUDED.enabled THEN now() ELSE calendar_reminder_subscriptions.scanned_through END,
      updated_at = now()`;
}

export async function getPreference(eventId: string, userId: string): Promise<EventReminderPreference> {
  const [preference] = await getDb()<EventReminderPreference[]>`
    SELECT mode, days_before, time_of_day, repeat_minutes FROM calendar_event_reminder_preferences
    WHERE event_id = ${eventId} AND user_id = ${userId}
  `;
  return preference ?? { mode: 'inherit', days_before: 1, time_of_day: '09:00', repeat_minutes: null };
}

export async function savePreference(eventId: string, userId: string, preference: EventReminderPreference) {
  await getDb()`INSERT INTO calendar_event_reminder_preferences (event_id, user_id, mode, days_before, time_of_day, repeat_minutes)
    VALUES (${eventId}, ${userId}, ${preference.mode}, ${preference.days_before}, ${preference.time_of_day}, ${preference.repeat_minutes})
    ON CONFLICT (event_id, user_id) DO UPDATE SET mode = EXCLUDED.mode, days_before = EXCLUDED.days_before,
      time_of_day = EXCLUDED.time_of_day, repeat_minutes = EXCLUDED.repeat_minutes, updated_at = now()`;
}

export async function subscriptions() {
  return getDb()<{ calendar_id: string; user_id: string; timezone: string; activated_at: Date; scanned_through: Date }[]>`
    SELECT s.calendar_id, s.user_id, s.timezone, s.activated_at, s.scanned_through
    FROM calendar_reminder_subscriptions s JOIN calendars c ON c.id = s.calendar_id AND c.deleted_at IS NULL WHERE s.enabled
  `;
}

export async function events(calendarId: string, from: Date, to: Date): Promise<DbEvent[]> {
  return getDb()<DbEvent[]>`SELECT id, calendar_id, created_by, title, description, start_at, end_at, all_day,
      location, label_color, url, recurrence_rule, recurrence_until, parent_event_id, status, pinned,
      version, created_at, updated_at, deleted_at, recurrence_exceptions
    FROM events WHERE calendar_id = ${calendarId} AND deleted_at IS NULL AND status <> 'cancelled'
      AND (recurrence_rule IS NOT NULL OR (start_at >= ${from} AND start_at <= ${to}))`;
}

interface DispatchConfiguration {
  days_before: number;
  time_of_day: string;
  repeat_minutes: number | null;
  timezone: string;
}

export async function dispatchConfigurations(
  calendarId: string,
  userId: string,
  eventIds: string[],
): Promise<Map<string, DispatchConfiguration>> {
  if (eventIds.length === 0) return new Map<string, DispatchConfiguration>();
  const rows = await getDb()<{
    event_id: string; days_before: number; time_of_day: string; repeat_minutes: number | null; timezone: string;
  }[]>`SELECT e.id AS event_id, s.timezone,
      CASE WHEN p.mode = 'custom' THEN p.days_before ELSE d.days_before END AS days_before,
      CASE WHEN p.mode = 'custom' THEN p.time_of_day ELSE COALESCE(d.time_of_day, '09:00') END AS time_of_day,
      CASE WHEN p.mode = 'custom' THEN p.repeat_minutes ELSE d.repeat_minutes END AS repeat_minutes
    FROM events e
    JOIN calendar_reminder_subscriptions s ON s.calendar_id = e.calendar_id AND s.user_id = ${userId} AND s.enabled
    LEFT JOIN calendar_reminder_settings d ON d.calendar_id = e.calendar_id
    LEFT JOIN calendar_event_reminder_preferences p ON p.event_id = e.id AND p.user_id = ${userId}
    WHERE e.id = ANY(${eventIds}::uuid[]) AND e.calendar_id = ${calendarId}
      AND p.mode IS DISTINCT FROM 'off'
      AND CASE WHEN p.mode = 'custom' THEN p.days_before ELSE d.days_before END IS NOT NULL`;
  return new Map<string, DispatchConfiguration>(rows.map(({ event_id, ...config }) => [event_id, config]));
}

export async function createOccurrence(
  userId: string,
  eventId: string,
  occurrence: Date,
  trigger: Date,
  reminderOffsetMinutes = 1440,
) {
  await getDb()`INSERT INTO notifications (user_id, reference_type, reference_id, type, channel, trigger_at,
      calendar_reminder, occurrence_start, reminder_offset_min, next_reminder_at, payload)
    VALUES (${userId}, 'event', ${eventId}, 'reminder', 'push', ${trigger}, TRUE, ${occurrence},
      ${reminderOffsetMinutes}, ${trigger}, ${getDb().json({ offset_min: reminderOffsetMinutes })})
    ON CONFLICT (user_id, reference_id, occurrence_start, reminder_offset_min)
      WHERE calendar_reminder AND reminder_offset_min IS NOT NULL DO NOTHING`;
}

export async function advanceScan(calendarId: string, userId: string, through: Date) {
  await getDb()`UPDATE calendar_reminder_subscriptions SET scanned_through = GREATEST(scanned_through, ${through})
    WHERE calendar_id = ${calendarId} AND user_id = ${userId}`;
}

export async function claimDue() {
  return getDb()<{
    id: string;
    user_id: string;
    reference_id: string;
    occurrence_start: Date;
    reminder_offset_min: number;
    trigger_at: Date;
    delivery_claimed_at: Date;
  }[]>`
    UPDATE notifications SET delivery_claimed_at = date_trunc('milliseconds', now()), delivery_attempts = delivery_attempts + 1
    WHERE id IN (SELECT id FROM notifications WHERE calendar_reminder AND confirmed_at IS NULL
      AND next_reminder_at <= now() AND (delivery_claimed_at IS NULL OR delivery_claimed_at < now() - interval '5 minutes')
      ORDER BY next_reminder_at LIMIT 100 FOR UPDATE SKIP LOCKED)
    RETURNING id, user_id, reference_id, occurrence_start, reminder_offset_min, trigger_at, delivery_claimed_at
  `;
}

export async function finishDelivery(id: string, repeatMinutes: number | null, success: boolean, claimedAt?: Date) {
  await getDb()`UPDATE notifications SET delivery_claimed_at = NULL, sent_at = CASE WHEN ${success} THEN now() ELSE sent_at END,
    next_reminder_at = CASE WHEN ${success} THEN CASE WHEN ${repeatMinutes}::integer IS NULL THEN NULL
      ELSE now() + make_interval(mins => ${repeatMinutes ?? 0}) END ELSE now() + interval '5 minutes' END,
    read_at = CASE WHEN ${success} THEN NULL ELSE read_at END, reminder_stopped = FALSE, updated_at = now()
    WHERE id = ${id} AND confirmed_at IS NULL AND delivery_claimed_at IS NOT NULL
      AND (${claimedAt ?? null}::timestamptz IS NULL OR delivery_claimed_at = ${claimedAt ?? null})`;
}

export async function stopDelivery(id: string, claimedAt?: Date, onlyIfDisabled = false) {
  await getDb()`UPDATE notifications n SET
      next_reminder_at = CASE WHEN ${onlyIfDisabled} AND EXISTS (
        SELECT 1 FROM events e
        JOIN calendar_reminder_subscriptions s ON s.calendar_id = e.calendar_id
          AND s.user_id = n.user_id AND s.enabled
        LEFT JOIN calendar_reminder_settings d ON d.calendar_id = e.calendar_id
        LEFT JOIN event_reminder_defaults rd ON rd.event_id = e.id
        LEFT JOIN event_reminder_defaults parent_rd ON parent_rd.event_id = e.parent_event_id
        LEFT JOIN event_reminder_overrides o ON o.event_id = e.id AND o.user_id = n.user_id
        WHERE e.id = n.reference_id AND e.deleted_at IS NULL AND e.status <> 'cancelled'
          AND COALESCE(
            CASE WHEN o.event_id IS NOT NULL THEN
              CASE WHEN o.mode = 'custom' THEN o.reminder_offsets ELSE '{}'::INTEGER[] END
            WHEN COALESCE(rd.mode, parent_rd.mode, 'inherit') = 'inherit' THEN COALESCE(d.reminder_offsets, '{}'::INTEGER[])
            WHEN COALESCE(rd.mode, parent_rd.mode) = 'custom'
              THEN CASE WHEN rd.event_id IS NOT NULL THEN rd.reminder_offsets ELSE parent_rd.reminder_offsets END
            ELSE '{}'::INTEGER[]
            END, '{}'::INTEGER[]) @> ARRAY[n.reminder_offset_min]::INTEGER[]
          AND NOT EXISTS (SELECT 1 FROM calendar_access_revocations r WHERE r.calendar_id = e.calendar_id AND r.user_id = n.user_id)
      ) THEN n.next_reminder_at ELSE NULL END,
      delivery_claimed_at = NULL,
      reminder_stopped = n.calendar_reminder AND NOT (${onlyIfDisabled} AND EXISTS (
        SELECT 1 FROM events e
        JOIN calendar_reminder_subscriptions s ON s.calendar_id = e.calendar_id
          AND s.user_id = n.user_id AND s.enabled
        LEFT JOIN calendar_reminder_settings d ON d.calendar_id = e.calendar_id
        LEFT JOIN event_reminder_defaults rd ON rd.event_id = e.id
        LEFT JOIN event_reminder_defaults parent_rd ON parent_rd.event_id = e.parent_event_id
        LEFT JOIN event_reminder_overrides o ON o.event_id = e.id AND o.user_id = n.user_id
        WHERE e.id = n.reference_id AND e.deleted_at IS NULL AND e.status <> 'cancelled'
          AND COALESCE(
            CASE WHEN o.event_id IS NOT NULL THEN
              CASE WHEN o.mode = 'custom' THEN o.reminder_offsets ELSE '{}'::INTEGER[] END
            WHEN COALESCE(rd.mode, parent_rd.mode, 'inherit') = 'inherit' THEN COALESCE(d.reminder_offsets, '{}'::INTEGER[])
            WHEN COALESCE(rd.mode, parent_rd.mode) = 'custom'
              THEN CASE WHEN rd.event_id IS NOT NULL THEN rd.reminder_offsets ELSE parent_rd.reminder_offsets END
            ELSE '{}'::INTEGER[]
            END, '{}'::INTEGER[]) @> ARRAY[n.reminder_offset_min]::INTEGER[]
          AND NOT EXISTS (SELECT 1 FROM calendar_access_revocations r WHERE r.calendar_id = e.calendar_id AND r.user_id = n.user_id)
      )), updated_at = now()
    WHERE n.id = ${id}
      AND (${claimedAt ?? null}::timestamptz IS NULL OR n.delivery_claimed_at = ${claimedAt ?? null})`;
}

export async function deliverClaimed(
  id: string,
  claimedAt: Date,
  repeatMinutes: number | null,
  deliver: () => Promise<boolean>,
) {
  const sql = getDb();
  return sql.begin(async (tx) => {
    const [claim] = await tx<{ id: string }[]>`SELECT id FROM notifications
      WHERE id = ${id} AND confirmed_at IS NULL AND next_reminder_at <= now()
        AND delivery_claimed_at = ${claimedAt} FOR UPDATE`;
    if (!claim) return false;
    let success = false;
    try {
      success = await deliver();
    } catch {
      success = false;
    }
    await tx`UPDATE notifications SET delivery_claimed_at = NULL,
        sent_at = CASE WHEN ${success} THEN now() ELSE sent_at END,
        next_reminder_at = CASE WHEN ${success} THEN CASE WHEN ${repeatMinutes}::integer IS NULL THEN NULL
          ELSE now() + make_interval(mins => ${repeatMinutes ?? 0}) END ELSE now() + interval '5 minutes' END,
        read_at = CASE WHEN ${success} THEN NULL ELSE read_at END, reminder_stopped = FALSE, updated_at = now()
      WHERE id = ${id} AND confirmed_at IS NULL AND delivery_claimed_at = ${claimedAt}`;
    return true;
  });
}

export async function findOccurrence(id: string, userId: string) {
  const [row] = await getDb()<{ reference_id: string; occurrence_start: Date }[]>`
    SELECT reference_id, occurrence_start FROM notifications WHERE id = ${id} AND user_id = ${userId}
      AND calendar_reminder AND trigger_at <= now()
  `;
  return row;
}

export async function actOnOccurrence(id: string, userId: string, until: Date | null) {
  const [row] = await getDb()<{ id: string }[]>`UPDATE notifications SET
      confirmed_at = CASE WHEN ${until}::timestamptz IS NULL THEN COALESCE(confirmed_at, now()) ELSE confirmed_at END,
      next_reminder_at = CASE WHEN confirmed_at IS NULL THEN ${until}::timestamptz ELSE NULL END,
      reminder_stopped = FALSE,
      delivery_claimed_at = NULL, updated_at = now()
    WHERE id = ${id} AND user_id = ${userId} AND calendar_reminder
    RETURNING id`;
  return row;
}