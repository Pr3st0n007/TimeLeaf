-- up:
ALTER TABLE calendars ADD COLUMN IF NOT EXISTS created_by UUID REFERENCES users(id) ON DELETE SET NULL;
ALTER TABLE calendars ADD COLUMN IF NOT EXISTS client_request_id UUID;
CREATE UNIQUE INDEX IF NOT EXISTS uq_calendars_created_by_client_request
  ON calendars (created_by, client_request_id)
  WHERE client_request_id IS NOT NULL;

-- down:
DROP INDEX IF EXISTS uq_calendars_created_by_client_request;
ALTER TABLE calendars DROP COLUMN IF EXISTS client_request_id;
ALTER TABLE calendars DROP COLUMN IF EXISTS created_by;
