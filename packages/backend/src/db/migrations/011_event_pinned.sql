-- 011_event_pinned: pinned flag for events (TimeTree-style "sort/pin").
-- Pinned events can be surfaced at the top of client-side lists.

-- up:
ALTER TABLE events ADD COLUMN IF NOT EXISTS pinned BOOLEAN NOT NULL DEFAULT FALSE;

-- down:
ALTER TABLE events DROP COLUMN IF EXISTS pinned;
