-- 012_recurrence_and_reminder_delivery: persist compatibility schema and durable reminder delivery state.
-- up:
ALTER TABLE events
  ADD COLUMN IF NOT EXISTS recurrence_exceptions TIMESTAMPTZ[] NOT NULL DEFAULT '{}';

ALTER TABLE tasks
  ADD COLUMN IF NOT EXISTS recurrence_rule TEXT,
  ADD COLUMN IF NOT EXISTS recurrence_until TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS recurrence_exceptions TIMESTAMPTZ[] NOT NULL DEFAULT '{}',
  ADD COLUMN IF NOT EXISTS parent_task_id UUID REFERENCES tasks(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS reminder_offsets INTEGER[] NOT NULL DEFAULT '{}';

CREATE INDEX IF NOT EXISTS idx_tasks_parent_task_id ON tasks(parent_task_id);
CREATE INDEX IF NOT EXISTS idx_tasks_recurrence
  ON tasks(recurrence_rule)
  WHERE recurrence_rule IS NOT NULL;

ALTER TABLE notifications
  ADD COLUMN IF NOT EXISTS delivery_claimed_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS delivery_attempts INTEGER NOT NULL DEFAULT 0;

CREATE INDEX IF NOT EXISTS idx_notifications_due_unclaimed
  ON notifications(trigger_at, delivery_claimed_at)
  WHERE sent_at IS NULL;

CREATE TABLE IF NOT EXISTS event_reminder_deliveries (
  id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  event_reminder_id   UUID NOT NULL REFERENCES event_reminders(id) ON DELETE CASCADE,
  occurrence_start    TIMESTAMPTZ NOT NULL,
  notification_id     UUID REFERENCES notifications(id) ON DELETE SET NULL,
  delivery_claimed_at TIMESTAMPTZ,
  delivery_attempts   INTEGER NOT NULL DEFAULT 0,
  sent_at             TIMESTAMPTZ,
  created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT uq_event_reminder_deliveries_occurrence
    UNIQUE (event_reminder_id, occurrence_start)
);

CREATE INDEX IF NOT EXISTS idx_event_reminder_deliveries_due
  ON event_reminder_deliveries(sent_at, delivery_claimed_at)
  WHERE sent_at IS NULL;

DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1
    FROM pg_constraint
    WHERE conname = 'chk_event_reminders_offset_nonnegative'
      AND conrelid = 'event_reminders'::regclass
  ) THEN
    ALTER TABLE event_reminders
      ADD CONSTRAINT chk_event_reminders_offset_nonnegative
      CHECK (offset_min >= 0);
  END IF;
END $$;

-- down:
ALTER TABLE event_reminders
  DROP CONSTRAINT IF EXISTS chk_event_reminders_offset_nonnegative;

DROP INDEX IF EXISTS idx_event_reminder_deliveries_due;
DROP TABLE IF EXISTS event_reminder_deliveries;

DROP INDEX IF EXISTS idx_notifications_due_unclaimed;
ALTER TABLE notifications
  DROP COLUMN IF EXISTS delivery_attempts,
  DROP COLUMN IF EXISTS delivery_claimed_at;

DROP INDEX IF EXISTS idx_tasks_recurrence;
DROP INDEX IF EXISTS idx_tasks_parent_task_id;
ALTER TABLE tasks
  DROP COLUMN IF EXISTS reminder_offsets,
  DROP COLUMN IF EXISTS parent_task_id,
  DROP COLUMN IF EXISTS recurrence_exceptions,
  DROP COLUMN IF EXISTS recurrence_until,
  DROP COLUMN IF EXISTS recurrence_rule;

ALTER TABLE events
  DROP COLUMN IF EXISTS recurrence_exceptions;
