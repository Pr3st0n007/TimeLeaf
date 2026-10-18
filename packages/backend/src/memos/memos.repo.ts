import { getDb } from '../db/index.js';

export interface DbMemo {
  id: string;
  calendar_id: string;
  author_id: string;
  body: string;
  created_at: Date;
  updated_at: Date;
  deleted_at: Date | null;
}

export interface DbMemoWithAuthor extends DbMemo {
  author_name: string;
  comments_count?: number;
}

export async function listMemosByCalendar(calendarId: string): Promise<DbMemoWithAuthor[]> {
  const sql = getDb();
  return sql<DbMemoWithAuthor[]>`
    SELECT m.*, u.display_name AS author_name,
           COALESCE(comments.total, 0)::int AS comments_count
      FROM memos m
      JOIN users u ON u.id = m.author_id
      LEFT JOIN (
        SELECT memo_id, COUNT(*) AS total
          FROM memo_comments
         WHERE deleted_at IS NULL
         GROUP BY memo_id
      ) comments ON comments.memo_id = m.id
     WHERE m.calendar_id = ${calendarId}
       AND m.deleted_at IS NULL
     ORDER BY m.created_at DESC
  `;
}

export async function findMemoById(id: string): Promise<DbMemoWithAuthor | null> {
  const sql = getDb();
  const rows = await sql<DbMemoWithAuthor[]>`
    SELECT m.*, u.display_name AS author_name
      FROM memos m
      JOIN users u ON u.id = m.author_id
     WHERE m.id = ${id}
       AND m.deleted_at IS NULL
     LIMIT 1
  `;
  return rows[0] ?? null;
}

export async function insertMemo(params: {
  calendar_id: string;
  author_id: string;
  body: string;
}): Promise<DbMemoWithAuthor> {
  const sql = getDb();
  const rows = await sql<DbMemoWithAuthor[]>`
    WITH ins AS (
      INSERT INTO memos (calendar_id, author_id, body)
      VALUES (${params.calendar_id}, ${params.author_id}, ${params.body})
      RETURNING *
    )
    SELECT ins.*, u.display_name AS author_name
      FROM ins
      JOIN users u ON u.id = ins.author_id
  `;
  return rows[0];
}

export async function updateMemo(id: string, body: string): Promise<DbMemoWithAuthor | null> {
  const sql = getDb();
  const rows = await sql<DbMemoWithAuthor[]>`
    WITH upd AS (
      UPDATE memos
         SET body = ${body}, updated_at = now()
       WHERE id = ${id} AND deleted_at IS NULL
       RETURNING *
    )
    SELECT upd.*, u.display_name AS author_name,
           COALESCE(comments.total, 0)::int AS comments_count
      FROM upd
      JOIN users u ON u.id = upd.author_id
      LEFT JOIN (
        SELECT memo_id, COUNT(*) AS total
          FROM memo_comments
         WHERE deleted_at IS NULL
         GROUP BY memo_id
      ) comments ON comments.memo_id = upd.id
  `;
  return rows[0] ?? null;
}

export async function softDeleteMemo(id: string): Promise<boolean> {
  const sql = getDb();
  const rows = await sql<{ id: string }[]>`
    UPDATE memos
       SET deleted_at = now(), updated_at = now()
     WHERE id = ${id} AND deleted_at IS NULL
     RETURNING id
  `;
  return rows.length > 0;
}
