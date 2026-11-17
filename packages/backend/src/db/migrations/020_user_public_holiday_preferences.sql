-- up:
ALTER TABLE users
  ADD COLUMN IF NOT EXISTS german_state VARCHAR(2),
  ADD COLUMN IF NOT EXISTS public_holidays_enabled BOOLEAN NOT NULL DEFAULT TRUE;

ALTER TABLE users DROP CONSTRAINT IF EXISTS users_german_state_check;
ALTER TABLE users
  ADD CONSTRAINT users_german_state_check
    CHECK (german_state IS NULL OR german_state IN (
      'BW', 'BY', 'BE', 'BB', 'HB', 'HH', 'HE', 'MV',
      'NI', 'NW', 'RP', 'SL', 'SN', 'ST', 'SH', 'TH'
    ));

-- down:
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_german_state_check;
ALTER TABLE users
  DROP COLUMN IF EXISTS german_state,
  DROP COLUMN IF EXISTS public_holidays_enabled;
