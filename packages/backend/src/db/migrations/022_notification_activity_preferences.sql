-- up:
ALTER TABLE notifications ALTER COLUMN type TYPE VARCHAR(32);
ALTER TABLE notifications DROP CONSTRAINT IF EXISTS notifications_type_check;
ALTER TABLE notifications
  ADD CONSTRAINT notifications_type_check
  CHECK (type IN (
    'reminder', 'invite', 'update', 'new_event', 'event_update',
    'calendar_invite', 'task_assignment', 'event_activity',
    'calendar_membership', 'event_unavailable'
  ));

CREATE TABLE IF NOT EXISTS user_notification_preferences (
  user_id UUID PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
  push_preferences JSONB NOT NULL DEFAULT '{
    "new_event": true,
    "event_update": true,
    "calendar_invite": true,
    "reminder": true,
    "task_assignment": true,
    "event_activity": true,
    "calendar_membership": true
  }'::jsonb,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_notifications_user_history
  ON notifications (user_id, created_at DESC, id DESC);

CREATE UNIQUE INDEX IF NOT EXISTS idx_notifications_event_unavailable_once
  ON notifications (user_id, reference_id)
  WHERE reference_type = 'event' AND type = 'event_unavailable';

-- down:
DROP INDEX IF EXISTS idx_notifications_event_unavailable_once;
UPDATE notifications
SET type = CASE
  WHEN type IN ('new_event', 'calendar_invite') THEN 'invite'
  WHEN type IN ('event_update', 'task_assignment', 'event_activity', 'calendar_membership', 'event_unavailable') THEN 'update'
  ELSE type
END
WHERE type IN (
  'new_event', 'event_update', 'calendar_invite', 'task_assignment',
  'event_activity', 'calendar_membership', 'event_unavailable'
);
ALTER TABLE notifications DROP CONSTRAINT IF EXISTS notifications_type_check;
ALTER TABLE notifications ALTER COLUMN type TYPE VARCHAR(16);
ALTER TABLE notifications
  ADD CONSTRAINT notifications_type_check
  CHECK (type IN ('reminder', 'invite', 'update'));

-- Keep the preferences table and history index so a rollback does not discard user settings or history performance.
