-- up:
ALTER TABLE calendar_reminder_settings
  ADD COLUMN IF NOT EXISTS reminder_offsets INTEGER[] NOT NULL DEFAULT '{}';

ALTER TABLE notifications
  ADD COLUMN IF NOT EXISTS reminder_offset_min INTEGER;

CREATE TABLE IF NOT EXISTS event_reminder_defaults (
  event_id UUID PRIMARY KEY REFERENCES events(id) ON DELETE CASCADE,
  mode VARCHAR(8) NOT NULL CHECK (mode IN ('inherit', 'off', 'custom')),
  reminder_offsets INTEGER[] NOT NULL DEFAULT '{}',
  time_of_day VARCHAR(5) NOT NULL DEFAULT '09:00'
    CHECK (time_of_day ~ '^([01][0-9]|2[0-3]):[0-5][0-9]$'),
  repeat_minutes INTEGER CHECK (repeat_minutes BETWEEN 15 AND 10080),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (cardinality(reminder_offsets) <= 3),
  CHECK (reminder_offsets <@ ARRAY[5, 15, 30, 60, 1440, 10080]::INTEGER[]),
  CHECK ((mode = 'custom' AND cardinality(reminder_offsets) > 0)
    OR (mode IN ('inherit', 'off') AND cardinality(reminder_offsets) = 0))
);

CREATE TABLE IF NOT EXISTS event_reminder_overrides (
  event_id UUID NOT NULL REFERENCES events(id) ON DELETE CASCADE,
  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  mode VARCHAR(8) NOT NULL CHECK (mode IN ('off', 'custom')),
  reminder_offsets INTEGER[] NOT NULL DEFAULT '{}',
  time_of_day VARCHAR(5) NOT NULL DEFAULT '09:00'
    CHECK (time_of_day ~ '^([01][0-9]|2[0-3]):[0-5][0-9]$'),
  repeat_minutes INTEGER CHECK (repeat_minutes BETWEEN 15 AND 10080),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (event_id, user_id),
  CHECK (cardinality(reminder_offsets) <= 3),
  CHECK (reminder_offsets <@ ARRAY[5, 15, 30, 60, 1440, 10080]::INTEGER[]),
  CHECK ((mode = 'custom' AND cardinality(reminder_offsets) > 0)
    OR (mode = 'off' AND cardinality(reminder_offsets) = 0))
);

CREATE OR REPLACE FUNCTION normalize_event_reminder_offsets(input_offsets INTEGER[])
RETURNS INTEGER[]
LANGUAGE SQL
IMMUTABLE
AS $$
  SELECT COALESCE(ARRAY(
    SELECT DISTINCT nearest.offset_min
    FROM unnest(COALESCE(input_offsets, '{}'::INTEGER[])) AS old(offset_min)
    CROSS JOIN LATERAL (
      SELECT option.offset_min
      FROM unnest(ARRAY[5, 15, 30, 60, 1440, 10080]::INTEGER[]) AS option(offset_min)
      ORDER BY abs(option.offset_min - old.offset_min), option.offset_min
      LIMIT 1
    ) AS nearest
    ORDER BY nearest.offset_min
    LIMIT 3
  ), '{}'::INTEGER[]);
$$;

UPDATE calendar_reminder_settings
SET reminder_offsets = normalize_event_reminder_offsets(ARRAY[days_before * 1440])
WHERE cardinality(reminder_offsets) = 0 AND days_before IS NOT NULL;

UPDATE notifications n
SET reminder_offset_min = COALESCE((
  SELECT (normalize_event_reminder_offsets(ARRAY[
    COALESCE(CASE WHEN p.mode = 'custom' THEN p.days_before ELSE d.days_before END, 1) * 1440
  ]))[1]
  FROM events e
  LEFT JOIN calendar_reminder_settings d ON d.calendar_id = e.calendar_id
  LEFT JOIN calendar_event_reminder_preferences p ON p.event_id = e.id AND p.user_id = n.user_id
  WHERE e.id = n.reference_id
), 1440)
WHERE n.calendar_reminder
  AND n.reminder_offset_min IS NULL;

UPDATE notifications
SET reminder_offset_min = 1440
WHERE calendar_reminder AND reminder_offset_min IS NULL;

DROP INDEX IF EXISTS uq_notifications_calendar_occurrence;
CREATE UNIQUE INDEX IF NOT EXISTS uq_notifications_calendar_occurrence_offset
  ON notifications (user_id, reference_id, occurrence_start, reminder_offset_min)
  WHERE calendar_reminder;

WITH legacy_source AS (
  SELECT
    e.id AS event_id,
    e.created_by AS user_id,
    normalize_event_reminder_offsets(ARRAY(
      SELECT er.offset_min
      FROM event_reminders er
      WHERE er.event_id = e.id AND er.user_id = e.created_by
      ORDER BY er.offset_min
    )) AS editor_offsets,
    COALESCE(s.enabled, FALSE) AS subscription_enabled,
    p.mode AS preference_mode,
    p.days_before AS preference_days_before,
    p.time_of_day AS preference_time_of_day,
    p.repeat_minutes AS preference_repeat_minutes,
    d.days_before AS default_days_before,
    d.time_of_day AS default_time_of_day,
    d.repeat_minutes AS default_repeat_minutes
  FROM events e
  LEFT JOIN calendar_reminder_subscriptions s
    ON s.calendar_id = e.calendar_id AND s.user_id = e.created_by
  LEFT JOIN calendar_event_reminder_preferences p
    ON p.event_id = e.id AND p.user_id = e.created_by
  LEFT JOIN calendar_reminder_settings d ON d.calendar_id = e.calendar_id
),
creator_rules AS (
  SELECT
    event_id,
    CASE
      WHEN cardinality(editor_offsets) > 0 THEN 'custom'
      WHEN subscription_enabled AND preference_mode = 'off' THEN 'off'
      WHEN subscription_enabled AND preference_mode = 'custom'
        AND preference_days_before IS NOT NULL THEN 'custom'
      WHEN subscription_enabled AND preference_mode IS DISTINCT FROM 'off'
        AND COALESCE(preference_days_before, default_days_before) IS NOT NULL THEN 'custom'
      ELSE 'off'
    END AS mode,
    CASE
      WHEN cardinality(editor_offsets) > 0 THEN editor_offsets
      WHEN subscription_enabled AND preference_mode = 'custom'
        AND preference_days_before IS NOT NULL
        THEN normalize_event_reminder_offsets(ARRAY[preference_days_before * 1440])
      WHEN subscription_enabled AND preference_mode IS DISTINCT FROM 'off'
        AND COALESCE(preference_days_before, default_days_before) IS NOT NULL
        THEN normalize_event_reminder_offsets(ARRAY[COALESCE(preference_days_before, default_days_before) * 1440])
      ELSE '{}'::INTEGER[]
    END AS reminder_offsets,
    CASE
      WHEN preference_mode = 'custom' THEN COALESCE(preference_time_of_day, default_time_of_day, '09:00')
      ELSE COALESCE(default_time_of_day, '09:00')
    END AS time_of_day,
    CASE
      WHEN cardinality(editor_offsets) > 0 THEN NULL
      WHEN preference_mode = 'custom' THEN preference_repeat_minutes
      ELSE default_repeat_minutes
    END AS repeat_minutes
  FROM legacy_source
),
inserted_defaults AS (
  INSERT INTO event_reminder_defaults (event_id, mode, reminder_offsets, time_of_day, repeat_minutes)
  SELECT event_id, mode, reminder_offsets, time_of_day, repeat_minutes
  FROM creator_rules
  ON CONFLICT (event_id) DO NOTHING
  RETURNING event_id, mode, reminder_offsets, time_of_day, repeat_minutes
),
recipient_ids AS (
  SELECT event_id, user_id FROM event_reminders
  UNION
  SELECT e.id, s.user_id
  FROM events e
  JOIN calendar_reminder_subscriptions s ON s.calendar_id = e.calendar_id
  UNION
  SELECT event_id, user_id FROM calendar_event_reminder_preferences
  UNION
  SELECT id, created_by FROM events
),
recipient_source AS (
  SELECT
    e.id AS event_id,
    recipient_ids.user_id,
    normalize_event_reminder_offsets(ARRAY(
      SELECT er.offset_min
      FROM event_reminders er
      WHERE er.event_id = e.id AND er.user_id = recipient_ids.user_id
      ORDER BY er.offset_min
    )) AS editor_offsets,
    COALESCE(s.enabled, FALSE) AS subscription_enabled,
    p.mode AS preference_mode,
    p.days_before AS preference_days_before,
    p.time_of_day AS preference_time_of_day,
    p.repeat_minutes AS preference_repeat_minutes,
    d.days_before AS default_days_before,
    d.time_of_day AS default_time_of_day,
    d.repeat_minutes AS default_repeat_minutes
  FROM recipient_ids
  JOIN events e ON e.id = recipient_ids.event_id
  LEFT JOIN calendar_reminder_subscriptions s
    ON s.calendar_id = e.calendar_id AND s.user_id = recipient_ids.user_id
  LEFT JOIN calendar_event_reminder_preferences p
    ON p.event_id = e.id AND p.user_id = recipient_ids.user_id
  LEFT JOIN calendar_reminder_settings d ON d.calendar_id = e.calendar_id
),
recipient_rules AS (
  SELECT
    event_id,
    user_id,
    CASE
      WHEN cardinality(editor_offsets) > 0 THEN 'custom'
      WHEN subscription_enabled AND preference_mode = 'off' THEN 'off'
      WHEN subscription_enabled AND preference_mode = 'custom'
        AND preference_days_before IS NOT NULL THEN 'custom'
      WHEN subscription_enabled AND preference_mode IS DISTINCT FROM 'off'
        AND COALESCE(preference_days_before, default_days_before) IS NOT NULL THEN 'custom'
      ELSE 'off'
    END AS mode,
    CASE
      WHEN cardinality(editor_offsets) > 0 THEN editor_offsets
      WHEN subscription_enabled AND preference_mode = 'custom'
        AND preference_days_before IS NOT NULL
        THEN normalize_event_reminder_offsets(ARRAY[preference_days_before * 1440])
      WHEN subscription_enabled AND preference_mode IS DISTINCT FROM 'off'
        AND COALESCE(preference_days_before, default_days_before) IS NOT NULL
        THEN normalize_event_reminder_offsets(ARRAY[COALESCE(preference_days_before, default_days_before) * 1440])
      ELSE '{}'::INTEGER[]
    END AS reminder_offsets,
    CASE
      WHEN preference_mode = 'custom' THEN COALESCE(preference_time_of_day, default_time_of_day, '09:00')
      ELSE COALESCE(default_time_of_day, '09:00')
    END AS time_of_day,
    CASE
      WHEN cardinality(editor_offsets) > 0 THEN NULL
      WHEN preference_mode = 'custom' THEN preference_repeat_minutes
      ELSE default_repeat_minutes
    END AS repeat_minutes
  FROM recipient_source
)
INSERT INTO event_reminder_overrides (
  event_id, user_id, mode, reminder_offsets, time_of_day, repeat_minutes
)
SELECT recipient.event_id, recipient.user_id, recipient.mode,
  recipient.reminder_offsets, recipient.time_of_day, recipient.repeat_minutes
FROM recipient_rules recipient
JOIN inserted_defaults shared ON shared.event_id = recipient.event_id
WHERE recipient.mode IS DISTINCT FROM shared.mode
  OR (recipient.mode = 'custom' AND (
    recipient.reminder_offsets IS DISTINCT FROM shared.reminder_offsets
    OR recipient.time_of_day IS DISTINCT FROM shared.time_of_day
    OR recipient.repeat_minutes IS DISTINCT FROM shared.repeat_minutes
  ))
ON CONFLICT (event_id, user_id) DO NOTHING;

-- down:
DROP FUNCTION IF EXISTS normalize_event_reminder_offsets(INTEGER[]);
DROP INDEX IF EXISTS uq_notifications_calendar_occurrence_offset;
CREATE UNIQUE INDEX IF NOT EXISTS uq_notifications_calendar_occurrence
  ON notifications (user_id, reference_id, occurrence_start)
  WHERE calendar_reminder;
DROP TABLE IF EXISTS event_reminder_overrides;
DROP TABLE IF EXISTS event_reminder_defaults;
ALTER TABLE notifications DROP COLUMN IF EXISTS reminder_offset_min;
ALTER TABLE calendar_reminder_settings DROP COLUMN IF EXISTS reminder_offsets;
