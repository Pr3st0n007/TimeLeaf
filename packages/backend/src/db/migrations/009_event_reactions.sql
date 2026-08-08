-- 009_event_reactions: emoji reactions on events.
-- Composite PK enforces "one reaction per (event, user, emoji)" so repeated
-- POSTs are idempotent. ON DELETE CASCADE removes reactions when the parent
-- event or user is deleted.

CREATE TABLE IF NOT EXISTS event_reactions (
  event_id   UUID        NOT NULL REFERENCES events(id) ON DELETE CASCADE,
  user_id    UUID        NOT NULL REFERENCES users(id)  ON DELETE CASCADE,
  emoji      TEXT        NOT NULL CHECK (length(emoji) BETWEEN 1 AND 16),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (event_id, user_id, emoji)
);

CREATE INDEX IF NOT EXISTS idx_event_reactions_event_id ON event_reactions(event_id);
