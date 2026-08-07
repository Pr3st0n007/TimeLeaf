import { getDb } from '../db/index.js';
import type { DateFormat, TimeFormat, WeekStart } from '@timeleaf/shared';

export interface DbUserPublic {
  id: string;
  email: string;
  display_name: string;
  is_admin: boolean;
  avatar_url: string | null;
  timezone: string;
  use_browser_timezone: boolean;
  date_format: DateFormat;
  time_format: TimeFormat;
  week_start: WeekStart;
  created_at: Date;
  updated_at: Date;
}

export async function findUserById(id: string): Promise<DbUserPublic | null> {
  const sql = getDb();
  const rows = await sql<DbUserPublic[]>`
    SELECT id, email, display_name, is_admin, avatar_url, timezone, use_browser_timezone,
           date_format, time_format, week_start, created_at, updated_at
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
    use_browser_timezone?: boolean;
    date_format?: DateFormat;
    time_format?: TimeFormat;
    week_start?: WeekStart;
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
      use_browser_timezone = CASE WHEN ${params.use_browser_timezone !== undefined}::boolean
                              THEN ${params.use_browser_timezone ?? false}
                              ELSE use_browser_timezone END,
      date_format  = COALESCE(${params.date_format ?? null}, date_format),
      time_format  = COALESCE(${params.time_format ?? null}, time_format),
      week_start   = CASE WHEN ${params.week_start !== undefined}::boolean
                      THEN ${params.week_start ?? 1}
                      ELSE week_start END,
      updated_at   = now()
    WHERE id = ${id}
    RETURNING id, email, display_name, avatar_url, timezone, use_browser_timezone,
              date_format, time_format, week_start, created_at, updated_at, is_admin
  `;
  return rows[0] ?? null;
}

/** Escape PostgreSQL LIKE wildcards so user-search input is always literal. */
function escapeLikePattern(input: string): string {
  return input.replace(/[\\%_]/g, (character) => `\\${character}`);
}

export async function searchUsers(query: string, limit = 10): Promise<DbUserPublic[]> {
  const sql = getDb();
  const pattern = `%${escapeLikePattern(query)}%`;
  return sql<DbUserPublic[]>`
    SELECT id, email, display_name, is_admin, avatar_url, timezone, use_browser_timezone,
           date_format, time_format, week_start, created_at, updated_at
    FROM users
    WHERE (display_name ILIKE ${pattern} ESCAPE '\' OR email ILIKE ${pattern} ESCAPE '\')
    ORDER BY display_name ASC
    LIMIT ${limit}
  `;
}

export async function listUsersForAdmin(limit = 100): Promise<DbUserPublic[]> {
  const sql = getDb();
  return sql<DbUserPublic[]>`
    SELECT id, email, display_name, is_admin, avatar_url, timezone, use_browser_timezone,
           date_format, time_format, week_start, created_at, updated_at
    FROM users
    ORDER BY created_at DESC
    LIMIT ${limit}
  `;
}
