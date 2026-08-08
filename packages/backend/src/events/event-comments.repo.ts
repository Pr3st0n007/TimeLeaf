import { getDb } from '../db/index.js';

export interface DbEventComment {
  id: string;
  event_id: string;
  author_id: string;
  body: string;
  created_at: Date;
  updated_at: Date;
  deleted_at: Date | null;
}

/**
 * Cursor-paginated list ordered newest-first.
 * `cursor` is the created_at of the oldest item already received; the next
 * page returns rows strictly older than the cursor.
 */
export async function listComments(params: {
  eventId: string;
  cursor: Date | null;
  limit: number;
}): Promise<DbEventComment[]> {
  const sql = getDb();
  if (params.cursor) {
    return sql<DbEventComment[]>`
      SELECT * FROM event_comments
      WHERE event_id = ${params.eventId}
        AND deleted_at IS NULL
        AND created_at < ${params.cursor}
      ORDER BY created_at DESC
      LIMIT ${params.limit}
    `;
  }
  return sql<DbEventComment[]>`
    SELECT * FROM event_comments
    WHERE event_id = ${params.eventId}
      AND deleted_at IS NULL
    ORDER BY created_at DESC
    LIMIT ${params.limit}
  `;
}

export async function findCommentById(id: string): Promise<DbEventComment | null> {
  const sql = getDb();
  const rows = await sql<DbEventComment[]>`
    SELECT * FROM event_comments WHERE id = ${id} AND deleted_at IS NULL LIMIT 1
  `;
  return rows[0] ?? null;
}

export async function insertComment(params: {
  event_id: string;
  author_id: string;
  body: string;
}): Promise<DbEventComment> {
  const sql = getDb();
  const rows = await sql<DbEventComment[]>`
    INSERT INTO event_comments (event_id, author_id, body)
    VALUES (${params.event_id}, ${params.author_id}, ${params.body})
    RETURNING *
  `;
  return rows[0];
}

export async function updateComment(id: string, body: string): Promise<DbEventComment | null> {
  const sql = getDb();
  const rows = await sql<DbEventComment[]>`
    UPDATE event_comments
       SET body = ${body}, updated_at = now()
     WHERE id = ${id} AND deleted_at IS NULL
     RETURNING *
  `;
  return rows[0] ?? null;
}

export async function softDeleteComment(id: string): Promise<DbEventComment | null> {
  const sql = getDb();
  const rows = await sql<DbEventComment[]>`
    UPDATE event_comments
       SET deleted_at = now(), updated_at = now()
     WHERE id = ${id} AND deleted_at IS NULL
     RETURNING *
  `;
  return rows[0] ?? null;
}
