-- up:
CREATE TABLE IF NOT EXISTS push_devices (
  id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id       UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  endpoint      TEXT NOT NULL,
  instance_id   TEXT NOT NULL UNIQUE,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  last_seen_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_push_devices_user_id ON push_devices(user_id);

-- down:
DROP INDEX IF EXISTS idx_push_devices_user_id;
DROP TABLE IF EXISTS push_devices;
