-- up:
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_week_start_check;
ALTER TABLE users
  ADD CONSTRAINT users_week_start_check
    CHECK (week_start IN (0, 1, 6));

-- down:
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_week_start_check;
-- Reset any Saturday values to Monday to satisfy the previous constraint.
UPDATE users SET week_start = 1 WHERE week_start = 6;
ALTER TABLE users
  ADD CONSTRAINT users_week_start_check
    CHECK (week_start IN (0, 1));
