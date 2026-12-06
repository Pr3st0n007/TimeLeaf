import { getDb } from '../db/index.js';

export interface DbMemo {
  id: string;
  calendar_id: string;
  author_id: string;
  body: string;
  version: number;
  client_request_id: string | null;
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

/** Includes soft-deleted memos so replays can distinguish deleted from unknown. */
export async function findMemoByIdIncludingDeleted(id: string): Promise<DbMemoWithAuthor | null> {
  const sql = getDb();
  const rows = await sql<DbMemoWithAuthor[]>`
    SELECT m.*, u.display_name AS author_name,
           (SELECT COUNT(*)::int FROM memo_comments c
             WHERE c.memo_id = m.id AND c.deleted_at IS NULL) AS comments_count
      FROM memos m
      JOIN users u ON u.id = m.author_id
     WHERE m.id = ${id}
     LIMIT 1
  `;
  return rows[0] ?? null;
}

/**
 * Inserts a memo. With a client_request_id, a replay returns the originally
 * created row (possibly soft-deleted since) and `created: false`.
 */
export async function insertMemo(params: {
  calendar_id: string;
  author_id: string;
  body: string;
  client_request_id?: string;
}): Promise<{ memo: DbMemoWithAuthor; created: boolean }> {
  const sql = getDb();
  const rows = await sql<DbMemoWithAuthor[]>`
    WITH ins AS (
      INSERT INTO memos (calendar_id, author_id, body, client_request_id)
      VALUES (${params.calendar_id}, ${params.author_id}, ${params.body}, ${params.client_request_id ?? null})
      ON CONFLICT (author_id, client_request_id) WHERE client_request_id IS NOT NULL DO NOTHING
      RETURNING *
    )
    SELECT ins.*, u.display_name AS author_name, 0 AS comments_count
      FROM ins
      JOIN users u ON u.id = ins.author_id
  `;
  if (rows[0]) return { memo: rows[0], created: true };
  if (!params.client_request_id) throw new Error('Memo insert returned no row');

  const existing = await sql<{ id: string }[]>`
    SELECT id FROM memos
     WHERE author_id = ${params.author_id} AND client_request_id = ${params.client_request_id}
     LIMIT 1
  `;
  const memo = existing[0] ? await findMemoByIdIncludingDeleted(existing[0].id) : null;
  if (!memo) throw new Error('Idempotent memo insert could not find the existing memo');
  return { memo, created: false };
}

/**
 * Atomically replaces the memo text. With `expectedVersion`, the write only
 * happens if the row is still at that version. An identical body is never
 * written, so it neither bumps the version nor counts as a change.
 * Returns null when no row was written; callers classify the outcome.
 */
export async function updateMemo(
  id: string,
  body: string,
  expectedVersion?: number,
): Promise<DbMemoWithAuthor | null> {
  const sql = getDb();
  const rows = await sql<DbMemoWithAuthor[]>`
    WITH upd AS (
      UPDATE memos
         SET body = ${body}, version = version + 1, updated_at = now()
       WHERE id = ${id}
         AND deleted_at IS NULL
         AND body IS DISTINCT FROM ${body}
         AND (${expectedVersion ?? null}::int IS NULL OR version = ${expectedVersion ?? null}::int)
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

/** Atomic soft delete; with `expectedVersion` only deletes that exact version. */
export async function softDeleteMemo(id: string, expectedVersion?: number): Promise<boolean> {
  const sql = getDb();
  const rows = await sql<{ id: string }[]>`
    UPDATE memos
       SET deleted_at = now(), updated_at = now(), version = version + 1
     WHERE id = ${id}
       AND deleted_at IS NULL
       AND (${expectedVersion ?? null}::int IS NULL OR version = ${expectedVersion ?? null}::int)
     RETURNING id
  `;
  return rows.length > 0;
}
