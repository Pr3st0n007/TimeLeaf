import { getDb } from '../db/index.js';
import { ReminderOffsetsSchema } from '@timeleaf/shared';
import type { PersonalReminderOverride, ReminderRule } from '@timeleaf/shared';

export interface EventReminderProjection {
  event_reminder_default: ReminderRule;
  personal_reminder_override: PersonalReminderOverride | null;
  effective_reminder: {
    mode: 'off' | 'custom';
    reminder_offsets: ReminderRule['reminder_offsets'];
    time_of_day: string;
    repeat_minutes: number | null;
    subscription_enabled: boolean;
    timezone: string;
  };
}

interface ReminderProjectionRow {
  event_id: string;
  default_mode: ReminderRule['mode'];
  default_offsets: number[];
  default_time_of_day: string;
  default_repeat_minutes: number | null;
  override_mode: PersonalReminderOverride['mode'] | null;
  override_offsets: number[] | null;
  override_time_of_day: string | null;
  override_repeat_minutes: number | null;
  calendar_offsets: number[];
  calendar_time_of_day: string;
  calendar_repeat_minutes: number | null;
  subscription_enabled: boolean;
  timezone: string;
}

export async function projections(eventIds: string[], userId: string): Promise<Map<string, EventReminderProjection>> {
  if (eventIds.length === 0) return new Map();
  const rows = await getDb()<ReminderProjectionRow[]>`
    SELECT
      e.id AS event_id,
      COALESCE(d.mode, parent.mode, 'inherit') AS default_mode,
      CASE WHEN d.event_id IS NOT NULL THEN d.reminder_offsets ELSE COALESCE(parent.reminder_offsets, '{}') END AS default_offsets,
      CASE WHEN d.event_id IS NOT NULL THEN d.time_of_day ELSE COALESCE(parent.time_of_day, '09:00') END AS default_time_of_day,
      CASE WHEN d.event_id IS NOT NULL THEN d.repeat_minutes ELSE parent.repeat_minutes END AS default_repeat_minutes,
      o.mode AS override_mode,
      o.reminder_offsets AS override_offsets,
      o.time_of_day AS override_time_of_day,
      o.repeat_minutes AS override_repeat_minutes,
      COALESCE(c.reminder_offsets, '{}'::INTEGER[]) AS calendar_offsets,
      COALESCE(c.time_of_day, '09:00') AS calendar_time_of_day,
      c.repeat_minutes AS calendar_repeat_minutes,
      COALESCE(s.enabled, FALSE) AS subscription_enabled,
      COALESCE(s.timezone, 'UTC') AS timezone
    FROM events e
    LEFT JOIN event_reminder_defaults d ON d.event_id = e.id
    LEFT JOIN event_reminder_defaults parent ON parent.event_id = e.parent_event_id
    LEFT JOIN event_reminder_overrides o ON o.event_id = e.id AND o.user_id = ${userId}
    LEFT JOIN calendar_reminder_settings c ON c.calendar_id = e.calendar_id
    LEFT JOIN calendar_reminder_subscriptions s ON s.calendar_id = e.calendar_id AND s.user_id = ${userId}
    WHERE e.id = ANY(${eventIds}::uuid[])
  `;
  return new Map(rows.map((row) => {
    const shared: ReminderRule = {
      mode: row.default_mode,
      reminder_offsets: row.default_mode === 'custom' ? ReminderOffsetsSchema.parse(row.default_offsets.map(Number)) : [],
      time_of_day: row.default_time_of_day,
      repeat_minutes: row.default_repeat_minutes,
    };
    const personal: PersonalReminderOverride | null = row.override_mode ? {
      mode: row.override_mode,
      reminder_offsets: row.override_mode === 'custom'
        ? ReminderOffsetsSchema.parse((row.override_offsets ?? []).map(Number))
        : [],
      time_of_day: row.override_time_of_day ?? '09:00',
      repeat_minutes: row.override_repeat_minutes,
    } : null;
    const inherited = shared.mode === 'inherit'
      ? {
          mode: row.calendar_offsets.length > 0 ? 'custom' as const : 'off' as const,
          reminder_offsets: ReminderOffsetsSchema.parse(row.calendar_offsets.map(Number)),
          time_of_day: row.calendar_time_of_day,
          repeat_minutes: row.calendar_repeat_minutes,
        }
      : {
          mode: shared.mode,
          reminder_offsets: shared.reminder_offsets,
          time_of_day: shared.time_of_day,
          repeat_minutes: shared.repeat_minutes,
        };
    const effective = personal
      ? {
          mode: personal.mode,
          reminder_offsets: personal.reminder_offsets,
          time_of_day: personal.time_of_day,
          repeat_minutes: personal.repeat_minutes,
        }
      : inherited;
    return [row.event_id, {
      event_reminder_default: shared,
      personal_reminder_override: personal,
      effective_reminder: {
        ...effective,
        subscription_enabled: row.subscription_enabled,
        timezone: row.timezone,
      },
    }];
  }));
}

export async function saveDefault(eventId: string, rule: ReminderRule): Promise<void> {
  await getDb()`INSERT INTO event_reminder_defaults (
      event_id, mode, reminder_offsets, time_of_day, repeat_minutes
    ) VALUES (
      ${eventId}, ${rule.mode}, ${rule.reminder_offsets}, ${rule.time_of_day}, ${rule.repeat_minutes}
    )
    ON CONFLICT (event_id) DO UPDATE SET mode = EXCLUDED.mode,
      reminder_offsets = EXCLUDED.reminder_offsets,
      time_of_day = EXCLUDED.time_of_day,
      repeat_minutes = EXCLUDED.repeat_minutes,
      updated_at = now()`;
}

export async function saveOverride(
  eventId: string,
  userId: string,
  rule: PersonalReminderOverride | null,
): Promise<void> {
  if (rule === null) {
    await getDb()`DELETE FROM event_reminder_overrides WHERE event_id = ${eventId} AND user_id = ${userId}`;
    return;
  }
  await getDb()`INSERT INTO event_reminder_overrides (
      event_id, user_id, mode, reminder_offsets, time_of_day, repeat_minutes
    ) VALUES (
      ${eventId}, ${userId}, ${rule.mode}, ${rule.reminder_offsets}, ${rule.time_of_day}, ${rule.repeat_minutes}
    )
    ON CONFLICT (event_id, user_id) DO UPDATE SET mode = EXCLUDED.mode,
      reminder_offsets = EXCLUDED.reminder_offsets,
      time_of_day = EXCLUDED.time_of_day,
      repeat_minutes = EXCLUDED.repeat_minutes,
      updated_at = now()`;
}

export async function copyDefault(sourceEventId: string, targetEventId: string): Promise<void> {
  const [rule] = await getDb()<ReminderRule[]>`
    SELECT mode, reminder_offsets, time_of_day, repeat_minutes
    FROM event_reminder_defaults WHERE event_id = ${sourceEventId}
  `;
  await saveDefault(targetEventId, rule ?? {
    mode: 'inherit',
    reminder_offsets: [],
    time_of_day: '09:00',
    repeat_minutes: null,
  });
}
