-- up:
ALTER TABLE event_comments ADD COLUMN IF NOT EXISTS client_request_id UUID;
CREATE UNIQUE INDEX IF NOT EXISTS uq_event_comments_create_request
  ON event_comments(event_id, author_id, client_request_id)
  WHERE client_request_id IS NOT NULL;

ALTER TABLE notifications ALTER COLUMN type TYPE VARCHAR(32);
ALTER TABLE notifications DROP CONSTRAINT IF EXISTS notifications_type_check;
ALTER TABLE notifications
  ADD CONSTRAINT notifications_type_check
  CHECK (type IN (
    'reminder', 'invite', 'update', 'new_event', 'event_update',
    'calendar_invite', 'task_assignment', 'event_activity',
    'calendar_membership', 'event_unavailable'
  )) NOT VALID;

-- down:
ALTER TABLE notifications DROP CONSTRAINT IF EXISTS notifications_type_check;
ALTER TABLE notifications
  ADD CONSTRAINT notifications_type_check
  CHECK (type IN ('reminder', 'invite', 'update')) NOT VALID;
ALTER TABLE notifications ALTER COLUMN type TYPE VARCHAR(16);
DROP INDEX IF EXISTS uq_event_comments_create_request;
ALTER TABLE event_comments DROP COLUMN IF EXISTS client_request_id;
