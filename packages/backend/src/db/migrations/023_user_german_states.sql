-- up:
-- Canonical multi-state public holiday selection. Empty array = nationwide holidays only.
-- users.german_state is kept as a legacy mirror (first sorted code, or NULL) for pre-023 readers.
ALTER TABLE users
  ADD COLUMN IF NOT EXISTS german_states VARCHAR(2)[] NOT NULL DEFAULT '{}';

-- Backfill: carry an existing single-state selection into the set. Idempotent: only rows with an empty set.
UPDATE users
SET german_states = ARRAY[german_state]::VARCHAR(2)[]
WHERE german_state IS NOT NULL
  AND cardinality(german_states) = 0;

ALTER TABLE users DROP CONSTRAINT IF EXISTS users_german_states_check;
ALTER TABLE users
  ADD CONSTRAINT users_german_states_check
    CHECK (
      german_states <@ ARRAY[
        'BW', 'BY', 'BE', 'BB', 'HB', 'HH', 'HE', 'MV',
        'NI', 'NW', 'RP', 'SL', 'SN', 'ST', 'SH', 'TH'
      ]::VARCHAR(2)[]
      AND cardinality(german_states) <= 16
    );

-- down:
-- Lossy for multi-state selections: only the legacy german_state mirror (first sorted code) survives.
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_german_states_check;
ALTER TABLE users DROP COLUMN IF EXISTS german_states;
