import { getDb } from '../db/index.js';
import type { DateFormat, GermanState, Language, TimeFormat, WeekStart } from '@timeleaf/shared';

export type DeleteUserStatus = 'deleted' | 'not_found' | 'last_admin';

export interface DbUserPublic {
  id: string;
  username: string;
  email: string | null;
  display_name: string;
  is_admin: boolean;
  avatar_url: string | null;
  timezone: string;
  use_browser_timezone: boolean;
  language: Language;
  date_format: DateFormat;
  time_format: TimeFormat;
  week_start: WeekStart;
  german_state: GermanState | null;
  german_states: GermanState[];
  public_holidays_enabled: boolean;
  default_event_calendar_id: string;
  default_task_calendar_id: string;
  default_memo_calendar_id: string;
  created_at: Date;
  updated_at: Date;
}

export async function findUserById(id: string): Promise<DbUserPublic | null> {
  const sql = getDb();
  const rows = await sql<DbUserPublic[]>`
    SELECT id, username, email, display_name, is_admin, avatar_url, timezone, use_browser_timezone,
          language, date_format, time_format, week_start, default_event_calendar_id,
          german_state, german_states, public_holidays_enabled, default_task_calendar_id, default_memo_calendar_id,
          created_at, updated_at
    FROM users WHERE id = ${id} LIMIT 1
  `;
  return rows[0] ?? null;
}

export async function updateUser(
  id: string,
  params: {
    display_name?: string;
    timezone?: string;
    use_browser_timezone?: boolean;
    language?: Language;
    date_format?: DateFormat;
    time_format?: TimeFormat;
    week_start?: WeekStart;
    german_states?: GermanState[];
    public_holidays_enabled?: boolean;
    default_event_calendar_id?: string;
    default_task_calendar_id?: string;
    default_memo_calendar_id?: string;
  },
): Promise<DbUserPublic | null> {
  const sql = getDb();
  // The legacy german_state column is always derived from the canonical set (first sorted code or NULL).
  const statesProvided = params.german_states !== undefined;
  const states = params.german_states ?? [];
  const legacyState = states[0] ?? null;
  const statesArray = sql.array(states, 1043);
  const rows = await sql<DbUserPublic[]>`
    UPDATE users SET
      display_name = COALESCE(${params.display_name ?? null}, display_name),
      timezone     = COALESCE(${params.timezone ?? null}, timezone),
      use_browser_timezone = CASE WHEN ${params.use_browser_timezone !== undefined}::boolean
                              THEN ${params.use_browser_timezone ?? false}
                              ELSE use_browser_timezone END,
      language     = COALESCE(${params.language ?? null}, language),
      date_format  = COALESCE(${params.date_format ?? null}, date_format),
      time_format  = COALESCE(${params.time_format ?? null}, time_format),
      week_start   = CASE WHEN ${params.week_start !== undefined}::boolean
                      THEN ${params.week_start ?? 1}
                      ELSE week_start END,
      german_states = CASE WHEN ${statesProvided}::boolean
                        THEN ${statesArray}::VARCHAR(2)[]
                        ELSE german_states END,
      german_state = CASE WHEN ${statesProvided}::boolean
                      THEN ${legacyState}::VARCHAR(2)
                      ELSE german_state END,
      public_holidays_enabled = CASE WHEN ${params.public_holidays_enabled !== undefined}::boolean
                                 THEN ${params.public_holidays_enabled ?? true}
                                 ELSE public_holidays_enabled END,
              default_event_calendar_id = COALESCE(${params.default_event_calendar_id ?? null}, default_event_calendar_id),
              default_task_calendar_id = COALESCE(${params.default_task_calendar_id ?? null}, default_task_calendar_id),
              default_memo_calendar_id = COALESCE(${params.default_memo_calendar_id ?? null}, default_memo_calendar_id),
      updated_at   = now()
    WHERE id = ${id}
    RETURNING id, username, email, display_name, avatar_url, timezone, use_browser_timezone,
              language, date_format, time_format, week_start, default_event_calendar_id,
              german_state, german_states, public_holidays_enabled, default_task_calendar_id, default_memo_calendar_id,
              created_at, updated_at, is_admin
  `;
  return rows[0] ?? null;
}

export async function updateUserAvatar(id: string, data: Buffer, avatarUrl: string): Promise<DbUserPublic | null> {
  const sql = getDb();
  const rows = await sql<DbUserPublic[]>`
    UPDATE users
    SET avatar_data = ${data}, avatar_url = ${avatarUrl}, updated_at = now()
    WHERE id = ${id}
    RETURNING id, username, email, display_name, avatar_url, timezone, use_browser_timezone,
              language, date_format, time_format, week_start, default_event_calendar_id,
              german_state, german_states, public_holidays_enabled, default_task_calendar_id, default_memo_calendar_id,
              created_at, updated_at, is_admin
  `;
  return rows[0] ?? null;
}

export async function findUserAvatar(userId: string): Promise<Buffer | null> {
  const sql = getDb();
  const rows = await sql<{ avatar_data: Buffer | null }[]>`
    SELECT avatar_data
    FROM users
    WHERE id = ${userId}
    LIMIT 1
  `;
  return rows[0]?.avatar_data ?? null;
}

export async function searchUsers(query: string, visibleIds: string[], limit = 10): Promise<DbUserPublic[]> {
  const sql = getDb();
  const needle = query.toLowerCase();
  return sql<DbUserPublic[]>`
    SELECT id, username, email, display_name, is_admin, avatar_url, timezone, use_browser_timezone,
      language, date_format, time_format, week_start, default_event_calendar_id,
      german_state, german_states, public_holidays_enabled, default_task_calendar_id, default_memo_calendar_id,
      created_at, updated_at
    FROM users
    WHERE (id = ANY(${visibleIds}::uuid[]) OR lower(username) = ${needle}) AND (
      strpos(lower(display_name), ${needle}) > 0
      OR strpos(lower(username), ${needle}) > 0
    )
    ORDER BY display_name ASC, username ASC
    LIMIT ${limit}
  `;
}

export async function listUsersForAdmin(limit = 100): Promise<DbUserPublic[]> {
  const sql = getDb();
  return sql<DbUserPublic[]>`
    SELECT id, username, email, display_name, is_admin, avatar_url, timezone, use_browser_timezone,
      language, date_format, time_format, week_start, default_event_calendar_id,
      german_state, german_states, public_holidays_enabled, default_task_calendar_id, default_memo_calendar_id,
      created_at, updated_at
    FROM users
    ORDER BY created_at DESC
    LIMIT ${limit}
  `;
}

export async function deleteUserWithOwnedData(userId: string): Promise<DeleteUserStatus> {
  const sql = getDb();

  return sql.begin(async (tx) => {
    const userRows = await tx<{ id: string; is_admin: boolean }[]>`
      SELECT id, is_admin
      FROM users
      WHERE id = ${userId}
      LIMIT 1
      FOR UPDATE
    `;
    const user = userRows[0];
    if (!user) {
      return 'not_found' as const;
    }

    if (user.is_admin) {
      const adminRows = await tx<{ count: number }[]>`
        SELECT COUNT(*)::int AS count
        FROM users
        WHERE is_admin = TRUE AND id <> ${userId}
      `;
      if ((adminRows[0]?.count ?? 0) === 0) {
        return 'last_admin' as const;
      }
    }

    const ownedCalendars = await tx<{ calendar_id: string; personal_user_id: string | null; fallback_owner_id: string | null }[]>`
      SELECT
        c.id AS calendar_id,
        c.personal_user_id,
        (
          SELECT cm.user_id
          FROM calendar_members cm
          WHERE cm.calendar_id = c.id
            AND cm.role = 'owner'
            AND cm.accepted_at IS NOT NULL
            AND cm.user_id <> ${userId}
          ORDER BY cm.created_at ASC, cm.invited_at ASC, cm.user_id ASC
          LIMIT 1
        ) AS fallback_owner_id
      FROM calendars c
      WHERE (c.owner_id = ${userId} OR c.personal_user_id = ${userId}) AND c.deleted_at IS NULL
      ORDER BY c.created_at ASC
    `;

    for (const calendar of ownedCalendars) {
      if (calendar.fallback_owner_id && calendar.personal_user_id !== userId) {
        await tx`
          UPDATE calendars
          SET owner_id = ${calendar.fallback_owner_id}, updated_at = now()
          WHERE id = ${calendar.calendar_id}
        `;

        await tx`
          UPDATE events
          SET created_by = ${calendar.fallback_owner_id}, updated_at = now()
          WHERE calendar_id = ${calendar.calendar_id} AND created_by = ${userId}
        `;
      } else {
        await tx`
          UPDATE tasks
          SET linked_event_id = NULL, updated_at = now()
          WHERE linked_event_id IN (
            SELECT id FROM events WHERE calendar_id = ${calendar.calendar_id}
          )
        `;

        await tx`
          DELETE FROM event_attendees
          WHERE event_id IN (SELECT id FROM events WHERE calendar_id = ${calendar.calendar_id})
        `;

        await tx`DELETE FROM tasks WHERE calendar_id = ${calendar.calendar_id}`;
        await tx`DELETE FROM memos WHERE calendar_id = ${calendar.calendar_id}`;
        await tx`DELETE FROM events WHERE calendar_id = ${calendar.calendar_id}`;
        await tx`DELETE FROM calendar_members WHERE calendar_id = ${calendar.calendar_id}`;
        await tx`DELETE FROM calendars WHERE id = ${calendar.calendar_id}`;
      }
    }

    const remainingCreatedEvents = await tx<{ id: string; fallback_owner_id: string | null }[]>`
      SELECT
        e.id,
        (
          SELECT cm.user_id
          FROM calendar_members cm
          WHERE cm.calendar_id = e.calendar_id
            AND cm.role = 'owner'
            AND cm.accepted_at IS NOT NULL
            AND cm.user_id <> ${userId}
          ORDER BY cm.created_at ASC, cm.invited_at ASC, cm.user_id ASC
          LIMIT 1
        ) AS fallback_owner_id
      FROM events e
      JOIN calendars c ON c.id = e.calendar_id
      WHERE e.created_by = ${userId}
        AND c.deleted_at IS NULL
    `;

    for (const event of remainingCreatedEvents) {
      if (event.fallback_owner_id) {
        await tx`
          UPDATE events
          SET created_by = ${event.fallback_owner_id}, updated_at = now()
          WHERE id = ${event.id}
        `;
      } else {
        await tx`
          UPDATE tasks
          SET linked_event_id = NULL, updated_at = now()
          WHERE linked_event_id = ${event.id}
        `;
        await tx`DELETE FROM event_attendees WHERE event_id = ${event.id}`;
        await tx`DELETE FROM events WHERE id = ${event.id}`;
      }
    }

    await tx`DELETE FROM tasks WHERE created_by = ${userId}`;
    await tx`UPDATE tasks SET assigned_to = NULL, updated_at = now() WHERE assigned_to = ${userId}`;
    await tx`DELETE FROM memos WHERE author_id = ${userId}`;
    await tx`DELETE FROM event_attachments WHERE uploaded_by = ${userId}`;
    await tx`DELETE FROM event_attendees WHERE user_id = ${userId}`;
    await tx`DELETE FROM notifications WHERE user_id = ${userId}`;
    await tx`DELETE FROM refresh_tokens WHERE user_id = ${userId}`;
    await tx`DELETE FROM calendar_members WHERE user_id = ${userId}`;
    await tx`UPDATE persons SET user_id = NULL, updated_at = now() WHERE user_id = ${userId}`;

    const deleted = await tx<{ id: string }[]>`
      DELETE FROM users
      WHERE id = ${userId}
      RETURNING id
    `;
    return deleted.length > 0 ? ('deleted' as const) : ('not_found' as const);
  });
}
