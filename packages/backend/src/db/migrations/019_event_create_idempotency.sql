-- up:
ALTER TABLE events ADD COLUMN IF NOT EXISTS client_request_id UUID;
CREATE UNIQUE INDEX IF NOT EXISTS uq_events_created_by_client_request
  ON events (created_by, client_request_id)
  WHERE client_request_id IS NOT NULL;

-- down:
DROP INDEX IF EXISTS uq_events_created_by_client_request;
ALTER TABLE events DROP COLUMN IF EXISTS client_request_id;
