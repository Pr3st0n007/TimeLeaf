import { getDb } from '../db/index.js';

export interface DbCalendar {
  id: string;
  owner_id: string;
  name: string;
  color: string;
  description: string | null;
  is_default: boolean;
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
}): Promise<DbCalendar> {
  const sql = getDb();
  const rows = await sql<DbCalendar[]>`
    INSERT INTO calendars (owner_id, name, color, description, is_default)
    VALUES (${params.owner_id}, ${params.name}, ${params.color}, ${params.description ?? null}, ${params.is_default})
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
}): Promise<DbCalendar | null> {
  const sql = getDb();
  const rows = await sql<DbCalendar[]>`
    UPDATE calendars SET
      name = COALESCE(${params.name ?? null}, name),
      color = COALESCE(${params.color ?? null}, color),
      description = CASE WHEN ${params.description !== undefined ? 'true' : 'false'}::boolean THEN ${params.description ?? null} ELSE description END,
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
