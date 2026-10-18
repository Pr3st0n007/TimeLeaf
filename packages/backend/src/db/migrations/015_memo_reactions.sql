-- 015_memo_reactions: idempotent emoji reactions on shared memos.
CREATE TABLE IF NOT EXISTS memo_reactions (
  memo_id    UUID        NOT NULL REFERENCES memos(id) ON DELETE CASCADE,
  user_id    UUID        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  emoji      TEXT        NOT NULL CHECK (length(emoji) BETWEEN 1 AND 16),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (memo_id, user_id, emoji)
);

CREATE INDEX IF NOT EXISTS idx_memo_reactions_memo_id
  ON memo_reactions(memo_id);
