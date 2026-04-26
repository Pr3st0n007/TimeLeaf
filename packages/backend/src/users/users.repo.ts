import { getDb } from '../db/index.js';

export interface DbUserPublic {
  id: string;
  email: string;
  display_name: string;
  avatar_url: string | null;
  timezone: string;
  created_at: Date;
  updated_at: Date;
}

export async function findUserById(id: string): Promise<DbUserPublic | null> {
  const sql = getDb();
  const rows = await sql<DbUserPublic[]>`
    SELECT id, email, display_name, avatar_url, timezone, created_at, updated_at
    FROM users WHERE id = ${id} LIMIT 1
  `;
  return rows[0] ?? null;
}

export async function updateUser(
  id: string,
  params: {
    display_name?: string;
    avatar_url?: string | null;
    timezone?: string;
  },
): Promise<DbUserPublic | null> {
  const sql = getDb();
  const rows = await sql<DbUserPublic[]>`
    UPDATE users SET
      display_name = COALESCE(${params.display_name ?? null}, display_name),
      avatar_url   = CASE WHEN ${params.avatar_url !== undefined}::boolean
                      THEN ${params.avatar_url ?? null}
                      ELSE avatar_url END,
      timezone     = COALESCE(${params.timezone ?? null}, timezone),
      updated_at   = now()
    WHERE id = ${id}
    RETURNING id, email, display_name, avatar_url, timezone, created_at, updated_at
  `;
  return rows[0] ?? null;
}

export async function searchUsers(query: string, limit = 10): Promise<DbUserPublic[]> {
  const sql = getDb();
  const pattern = `%${query}%`;
  return sql<DbUserPublic[]>`
    SELECT id, email, display_name, avatar_url, timezone, created_at, updated_at
    FROM users
    WHERE display_name ILIKE ${pattern} OR email ILIKE ${pattern}
    ORDER BY display_name ASC
    LIMIT ${limit}
  `;
}
