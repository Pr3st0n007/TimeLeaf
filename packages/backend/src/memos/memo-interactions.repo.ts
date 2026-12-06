import { getDb } from '../db/index.js';

export interface DbMemoComment {
  id: string;
  memo_id: string;
  author_id: string;
  author_name: string;
  client_request_id: string | null;
  body: string;
  created_at: Date;
  updated_at: Date;
  deleted_at: Date | null;
}

export interface DbMemoReactionAggregate {
  emoji: string;
  count: number;
  reactedByMe: boolean;
  users: string[];
}

export async function listComments(params: {
  memoId: string;
  cursor: Date | null;
  limit: number;
}): Promise<DbMemoComment[]> {
  const sql = getDb();
  if (params.cursor) {
    return sql<DbMemoComment[]>`
      SELECT c.*, u.display_name AS author_name
        FROM memo_comments c
        JOIN users u ON u.id = c.author_id
       WHERE c.memo_id = ${params.memoId}
         AND c.deleted_at IS NULL
         AND c.created_at < ${params.cursor}
       ORDER BY c.created_at DESC
       LIMIT ${params.limit}
    `;
  }
  return sql<DbMemoComment[]>`
    SELECT c.*, u.display_name AS author_name
      FROM memo_comments c
      JOIN users u ON u.id = c.author_id
     WHERE c.memo_id = ${params.memoId}
       AND c.deleted_at IS NULL
     ORDER BY c.created_at DESC
     LIMIT ${params.limit}
  `;
}

export async function findCommentById(id: string): Promise<DbMemoComment | null> {
  const sql = getDb();
  const rows = await sql<DbMemoComment[]>`
    SELECT c.*, u.display_name AS author_name
      FROM memo_comments c
      JOIN users u ON u.id = c.author_id
     WHERE c.id = ${id} AND c.deleted_at IS NULL
     LIMIT 1
  `;
  return rows[0] ?? null;
}

/** Includes soft-deleted comments so repeated deletes can be acknowledged. */
export async function findCommentByIdIncludingDeleted(id: string): Promise<DbMemoComment | null> {
  const sql = getDb();
  const rows = await sql<DbMemoComment[]>`
    SELECT c.*, u.display_name AS author_name
      FROM memo_comments c
      JOIN users u ON u.id = c.author_id
     WHERE c.id = ${id}
     LIMIT 1
  `;
  return rows[0] ?? null;
}

/**
 * Inserts a comment. A replay with the same client_request_id returns the
 * original row (possibly soft-deleted since) with `created: false`.
 */
export async function insertComment(params: {
  memoId: string;
  authorId: string;
  body: string;
  clientRequestId?: string;
}): Promise<{ comment: DbMemoComment; created: boolean }> {
  const sql = getDb();
  const rows = await sql<DbMemoComment[]>`
    WITH inserted AS (
      INSERT INTO memo_comments (memo_id, author_id, body, client_request_id)
      VALUES (${params.memoId}, ${params.authorId}, ${params.body}, ${params.clientRequestId ?? null})
      ON CONFLICT (memo_id, author_id, client_request_id)
        WHERE client_request_id IS NOT NULL
        DO NOTHING
      RETURNING *
    )
    SELECT inserted.*, u.display_name AS author_name
      FROM inserted
      JOIN users u ON u.id = inserted.author_id
  `;
  if (rows[0]) return { comment: rows[0], created: true };
  if (!params.clientRequestId) throw new Error('Memo comment insert returned no row');

  const existing = await sql<DbMemoComment[]>`
    SELECT c.*, u.display_name AS author_name
      FROM memo_comments c
      JOIN users u ON u.id = c.author_id
     WHERE c.memo_id = ${params.memoId}
       AND c.author_id = ${params.authorId}
       AND c.client_request_id = ${params.clientRequestId}
     LIMIT 1
  `;
  if (!existing[0]) throw new Error('Idempotent memo comment insert could not find the existing comment');
  return { comment: existing[0], created: false };
}

export async function updateComment(id: string, body: string): Promise<DbMemoComment | null> {
  const sql = getDb();
  const rows = await sql<DbMemoComment[]>`
    WITH updated AS (
      UPDATE memo_comments
         SET body = ${body}, updated_at = now()
       WHERE id = ${id} AND deleted_at IS NULL
       RETURNING *
    )
    SELECT updated.*, u.display_name AS author_name
      FROM updated
      JOIN users u ON u.id = updated.author_id
  `;
  return rows[0] ?? null;
}

export async function softDeleteComment(id: string): Promise<boolean> {
  const sql = getDb();
  const rows = await sql<{ id: string }[]>`
    UPDATE memo_comments
       SET deleted_at = now(), updated_at = now()
     WHERE id = ${id} AND deleted_at IS NULL
     RETURNING id
  `;
  return rows.length > 0;
}

export async function listReactions(memoId: string, viewerId: string): Promise<DbMemoReactionAggregate[]> {
  const sql = getDb();
  return sql<DbMemoReactionAggregate[]>`
    SELECT
      emoji,
      COUNT(*)::int AS count,
      BOOL_OR(user_id = ${viewerId}) AS "reactedByMe",
      (ARRAY_AGG(user_id ORDER BY created_at))[1:20] AS users
    FROM memo_reactions
    WHERE memo_id = ${memoId}
    GROUP BY emoji
    ORDER BY count DESC, emoji ASC
  `;
}

export async function addReaction(memoId: string, userId: string, emoji: string): Promise<void> {
  const sql = getDb();
  await sql`
    INSERT INTO memo_reactions (memo_id, user_id, emoji)
    VALUES (${memoId}, ${userId}, ${emoji})
    ON CONFLICT (memo_id, user_id, emoji) DO NOTHING
  `;
}

export async function removeReaction(memoId: string, userId: string, emoji: string): Promise<void> {
  const sql = getDb();
  await sql`
    DELETE FROM memo_reactions
     WHERE memo_id = ${memoId} AND user_id = ${userId} AND emoji = ${emoji}
  `;
}
