-- 008_event_comments: chat-style comments on events.
-- Each calendar member can post comments on any event in that calendar.
-- Soft-deleted (deleted_at) entries are retained for audit but hidden from listings.

CREATE TABLE IF NOT EXISTS event_comments (
  id          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
  event_id    UUID        NOT NULL REFERENCES events(id) ON DELETE CASCADE,
  author_id   UUID        NOT NULL REFERENCES users(id)  ON DELETE CASCADE,
  body        TEXT        NOT NULL CHECK (length(body) BETWEEN 1 AND 4000),
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at  TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_event_comments_event_created
  ON event_comments(event_id, created_at DESC);
