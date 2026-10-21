-- up:
ALTER TABLE event_attendees
  ALTER COLUMN is_optional SET DEFAULT FALSE;

-- down:
ALTER TABLE event_attendees
  ALTER COLUMN is_optional SET DEFAULT TRUE;
