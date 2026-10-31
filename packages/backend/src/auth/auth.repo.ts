import { getDb } from '../db/index.js';

export interface DbUser {
  id: string;
  username: string;
  email: string | null;
  password_hash: string;
  display_name: string;
  is_admin: boolean;
  avatar_url: string | null;
  timezone: string;
  language: 'en' | 'de' | 'es';
  default_event_calendar_id: string | null;
  default_task_calendar_id: string | null;
  default_memo_calendar_id: string | null;
  created_at: Date;
  updated_at: Date;
}

export interface DbRefreshToken {
  id: string;
  user_id: string;
  token_hash: string;
  issued_at: Date;
  expires_at: Date;
  revoked_at: Date | null;
  user_agent: string | null;
  ip_addr: string | null;
  replaced_by_token_id: string | null;
  created_at: Date;
  updated_at: Date;
}

export async function findUserByLoginIdentifier(identifier: string): Promise<DbUser | null> {
  const sql = getDb();
  const rows = await sql<DbUser[]>`
    SELECT * FROM users
    WHERE lower(username) = lower(${identifier})
       OR email = ${identifier}
    LIMIT 1
  `;
  return rows[0] ?? null;
}

export async function findUserByUsername(username: string): Promise<DbUser | null> {
  const sql = getDb();
  const rows = await sql<DbUser[]>`
    SELECT * FROM users
    WHERE lower(username) = lower(${username})
    LIMIT 1
  `;
  return rows[0] ?? null;
}

export async function findUserById(id: string): Promise<DbUser | null> {
  const sql = getDb();
  const rows = await sql<DbUser[]>`SELECT * FROM users WHERE id = ${id} LIMIT 1`;
  return rows[0] ?? null;
}

export async function createUser(params: {
  username: string;
  email: string | null;
  password_hash: string;
  display_name: string;
  timezone: string;
  language: 'en' | 'de' | 'es';
  is_admin?: boolean;
  personal_calendar_name: string;
}): Promise<DbUser> {
  const sql = getDb();
  return sql.begin(async (tx) => {
    const [user] = await tx<DbUser[]>`
      INSERT INTO users (username, email, password_hash, display_name, timezone, language, is_admin)
      VALUES (${params.username}, ${params.email}, ${params.password_hash}, ${params.display_name}, ${params.timezone}, ${params.language}, ${params.is_admin ?? false})
      RETURNING *
    `;
    const [calendar] = await tx<{ id: string }[]>`
      INSERT INTO calendars (
        owner_id, personal_user_id, name, color, is_default,
        default_event_assignment, default_task_assignment
      )
      VALUES (${user.id}, ${user.id}, ${params.personal_calendar_name}, '#2E6F40', TRUE, 'creator', 'creator')
      RETURNING id
    `;
    await tx`
      INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at)
      VALUES (${calendar.id}, ${user.id}, 'owner', now())
    `;
    const [createdUser] = await tx<DbUser[]>`
      UPDATE users SET
        default_event_calendar_id = ${calendar.id},
        default_task_calendar_id = ${calendar.id},
        default_memo_calendar_id = ${calendar.id},
        updated_at = now()
      WHERE id = ${user.id}
      RETURNING *
    `;
    return createdUser;
  });
}

export async function createRefreshToken(params: {
  user_id: string;
  token_hash: string;
  expires_at: Date;
  user_agent: string | null;
  ip_addr: string | null;
}): Promise<DbRefreshToken> {
  const sql = getDb();
  const rows = await sql<DbRefreshToken[]>`
    INSERT INTO refresh_tokens (user_id, token_hash, expires_at, user_agent, ip_addr)
    VALUES (${params.user_id}, ${params.token_hash}, ${params.expires_at}, ${params.user_agent}, ${params.ip_addr})
    RETURNING *
  `;
  return rows[0];
}

export async function findRefreshToken(tokenHash: string): Promise<DbRefreshToken | null> {
  const sql = getDb();
  const rows = await sql<DbRefreshToken[]>`SELECT * FROM refresh_tokens WHERE token_hash = ${tokenHash} LIMIT 1`;
  return rows[0] ?? null;
}

export async function revokeRefreshToken(id: string, replacedById?: string): Promise<void> {
  const sql = getDb();
  if (replacedById) {
    await sql`
      UPDATE refresh_tokens
      SET revoked_at = now(), replaced_by_token_id = ${replacedById}, updated_at = now()
      WHERE id = ${id}
    `;
  } else {
    await sql`
      UPDATE refresh_tokens
      SET revoked_at = now(), updated_at = now()
      WHERE id = ${id}
    `;
  }
}

export async function revokeAllTokensForUser(userId: string): Promise<void> {
  const sql = getDb();
  await sql`
    UPDATE refresh_tokens
    SET revoked_at = now(), updated_at = now()
    WHERE user_id = ${userId} AND revoked_at IS NULL
  `;
}

export async function updateUserPasswordHash(userId: string, passwordHash: string): Promise<boolean> {
  const sql = getDb();
  const rows = await sql<{ id: string }[]>`
    UPDATE users
    SET password_hash = ${passwordHash}, updated_at = now()
    WHERE id = ${userId}
    RETURNING id
  `;
  return rows.length > 0;
}
