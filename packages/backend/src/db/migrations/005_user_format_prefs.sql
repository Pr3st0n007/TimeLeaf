-- up:
ALTER TABLE users
  ADD COLUMN IF NOT EXISTS date_format VARCHAR(16) NOT NULL DEFAULT 'auto',
  ADD COLUMN IF NOT EXISTS time_format VARCHAR(8)  NOT NULL DEFAULT 'auto',
  ADD COLUMN IF NOT EXISTS week_start  SMALLINT    NOT NULL DEFAULT 1;

ALTER TABLE users
  DROP CONSTRAINT IF EXISTS users_date_format_check,
  DROP CONSTRAINT IF EXISTS users_time_format_check,
  DROP CONSTRAINT IF EXISTS users_week_start_check;

ALTER TABLE users
  ADD CONSTRAINT users_date_format_check
    CHECK (date_format IN ('auto','iso','eu_dot','eu_slash','us_slash','long')),
  ADD CONSTRAINT users_time_format_check
    CHECK (time_format IN ('auto','h24','h12')),
  ADD CONSTRAINT users_week_start_check
    CHECK (week_start IN (0, 1));

-- down:
ALTER TABLE users
  DROP CONSTRAINT IF EXISTS users_date_format_check,
  DROP CONSTRAINT IF EXISTS users_time_format_check,
  DROP CONSTRAINT IF EXISTS users_week_start_check;

ALTER TABLE users
  DROP COLUMN IF EXISTS date_format,
  DROP COLUMN IF EXISTS time_format,
  DROP COLUMN IF EXISTS week_start;
