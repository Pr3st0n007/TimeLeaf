import { getDb } from '../db/index.js';

export interface DbTaskComment {
  id: string;
  task_id: string;
  created_by: string;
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

export async function createComment(params: {
  task_id: string;
  created_by: string;
  body: string;
}): Promise<DbTaskComment> {
  const sql = getDb();
  const rows = await sql<DbTaskComment[]>`
    INSERT INTO task_comments (task_id, created_by, body)
    VALUES (${params.task_id}, ${params.created_by}, ${params.body})
    RETURNING *
  `;
  return rows[0];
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

export async function deleteComment(
  id: string,
  taskId: string,
  createdBy: string,
): Promise<boolean> {
  const sql = getDb();
  const rows = await sql<{ id: string }[]>`
    UPDATE task_comments SET deleted_at = now(), updated_at = now()
    WHERE id = ${id} AND task_id = ${taskId} AND created_by = ${createdBy} AND deleted_at IS NULL
    RETURNING id
  `;
  return rows.length > 0;
}
