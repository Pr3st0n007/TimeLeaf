-- Issue #265: memo-text optimistic locking and idempotent offline replays for
-- memos, memo comments, and task comments. Existing memos receive version 1.
-- Comments and reactions are independent actions and never change memos.version.

-- up:
ALTER TABLE memos ADD COLUMN IF NOT EXISTS version INTEGER NOT NULL DEFAULT 1;
ALTER TABLE memos DROP CONSTRAINT IF EXISTS memos_version_positive;
ALTER TABLE memos ADD CONSTRAINT memos_version_positive CHECK (version >= 1);
ALTER TABLE memos ADD COLUMN IF NOT EXISTS client_request_id UUID;
CREATE UNIQUE INDEX IF NOT EXISTS uq_memos_author_client_request
  ON memos(author_id, client_request_id)
  WHERE client_request_id IS NOT NULL;

ALTER TABLE memo_comments ADD COLUMN IF NOT EXISTS client_request_id UUID;
CREATE UNIQUE INDEX IF NOT EXISTS uq_memo_comments_create_request
  ON memo_comments(memo_id, author_id, client_request_id)
  WHERE client_request_id IS NOT NULL;

ALTER TABLE task_comments ADD COLUMN IF NOT EXISTS client_request_id UUID;
CREATE UNIQUE INDEX IF NOT EXISTS uq_task_comments_create_request
  ON task_comments(task_id, created_by, client_request_id)
  WHERE client_request_id IS NOT NULL;

-- down:
DROP INDEX IF EXISTS uq_task_comments_create_request;
ALTER TABLE task_comments DROP COLUMN IF EXISTS client_request_id;
DROP INDEX IF EXISTS uq_memo_comments_create_request;
ALTER TABLE memo_comments DROP COLUMN IF EXISTS client_request_id;
DROP INDEX IF EXISTS uq_memos_author_client_request;
ALTER TABLE memos DROP COLUMN IF EXISTS client_request_id;
ALTER TABLE memos DROP CONSTRAINT IF EXISTS memos_version_positive;
ALTER TABLE memos DROP COLUMN IF EXISTS version;
