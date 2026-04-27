-- up:
CREATE TABLE IF NOT EXISTS event_attachments (
  id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  event_id         UUID NOT NULL REFERENCES events(id) ON DELETE CASCADE,
  uploaded_by      UUID NOT NULL REFERENCES users(id),
  original_name    VARCHAR(255) NOT NULL,
  stored_name      VARCHAR(255) NOT NULL UNIQUE,
  mime_type        VARCHAR(120) NOT NULL,
  size_bytes       BIGINT NOT NULL CHECK (size_bytes > 0),
  storage_path     TEXT NOT NULL,
  checksum_sha256  CHAR(64),
  created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at       TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_event_attachments_event_id
  ON event_attachments(event_id)
  WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_event_attachments_uploaded_by
  ON event_attachments(uploaded_by)
  WHERE deleted_at IS NULL;

-- down:
DROP TABLE IF EXISTS event_attachments CASCADE;
