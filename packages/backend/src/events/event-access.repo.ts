import { getDb } from '../db/index.js';
import { resolveEventAccess, type Visibility } from './event-policy.js';
import type { DbEvent } from './events.repo.js';
import type postgres from 'postgres';

interface AccessRow {
  id: string;
  organizer: boolean;
  editor: boolean;
  profile_manager: boolean;
  participant: boolean;
  grants: Visibility[];
  ceiling: Visibility | null;
  private_note: string | null;
  response_status: string | null;
  reminder_offsets: number[];
  managed_participants: string[];
  revoked: boolean;
}

export async function eventAccess(userId: string, events: DbEvent[], includeManaged = true, sql: postgres.Sql | postgres.TransactionSql = getDb()) {
  if (events.length === 0) return new Map<string, ReturnType<typeof resolveEventAccess> & { private_note: string; response_status: string | null; reminder_offsets: number[]; canManagePermissions: boolean }>();
  const rows = await sql<AccessRow[]>`
    SELECT e.id, e.created_by = ${userId} AS organizer,
      EXISTS (SELECT 1 FROM calendar_access_revocations car WHERE car.calendar_id = e.calendar_id AND car.user_id = ${userId}) AS revoked,
      COALESCE(ep.can_edit, FALSE) AS editor,
      (c.owner_id = ${userId} OR EXISTS (
        SELECT 1 FROM person_managers pm WHERE pm.manager_id = ${userId}
          AND (pm.person_id = c.owner_id OR pm.person_id = e.created_by)
      )) IS TRUE AS profile_manager,
      ea.id IS NOT NULL AS participant, ea.response_status,
      ARRAY_REMOVE(ARRAY[
        CASE WHEN cm.id IS NOT NULL OR gm.id IS NOT NULL THEN c.default_visibility END
      ] || ARRAY(
        SELECT ps.visibility FROM person_shares ps WHERE ps.recipient_id = ${userId}
          AND (ps.person_id = c.owner_id OR EXISTS (
            SELECT 1 FROM event_attendees shared_attendee
            WHERE shared_attendee.event_id = COALESCE(e.parent_event_id, e.id)
              AND shared_attendee.user_id = ps.person_id AND shared_attendee.response_status <> 'declined'
          ))
      ), NULL) AS grants,
      ep.visibility AS ceiling, ep.private_note,
      ARRAY(SELECT er.offset_min FROM event_reminders er WHERE er.event_id = e.id AND er.user_id = ${userId} ORDER BY er.offset_min) AS reminder_offsets,
      ARRAY(SELECT managed.user_id FROM event_attendees managed JOIN person_managers pm ON pm.person_id = managed.user_id
        WHERE managed.event_id = COALESCE(e.parent_event_id, e.id) AND pm.manager_id = ${userId}) AS managed_participants
    FROM events e JOIN calendars c ON c.id = e.calendar_id AND c.deleted_at IS NULL
    LEFT JOIN calendar_members cm ON cm.calendar_id = c.id AND cm.user_id = ${userId} AND cm.accepted_at IS NOT NULL
    LEFT JOIN group_members gm ON gm.group_id = c.group_id AND gm.person_id = ${userId} AND gm.accepted_at IS NOT NULL
    LEFT JOIN event_permissions ep ON ep.event_id = COALESCE(e.parent_event_id, e.id) AND ep.person_id = ${userId}
    LEFT JOIN event_attendees ea ON ea.event_id = COALESCE(e.parent_event_id, e.id) AND ea.user_id = ${userId}
    WHERE e.id = ANY(${events.map((event) => event.id)}::uuid[])
  `;
  const managedAccess = new Map<string, Map<string, { visibility: Visibility; canEdit: boolean }>>();
  if (includeManaged) {
    const managedIds = new Set(rows.flatMap((row) => row.managed_participants));
    for (const personId of managedIds) managedAccess.set(personId, await eventAccess(personId, events, false, sql));
  }
  return new Map(rows.map((row) => {
    const access = resolveEventAccess({
      organizer: row.organizer, editor: row.editor, profileManager: row.profile_manager,
      participant: row.participant,
      grants: [...row.grants, ...row.managed_participants.map((personId) => managedAccess.get(personId)?.get(row.id)?.visibility ?? 'none')],
      ceiling: row.ceiling ?? undefined,
    });
    return [row.id, {
      ...access,
      ...(row.revoked ? { visibility: 'none' as const, canEdit: false } : {}),
      private_note: row.private_note ?? '', response_status: row.response_status, reminder_offsets: row.reminder_offsets,
      canManagePermissions: !row.revoked && (row.organizer || row.profile_manager),
    }];
  }));
}

export async function candidateEventsForPeople(userId: string, personIds: string[], start: Date, end: Date, match: 'any' | 'all'): Promise<DbEvent[]> {
  const sql = getDb();
  const required = match === 'all' ? new Set(personIds).size : 1;
  return sql<DbEvent[]>`
    SELECT e.* FROM events e JOIN calendars c ON c.id = e.calendar_id AND c.deleted_at IS NULL
    WHERE e.deleted_at IS NULL
      AND ((e.start_at < ${end} AND e.end_at > ${start})
        OR (e.recurrence_rule IS NOT NULL AND e.start_at < ${end} AND (e.recurrence_until IS NULL OR e.recurrence_until >= ${start})))
      AND (SELECT COUNT(DISTINCT ea.user_id) FROM event_attendees ea
        WHERE ea.event_id = COALESCE(e.parent_event_id, e.id)
          AND ea.user_id = ANY(${personIds}::uuid[]) AND ea.response_status <> 'declined'
          AND (
            ea.user_id = ${userId} OR e.created_by = ${userId} OR c.owner_id = ${userId}
            OR EXISTS (SELECT 1 FROM person_managers pm WHERE pm.manager_id = ${userId}
              AND pm.person_id IN (ea.user_id, e.created_by, c.owner_id))
            OR EXISTS (SELECT 1 FROM person_shares ps WHERE ps.person_id = ea.user_id AND ps.recipient_id = ${userId} AND ps.visibility <> 'none')
            OR EXISTS (SELECT 1 FROM event_permissions ep WHERE ep.event_id = COALESCE(e.parent_event_id, e.id) AND ep.person_id = ${userId} AND ep.can_edit)
            OR (e.participants_visible AND (
              EXISTS (SELECT 1 FROM event_permissions ep WHERE ep.event_id = COALESCE(e.parent_event_id, e.id) AND ep.person_id = ${userId} AND ep.visibility = 'full')
              OR (c.default_visibility = 'full' AND (
                EXISTS (SELECT 1 FROM calendar_members cm WHERE cm.calendar_id = c.id AND cm.user_id = ${userId} AND cm.accepted_at IS NOT NULL)
                OR EXISTS (SELECT 1 FROM group_members gm WHERE gm.group_id = c.group_id AND gm.person_id = ${userId} AND gm.accepted_at IS NOT NULL)
              ))
            ))
          )) >= ${required}
    ORDER BY e.start_at, e.id
  `;
}

export async function setPermission(eventId: string, personId: string, visibility: Visibility | null, canEdit: boolean) {
  const sql = getDb();
  const [row] = await sql`
    INSERT INTO event_permissions (event_id, person_id, visibility, can_edit)
    VALUES (${eventId}, ${personId}, ${visibility}, ${canEdit})
    ON CONFLICT (event_id, person_id) DO UPDATE SET visibility = EXCLUDED.visibility, can_edit = EXCLUDED.can_edit, updated_at = now()
    RETURNING person_id, visibility, can_edit
  `;
  await sql`UPDATE events SET updated_at = now() WHERE id = ${eventId} OR parent_event_id = ${eventId}`;
  return row;
}

export async function listPermissions(eventId: string) {
  const sql = getDb();
  return sql`SELECT person_id, visibility, can_edit FROM event_permissions WHERE event_id = ${eventId}`;
}

export async function setPrivateNote(eventId: string, personId: string, note: string) {
  const sql = getDb();
  await sql`INSERT INTO event_permissions (event_id, person_id, private_note) VALUES (${eventId}, ${personId}, ${note})
    ON CONFLICT (event_id, person_id) DO UPDATE SET private_note = EXCLUDED.private_note, updated_at = now()`;
  return { private_note: note };
}

export async function copyParticipation(sourceId: string, targetId: string) {
  const sql = getDb();
  await sql.begin(async (tx) => {
    await tx`INSERT INTO event_attendees (event_id, user_id, response_status)
      SELECT ${targetId}, user_id, response_status FROM event_attendees WHERE event_id = ${sourceId}
      ON CONFLICT DO NOTHING`;
    await tx`INSERT INTO event_permissions (event_id, person_id, visibility, can_edit)
      SELECT ${targetId}, person_id, visibility, can_edit FROM event_permissions WHERE event_id = ${sourceId}
      ON CONFLICT DO NOTHING`;
  });
}