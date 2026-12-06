import { getDb } from '../db/index.js';

export interface DbTaskComment {
  id: string;
  task_id: string;
  created_by: string;
  client_request_id: string | null;
  body: string;
  created_at: Date;
  updated_at: Date;
  deleted_at: Date | null;
  author_display_name?: string;
  author_avatar_url?: string | null;
}

export async function listComments(
  taskId: string,
  limit: number,
  offset: number,
): Promise<{ comments: DbTaskComment[]; total: number }> {
  const sql = getDb();
  const [comments, totals] = await Promise.all([
    sql<DbTaskComment[]>`
      SELECT tc.*, u.display_name AS author_display_name, u.avatar_url AS author_avatar_url
      FROM task_comments tc
      JOIN users u ON u.id = tc.created_by
      WHERE tc.task_id = ${taskId} AND tc.deleted_at IS NULL
      ORDER BY tc.created_at ASC
      LIMIT ${limit} OFFSET ${offset}
    `,
    sql<[{ count: string }]>`
      SELECT COUNT(*) AS count FROM task_comments WHERE task_id = ${taskId} AND deleted_at IS NULL
    `,
  ]);
  return { comments, total: parseInt(totals[0]?.count ?? '0', 10) };
}

/**
 * Inserts a comment. A replay with the same client_request_id returns the
 * original row (possibly soft-deleted since) with `created: false`.
 */
export async function createComment(params: {
  task_id: string;
  created_by: string;
  body: string;
  client_request_id?: string;
}): Promise<{ comment: DbTaskComment; created: boolean }> {
  const sql = getDb();
  const rows = await sql<DbTaskComment[]>`
    INSERT INTO task_comments (task_id, created_by, body, client_request_id)
    VALUES (${params.task_id}, ${params.created_by}, ${params.body}, ${params.client_request_id ?? null})
    ON CONFLICT (task_id, created_by, client_request_id)
      WHERE client_request_id IS NOT NULL
      DO NOTHING
    RETURNING *
  `;
  if (rows[0]) return { comment: rows[0], created: true };
  if (!params.client_request_id) throw new Error('Task comment insert returned no row');

  const existing = await sql<DbTaskComment[]>`
    SELECT * FROM task_comments
     WHERE task_id = ${params.task_id}
       AND created_by = ${params.created_by}
       AND client_request_id = ${params.client_request_id}
     LIMIT 1
  `;
  if (!existing[0]) throw new Error('Idempotent task comment insert could not find the existing comment');
  return { comment: existing[0], created: false };
}

export async function findCommentById(id: string): Promise<DbTaskComment | null> {
  const sql = getDb();
  const rows = await sql<DbTaskComment[]>`
    SELECT * FROM task_comments WHERE id = ${id} AND deleted_at IS NULL LIMIT 1
  `;
  return rows[0] ?? null;
}

export async function updateComment(
  id: string,
  taskId: string,
  createdBy: string,
  body: string,
): Promise<DbTaskComment | null> {
  const sql = getDb();
  const rows = await sql<DbTaskComment[]>`
    UPDATE task_comments SET body = ${body}, updated_at = now()
    WHERE id = ${id} AND task_id = ${taskId} AND created_by = ${createdBy} AND deleted_at IS NULL
    RETURNING *
  `;
  return rows[0] ?? null;
}

/**
 * Soft-deletes the caller's own comment. Returns 'deleted' or
 * 'already_deleted' (idempotent replay), or null if the caller does not own a
 * comment with this id on this task.
 */
export async function deleteComment(
  id: string,
  taskId: string,
  createdBy: string,
): Promise<'deleted' | 'already_deleted' | null> {
  const sql = getDb();
  const rows = await sql<{ id: string }[]>`
    UPDATE task_comments SET deleted_at = now(), updated_at = now()
    WHERE id = ${id} AND task_id = ${taskId} AND created_by = ${createdBy} AND deleted_at IS NULL
    RETURNING id
  `;
  if (rows.length > 0) return 'deleted';
  const existing = await sql<{ id: string }[]>`
    SELECT id FROM task_comments
    WHERE id = ${id} AND task_id = ${taskId} AND created_by = ${createdBy} AND deleted_at IS NOT NULL
    LIMIT 1
  `;
  return existing.length > 0 ? 'already_deleted' : null;
}
