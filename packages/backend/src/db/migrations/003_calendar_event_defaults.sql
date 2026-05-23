-- up:
ALTER TABLE calendars
  ADD COLUMN IF NOT EXISTS timezone VARCHAR(64) NOT NULL DEFAULT 'UTC';
ALTER TABLE calendars
  ADD COLUMN IF NOT EXISTS default_event_duration_minutes INTEGER NOT NULL DEFAULT 60;
ALTER TABLE calendars
  ADD COLUMN IF NOT EXISTS default_event_start_hour INTEGER NOT NULL DEFAULT 12;

DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM information_schema.constraint_column_usage
    WHERE table_name = 'calendars' AND constraint_name = 'calendars_default_duration_check'
  ) THEN
    ALTER TABLE calendars
      ADD CONSTRAINT calendars_default_duration_check
      CHECK (default_event_duration_minutes > 0 AND default_event_duration_minutes <= 1440);
  END IF;
  IF NOT EXISTS (
    SELECT 1 FROM information_schema.constraint_column_usage
    WHERE table_name = 'calendars' AND constraint_name = 'calendars_default_start_hour_check'
  ) THEN
    ALTER TABLE calendars
      ADD CONSTRAINT calendars_default_start_hour_check
      CHECK (default_event_start_hour >= 0 AND default_event_start_hour <= 23);
  END IF;
END $$;

ALTER TABLE events
  ADD COLUMN IF NOT EXISTS timezone VARCHAR(64);

-- down:
ALTER TABLE events DROP COLUMN IF EXISTS timezone;
ALTER TABLE calendars DROP CONSTRAINT IF EXISTS calendars_default_start_hour_check;
ALTER TABLE calendars DROP CONSTRAINT IF EXISTS calendars_default_duration_check;
ALTER TABLE calendars DROP COLUMN IF EXISTS default_event_start_hour;
ALTER TABLE calendars DROP COLUMN IF EXISTS default_event_duration_minutes;
ALTER TABLE calendars DROP COLUMN IF EXISTS timezone;
