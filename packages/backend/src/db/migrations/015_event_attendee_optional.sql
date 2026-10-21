-- up:
ALTER TABLE event_attendees
  ADD COLUMN is_optional BOOLEAN NOT NULL DEFAULT TRUE;

-- down:
ALTER TABLE event_attendees
  DROP COLUMN is_optional;
