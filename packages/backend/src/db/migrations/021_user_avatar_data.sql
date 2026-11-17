-- up:
ALTER TABLE users ADD COLUMN IF NOT EXISTS avatar_data BYTEA;

-- down:
ALTER TABLE users DROP COLUMN IF EXISTS avatar_data;
