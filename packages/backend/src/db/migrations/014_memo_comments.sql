-- 014_memo_comments: threaded discussion on shared memos.
CREATE TABLE IF NOT EXISTS memo_comments (
  id          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
  memo_id     UUID        NOT NULL REFERENCES memos(id) ON DELETE CASCADE,
  author_id   UUID        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  body        TEXT        NOT NULL CHECK (length(body) BETWEEN 1 AND 4000),
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at  TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_memo_comments_memo_created
  ON memo_comments(memo_id, created_at DESC)
  WHERE deleted_at IS NULL;
