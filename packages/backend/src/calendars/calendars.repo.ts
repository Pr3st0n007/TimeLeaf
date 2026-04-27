import { getDb } from '../db/index.js';

export interface DbCalendar {
  id: string;
  owner_id: string;
  name: string;
  color: string;
  description: string | null;
  is_default: boolean;
  timezone: string;
  default_event_duration_minutes: number;
  default_event_start_hour: number;
  created_at: Date;
  updated_at: Date;
  deleted_at: Date | null;
}

export interface DbCalendarMember {
  id: string;
  calendar_id: string;
  user_id: string;
  role: string;
  invited_at: Date;
  accepted_at: Date | null;
  created_at: Date;
  updated_at: Date;
}

export async function listCalendarsForUser(userId: string): Promise<DbCalendar[]> {
  const sql = getDb();
  return sql<DbCalendar[]>`
    SELECT c.* FROM calendars c
    JOIN calendar_members cm ON cm.calendar_id = c.id
    WHERE cm.user_id = ${userId} AND cm.accepted_at IS NOT NULL AND c.deleted_at IS NULL
    ORDER BY c.created_at ASC
  `;
}

export async function findCalendarById(id: string): Promise<DbCalendar | null> {
  const sql = getDb();
  const rows = await sql<DbCalendar[]>`SELECT * FROM calendars WHERE id = ${id} AND deleted_at IS NULL LIMIT 1`;
  return rows[0] ?? null;
}

export async function createCalendar(params: {
  owner_id: string;
  name: string;
  color: string;
  description?: string | null;
  is_default: boolean;
  timezone: string;
  default_event_duration_minutes: number;
  default_event_start_hour: number;
}): Promise<DbCalendar> {
  const sql = getDb();
  const rows = await sql<DbCalendar[]>`
    INSERT INTO calendars (
      owner_id, name, color, description, is_default,
      timezone, default_event_duration_minutes, default_event_start_hour
    )
    VALUES (
      ${params.owner_id}, ${params.name}, ${params.color}, ${params.description ?? null}, ${params.is_default},
      ${params.timezone}, ${params.default_event_duration_minutes}, ${params.default_event_start_hour}
    )
    RETURNING *
  `;
  return rows[0];
}

export async function addCalendarMember(params: {
  calendar_id: string;
  user_id: string;
  role: string;
  accepted_at?: Date | null;
}): Promise<DbCalendarMember> {
  const sql = getDb();
  const rows = await sql<DbCalendarMember[]>`
    INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at)
    VALUES (${params.calendar_id}, ${params.user_id}, ${params.role}, ${params.accepted_at ?? null})
    RETURNING *
  `;
  return rows[0];
}

export async function updateCalendar(id: string, params: {
  name?: string;
  color?: string;
  description?: string | null;
  timezone?: string;
  default_event_duration_minutes?: number;
  default_event_start_hour?: number;
}): Promise<DbCalendar | null> {
  const sql = getDb();
  const rows = await sql<DbCalendar[]>`
    UPDATE calendars SET
      name = COALESCE(${params.name ?? null}, name),
      color = COALESCE(${params.color ?? null}, color),
      description = CASE WHEN ${params.description !== undefined}::boolean THEN ${params.description ?? null} ELSE description END,
      timezone = COALESCE(${params.timezone ?? null}, timezone),
      default_event_duration_minutes = COALESCE(${params.default_event_duration_minutes ?? null}, default_event_duration_minutes),
      default_event_start_hour = COALESCE(${params.default_event_start_hour ?? null}, default_event_start_hour),
      updated_at = now()
    WHERE id = ${id} AND deleted_at IS NULL
    RETURNING *
  `;
  return rows[0] ?? null;
}

export async function softDeleteCalendar(id: string): Promise<void> {
  const sql = getDb();
  await sql`UPDATE calendars SET deleted_at = now(), updated_at = now() WHERE id = ${id}`;
}

export async function findMemberByCalendarAndUser(calendarId: string, userId: string): Promise<DbCalendarMember | null> {
  const sql = getDb();
  const rows = await sql<DbCalendarMember[]>`
    SELECT * FROM calendar_members WHERE calendar_id = ${calendarId} AND user_id = ${userId} LIMIT 1
  `;
  return rows[0] ?? null;
}

export async function updateMemberAcceptedAt(memberId: string, accepted: boolean): Promise<DbCalendarMember | null> {
  const sql = getDb();
  const rows = await sql<DbCalendarMember[]>`
    UPDATE calendar_members
    SET accepted_at = ${accepted ? sql`now()` : null}, updated_at = now()
    WHERE id = ${memberId}
    RETURNING *
  `;
  return rows[0] ?? null;
}

export interface DbCalendarMemberWithUser extends DbCalendarMember {
  display_name: string;
  email: string;
  avatar_url: string | null;
}

export async function listCalendarMembers(calendarId: string): Promise<DbCalendarMemberWithUser[]> {
  const sql = getDb();
  return sql<DbCalendarMemberWithUser[]>`
    SELECT cm.*, u.display_name, u.email, u.avatar_url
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

export async function updateMemberRole(memberId: string, role: string): Promise<DbCalendarMember | null> {
  const sql = getDb();
  const rows = await sql<DbCalendarMember[]>`
    UPDATE calendar_members SET role = ${role}, updated_at = now()
    WHERE id = ${memberId}
    RETURNING *
  `;
  return rows[0] ?? null;
}

export async function removeMember(memberId: string): Promise<void> {
  const sql = getDb();
  await sql`DELETE FROM calendar_members WHERE id = ${memberId}`;
}

export async function listPendingInvitesForUser(userId: string): Promise<(DbCalendarMemberWithUser & { calendar_name: string; calendar_color: string })[]> {
  const sql = getDb();
  return sql<(DbCalendarMemberWithUser & { calendar_name: string; calendar_color: string })[]>`
    SELECT cm.*, u.display_name, u.email, u.avatar_url,
           c.name AS calendar_name, c.color AS calendar_color
    FROM calendar_members cm
    JOIN users u ON u.id = cm.user_id
    JOIN calendars c ON c.id = cm.calendar_id
    WHERE cm.user_id = ${userId} AND cm.accepted_at IS NULL AND c.deleted_at IS NULL
    ORDER BY cm.invited_at DESC
  `;
}
