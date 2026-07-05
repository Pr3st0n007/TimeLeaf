-- 010_memos: Keep/Memos — unscheduled notes attached to a calendar (TimeTree-style).
-- Every accepted calendar member can read and create memos; only the author or
-- the calendar owner may edit/delete. Soft-deleted rows are retained for audit.

-- up:
CREATE TABLE IF NOT EXISTS memos (
  id           UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
  calendar_id  UUID        NOT NULL REFERENCES calendars(id) ON DELETE CASCADE,
  author_id    UUID        NOT NULL REFERENCES users(id),
  body         TEXT        NOT NULL CHECK (length(body) BETWEEN 1 AND 2000),
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at   TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_memos_calendar_deleted
  ON memos(calendar_id, deleted_at);

-- down:
DROP INDEX IF EXISTS idx_memos_calendar_deleted;
DROP TABLE IF EXISTS memos;
