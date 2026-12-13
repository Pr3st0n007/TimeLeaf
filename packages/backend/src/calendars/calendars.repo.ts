import { getDb } from '../db/index.js';
import type postgres from 'postgres';
import { eventAccess } from '../events/event-access.repo.js';
import type { DbEvent } from '../events/events.repo.js';

export interface DbCalendar {
  id: string;
  owner_id: string | null;
  personal_user_id: string | null;
  group_id: string | null;
  default_visibility: 'none' | 'busy' | 'title' | 'full';
  role?: 'owner' | 'member' | 'reader';
  name: string;
  color: string;
  description: string | null;
  is_default: boolean;
  timezone: string;
  default_event_duration_minutes: number;
  default_event_start_hour: number;
  default_event_assignment: 'creator' | 'all' | 'none';
  default_task_assignment: 'creator' | 'all' | 'none';
  created_at: Date;
  updated_at: Date;
  deleted_at: Date | null;
}

export interface DbCalendarMember {
  id: string;
  calendar_id: string;
  user_id: string;
  role: string;
  calendar_role?: 'editor' | 'reader';
  invited_at: Date;
  accepted_at: Date | null;
  created_at: Date;
  updated_at: Date;
}

export async function listCalendarsForUser(userId: string, sql: postgres.Sql | postgres.TransactionSql = getDb()): Promise<DbCalendar[]> {
  return sql<DbCalendar[]>`
    SELECT c.*, CASE
      WHEN cm.role = 'owner' OR c.owner_id = ${userId} OR pm.manager_id IS NOT NULL OR gm.role = 'admin' THEN 'owner'
      WHEN cm.role = 'reader' OR gm.calendar_role = 'reader' THEN 'reader'
      ELSE 'member'
    END AS role
    FROM calendars c
    LEFT JOIN calendar_members cm ON cm.calendar_id = c.id AND cm.user_id = ${userId} AND cm.accepted_at IS NOT NULL
    LEFT JOIN person_managers pm ON pm.person_id = c.owner_id AND pm.manager_id = ${userId}
    LEFT JOIN group_members gm ON gm.group_id = c.group_id AND gm.person_id = ${userId} AND gm.accepted_at IS NOT NULL
    WHERE c.deleted_at IS NULL
      AND NOT EXISTS (SELECT 1 FROM calendar_access_revocations car WHERE car.calendar_id = c.id AND car.user_id = ${userId})
      AND (cm.id IS NOT NULL OR c.owner_id = ${userId} OR pm.manager_id IS NOT NULL OR gm.id IS NOT NULL)
    ORDER BY c.created_at ASC
  `;
}

export async function findCalendarById(id: string): Promise<DbCalendar | null> {
  const sql = getDb();
  const rows = await sql<DbCalendar[]>`SELECT * FROM calendars WHERE id = ${id} AND deleted_at IS NULL LIMIT 1`;
  return rows[0] ?? null;
}

/**
 * Inserts a calendar. With a client_request_id, a replay by the same user returns
 * the originally created calendar (created = false) instead of a duplicate.
 */
export async function createCalendar(params: {
  created_by: string;
  client_request_id?: string;
  owner_id: string | null;
  group_id?: string;
  default_visibility?: string;
  name: string;
  color: string;
  description?: string | null;
  is_default: boolean;
  default_event_duration_minutes: number;
  default_event_start_hour: number;
  default_event_assignment: 'creator' | 'all' | 'none';
  default_task_assignment: 'creator' | 'all' | 'none';
}): Promise<{ calendar: DbCalendar; created: boolean }> {
  const sql = getDb();
  const rows = await sql<DbCalendar[]>`
    INSERT INTO calendars (
      owner_id, group_id, default_visibility, name, color, description, is_default,
      default_event_duration_minutes, default_event_start_hour,
      default_event_assignment, default_task_assignment, created_by, client_request_id
    )
    VALUES (
      ${params.owner_id}, ${params.group_id ?? null}, ${params.default_visibility ?? 'full'}, ${params.name}, ${params.color}, ${params.description ?? null}, ${params.is_default},
      ${params.default_event_duration_minutes}, ${params.default_event_start_hour},
      ${params.default_event_assignment}, ${params.default_task_assignment},
      ${params.created_by}, ${params.client_request_id ?? null}
    )
    ON CONFLICT (created_by, client_request_id) WHERE client_request_id IS NOT NULL DO NOTHING
    RETURNING *
  `;
  if (rows[0]) return { calendar: rows[0], created: true };
  if (!params.client_request_id) throw new Error('Calendar insert returned no row');

  const [calendar] = await sql<DbCalendar[]>`
    SELECT * FROM calendars
    WHERE created_by = ${params.created_by} AND client_request_id = ${params.client_request_id}
  `;
  if (!calendar) throw new Error('Idempotent calendar insert could not find the existing calendar');
  return { calendar, created: false };
}

export async function addCalendarMember(params: {
  calendar_id: string;
  user_id: string;
  role: string;
  accepted_at?: Date | null;
}): Promise<DbCalendarMember> {
  const sql = getDb();
  return sql.begin(async (tx) => {
    const rows = await tx<DbCalendarMember[]>`
      INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at)
      VALUES (${params.calendar_id}, ${params.user_id}, ${params.role}, ${params.accepted_at ?? null})
      RETURNING *
    `;
    if (rows[0] && !params.accepted_at) {
      await tx`
        INSERT INTO calendar_invitation_outcomes (invitation_id, calendar_id, user_id, outcome)
        VALUES (${rows[0].id}, ${rows[0].calendar_id}, ${rows[0].user_id}, 'pending')
      `;
    }
    if (params.accepted_at) {
      await tx`DELETE FROM calendar_access_revocations
        WHERE calendar_id = ${params.calendar_id} AND user_id = ${params.user_id}`;
    }
    return rows[0];
  });
}

export async function updateCalendar(id: string, params: {
  default_visibility?: string;
  name?: string;
  color?: string;
  description?: string | null;
  default_event_duration_minutes?: number;
  default_event_start_hour?: number;
  default_event_assignment?: 'creator' | 'all' | 'none';
  default_task_assignment?: 'creator' | 'all' | 'none';
}): Promise<DbCalendar | null> {
  const sql = getDb();
  const rows = await sql<DbCalendar[]>`
    UPDATE calendars SET
      default_visibility = COALESCE(${params.default_visibility ?? null}, default_visibility),
      name = COALESCE(${params.name ?? null}, name),
      color = COALESCE(${params.color ?? null}, color),
      description = CASE WHEN ${params.description !== undefined}::boolean THEN ${params.description ?? null} ELSE description END,
      default_event_duration_minutes = COALESCE(${params.default_event_duration_minutes ?? null}, default_event_duration_minutes),
      default_event_start_hour = COALESCE(${params.default_event_start_hour ?? null}, default_event_start_hour),
      default_event_assignment = COALESCE(${params.default_event_assignment ?? null}, default_event_assignment),
      default_task_assignment = COALESCE(${params.default_task_assignment ?? null}, default_task_assignment),
      updated_at = now()
    WHERE id = ${id} AND deleted_at IS NULL
    RETURNING *
  `;
  return rows[0] ?? null;
}

export async function softDeleteCalendar(id: string): Promise<void> {
  const sql = getDb();
  await sql.begin(async (tx) => {
    await tx`
      UPDATE users u SET
        default_event_calendar_id = CASE WHEN u.default_event_calendar_id = ${id} THEN p.id ELSE u.default_event_calendar_id END,
        default_task_calendar_id = CASE WHEN u.default_task_calendar_id = ${id} THEN p.id ELSE u.default_task_calendar_id END,
        default_memo_calendar_id = CASE WHEN u.default_memo_calendar_id = ${id} THEN p.id ELSE u.default_memo_calendar_id END,
        updated_at = now()
      FROM calendars p
      WHERE p.personal_user_id = u.id
        AND (u.default_event_calendar_id = ${id} OR u.default_task_calendar_id = ${id} OR u.default_memo_calendar_id = ${id})
    `;
    await tx`UPDATE calendars SET deleted_at = now(), updated_at = now() WHERE id = ${id}`;
    await tx`
      UPDATE calendar_invitation_outcomes
      SET outcome = 'deleted_calendar', updated_at = now()
      WHERE calendar_id = ${id} AND outcome = 'pending'
    `;
    await tx`
      UPDATE notifications
      SET updated_at = now()
      WHERE reference_type = 'calendar'
        AND reference_id = ${id}
        AND type IN ('invite', 'calendar_invite')
    `;
  });
}

export async function findMemberByCalendarAndUser(calendarId: string, userId: string): Promise<DbCalendarMember | null> {
  const sql = getDb();
  const rows = await sql<DbCalendarMember[]>`
    SELECT * FROM calendar_members WHERE calendar_id = ${calendarId} AND user_id = ${userId} LIMIT 1
  `;
  if (rows[0]) return rows[0];
  const revoked = await sql<{ exists: boolean }[]>`
    SELECT EXISTS (
      SELECT 1 FROM calendar_access_revocations WHERE calendar_id = ${calendarId} AND user_id = ${userId}
    ) AS exists
  `;
  if (revoked[0]?.exists) return null;
  const calendar = (await listCalendarsForUser(userId)).find((item) => item.id === calendarId);
  if (calendar) return {
    id: calendarId, calendar_id: calendarId, user_id: userId,
    role: calendar.role ?? 'member', accepted_at: new Date(), invited_at: calendar.created_at,
    created_at: calendar.created_at, updated_at: calendar.updated_at,
  };
  return rows[0] ?? null;
}

export async function updateMemberAcceptedAt(memberId: string, accepted: boolean): Promise<DbCalendarMember | null> {
  const sql = getDb();
  return sql.begin(async (tx) => {
    const rows = await tx<DbCalendarMember[]>`
      UPDATE calendar_members
      SET accepted_at = ${accepted ? tx`now()` : null}, updated_at = now()
      WHERE id = ${memberId}
      RETURNING *
    `;
    if (rows[0]) {
      await tx`
        INSERT INTO calendar_invitation_outcomes (
          invitation_id, calendar_id, user_id, outcome
        )
        VALUES (
          ${rows[0].id}, ${rows[0].calendar_id}, ${rows[0].user_id},
          ${accepted ? 'accepted' : 'declined'}
        )
        ON CONFLICT (invitation_id) DO UPDATE SET
          outcome = EXCLUDED.outcome,
          updated_at = now()
      `;
      await tx`
        UPDATE notifications
        SET updated_at = now()
        WHERE reference_type = 'calendar'
          AND type IN ('invite', 'calendar_invite')
          AND payload ->> 'member_id' = ${memberId}
      `;
    }
    if (accepted && rows[0]) {
      await tx`DELETE FROM calendar_access_revocations
        WHERE calendar_id = ${rows[0].calendar_id} AND user_id = ${rows[0].user_id}`;
    }
    return rows[0] ?? null;
  });
}

export interface DbCalendarMemberWithUser extends DbCalendarMember {
  group_role?: 'admin' | 'member';
  display_name: string;
  username: string;
  email: string | null;
  avatar_url: string | null;
}

export async function listCalendarMembers(calendarId: string): Promise<DbCalendarMemberWithUser[]> {
  const sql = getDb();
  const calendar = await findCalendarById(calendarId);
  if (calendar?.group_id) return sql<DbCalendarMemberWithUser[]>`
    SELECT gm.id, ${calendarId}::uuid AS calendar_id, gm.person_id AS user_id,
      CASE WHEN gm.role = 'admin' THEN 'owner' WHEN gm.calendar_role = 'reader' THEN 'reader' ELSE 'member' END AS role,
      gm.role AS group_role, gm.calendar_role,
      gm.created_at AS invited_at, gm.accepted_at, gm.created_at, gm.updated_at,
      p.display_name, COALESCE(u.username, '') AS username, NULL::text AS email, u.avatar_url
    FROM group_members gm JOIN persons p ON p.id = gm.person_id AND p.deleted_at IS NULL
    LEFT JOIN users u ON u.id = p.user_id
    WHERE gm.group_id = ${calendar.group_id} ORDER BY gm.created_at
  `;
  return sql<DbCalendarMemberWithUser[]>`
    SELECT cm.*, u.display_name, u.username, u.email, u.avatar_url
    FROM calendar_members cm
    JOIN users u ON u.id = cm.user_id
    WHERE cm.calendar_id = ${calendarId}
    ORDER BY cm.created_at ASC
  `;
}

export async function findMemberById(memberId: string): Promise<DbCalendarMember | null> {
  const sql = getDb();
  const rows = await sql<DbCalendarMember[]>`
    SELECT * FROM calendar_members WHERE id = ${memberId} LIMIT 1
  `;
  return rows[0] ?? null;
}

export async function updateMemberRole(memberId: string, role: 'owner' | 'member' | 'reader'): Promise<DbCalendarMember | null> {
  const sql = getDb();
  return sql.begin(async (tx) => {
    const [member] = await tx<DbCalendarMember[]>`
      SELECT * FROM calendar_members WHERE id = ${memberId} FOR UPDATE
    `;
    if (!member) return null;
    if (role === 'owner') {
      await tx`UPDATE calendar_members SET role = 'member', updated_at = now()
        WHERE calendar_id = ${member.calendar_id} AND role = 'owner' AND user_id <> ${member.user_id}`;
      await tx`UPDATE calendars SET owner_id = ${member.user_id}, updated_at = now()
        WHERE id = ${member.calendar_id} AND personal_user_id IS NULL AND group_id IS NULL`;
    }
    const rows = await tx<DbCalendarMember[]>`
      UPDATE calendar_members SET role = ${role}, updated_at = now()
      WHERE id = ${memberId}
      RETURNING *
    `;
    return rows[0] ?? null;
  });
}

export async function removeMember(memberId: string): Promise<void> {
  const sql = getDb();
  await sql.begin(async (tx) => {
    const [member] = await tx<{ id: string; calendar_id: string; user_id: string; accepted_at: Date | null; personal_calendar_id: string | null }[]>`
      SELECT cm.id, cm.calendar_id, cm.user_id, cm.accepted_at, personal.id AS personal_calendar_id
      FROM calendar_members cm
      LEFT JOIN calendars personal ON personal.personal_user_id = cm.user_id AND personal.deleted_at IS NULL
      WHERE cm.id = ${memberId}
      FOR UPDATE OF cm
    `;
    if (!member) return;
    const events = member.accepted_at
      ? await tx<DbEvent[]>`
          SELECT * FROM events
          WHERE calendar_id = ${member.calendar_id} AND deleted_at IS NULL
        `
      : [];
    const before = await eventAccess(member.user_id, events, true, tx);
    await tx`
      INSERT INTO calendar_access_revocations (calendar_id, user_id, revoked_at)
      VALUES (${member.calendar_id}, ${member.user_id}, now())
      ON CONFLICT (calendar_id, user_id) DO UPDATE SET revoked_at = now()
    `;
    await tx`
      INSERT INTO calendar_invitation_outcomes (
        invitation_id, calendar_id, user_id, outcome
      )
      VALUES (
        ${member.id}, ${member.calendar_id}, ${member.user_id},
        ${member.accepted_at ? 'accepted' : 'withdrawn'}
      )
      ON CONFLICT (invitation_id) DO UPDATE SET
        outcome = CASE
          WHEN calendar_invitation_outcomes.outcome = 'pending' THEN 'withdrawn'
          ELSE calendar_invitation_outcomes.outcome
        END,
        updated_at = now()
    `;
    await tx`
      UPDATE notifications
      SET updated_at = now()
      WHERE reference_type = 'calendar'
        AND type IN ('invite', 'calendar_invite')
        AND payload ->> 'member_id' = ${memberId}
    `;
    await tx`DELETE FROM calendar_members WHERE id = ${memberId}`;
    const after = await eventAccess(member.user_id, events, true, tx);
    const lostEvents = events.filter((event) =>
      before.get(event.id)?.visibility !== 'none' && after.get(event.id)?.visibility === 'none');
    const lostDetails = events.filter((event) =>
      before.get(event.id)?.visibility === 'full' && after.get(event.id)?.visibility !== 'full');
    const staleIds = [...new Set([...lostEvents, ...lostDetails].map((event) => event.id))];
    if (staleIds.length > 0) {
      await tx`
        DELETE FROM notifications
        WHERE user_id = ${member.user_id}
          AND reference_type = 'event'
          AND reference_id = ANY(${staleIds}::uuid[])
      `;
    }
    for (const event of lostEvents) {
      await tx`
        INSERT INTO notifications (user_id, reference_type, reference_id, type, channel, payload, trigger_at)
        VALUES (${member.user_id}, 'event', ${event.id}, 'event_unavailable', 'browser', ${tx.json({})}, now())
        ON CONFLICT (user_id, reference_id)
          WHERE reference_type = 'event' AND type = 'event_unavailable'
          DO NOTHING
      `;
    }
    if (member.personal_calendar_id) {
      await tx`
        UPDATE users SET
          default_event_calendar_id = CASE WHEN default_event_calendar_id = ${member.calendar_id} THEN ${member.personal_calendar_id} ELSE default_event_calendar_id END,
          default_task_calendar_id = CASE WHEN default_task_calendar_id = ${member.calendar_id} THEN ${member.personal_calendar_id} ELSE default_task_calendar_id END,
          default_memo_calendar_id = CASE WHEN default_memo_calendar_id = ${member.calendar_id} THEN ${member.personal_calendar_id} ELSE default_memo_calendar_id END,
          updated_at = now()
        WHERE id = ${member.user_id}
      `;
    }
    await tx`
      DELETE FROM event_reminders
      WHERE user_id = ${member.user_id}
        AND event_id IN (SELECT id FROM events WHERE calendar_id = ${member.calendar_id})
    `;
  });
}

export async function listPendingInvitesForUser(userId: string): Promise<(DbCalendarMemberWithUser & { calendar_name: string; calendar_color: string })[]> {
  const sql = getDb();
  return sql<(DbCalendarMemberWithUser & { calendar_name: string; calendar_color: string })[]>`
    SELECT cm.*, u.display_name, u.username, u.email, u.avatar_url,
           c.name AS calendar_name, c.color AS calendar_color
    FROM calendar_members cm
    JOIN users u ON u.id = cm.user_id
    JOIN calendars c ON c.id = cm.calendar_id
    LEFT JOIN calendar_invitation_outcomes cio ON cio.invitation_id = cm.id
    WHERE cm.user_id = ${userId} AND cm.accepted_at IS NULL AND c.deleted_at IS NULL
      AND COALESCE(cio.outcome, 'pending') = 'pending'
    ORDER BY cm.invited_at DESC
  `;
}

export async function isPendingInvitation(invitationId: string, calendarId: string, userId: string): Promise<boolean> {
  const sql = getDb();
  const [row] = await sql<{ pending: boolean }[]>`
    SELECT TRUE AS pending
    FROM calendar_members cm
    JOIN calendars c ON c.id = cm.calendar_id AND c.deleted_at IS NULL
    LEFT JOIN calendar_invitation_outcomes cio ON cio.invitation_id = cm.id
    WHERE cm.id = ${invitationId}
      AND cm.calendar_id = ${calendarId}
      AND cm.user_id = ${userId}
      AND cm.accepted_at IS NULL
      AND COALESCE(cio.outcome, 'pending') = 'pending'
  `;
  return row?.pending ?? false;
}
