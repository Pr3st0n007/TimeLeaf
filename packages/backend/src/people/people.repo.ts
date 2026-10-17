import { getDb } from '../db/index.js';
import { personalCalendarName } from '../calendars/personal-calendar.js';
import type postgres from 'postgres';
import type { Person, Group, GroupMember, Visibility } from '@timeleaf/shared';

async function updateGroupCalendarAccess(tx: postgres.TransactionSql, groupId: string, personId: string, restore: boolean) {
  const [person] = await tx<{ user_id: string | null }[]>`SELECT user_id FROM persons WHERE id = ${personId}`;
  if (!person?.user_id) return;
  const userId = person.user_id;
  const calendars = await tx<{ id: string }[]>`
    SELECT id FROM calendars WHERE group_id = ${groupId} AND deleted_at IS NULL
  `;
  if (restore) {
    await tx`DELETE FROM calendar_access_revocations
      WHERE user_id = ${userId} AND calendar_id = ANY(${calendars.map((calendar) => calendar.id)}::uuid[])`;
    return;
  }

  const [personal] = await tx<{ id: string }[]>`
    SELECT id FROM calendars WHERE personal_user_id = ${userId} AND deleted_at IS NULL
  `;
  for (const calendar of calendars) {
    await tx`
      INSERT INTO calendar_access_revocations (calendar_id, user_id, revoked_at)
      VALUES (${calendar.id}, ${userId}, now())
      ON CONFLICT (calendar_id, user_id) DO UPDATE SET revoked_at = now()
    `;
    if (personal) {
      await tx`
        UPDATE users SET
          default_event_calendar_id = CASE WHEN default_event_calendar_id = ${calendar.id} THEN ${personal.id} ELSE default_event_calendar_id END,
          default_task_calendar_id = CASE WHEN default_task_calendar_id = ${calendar.id} THEN ${personal.id} ELSE default_task_calendar_id END,
          default_memo_calendar_id = CASE WHEN default_memo_calendar_id = ${calendar.id} THEN ${personal.id} ELSE default_memo_calendar_id END,
          updated_at = now()
        WHERE id = ${userId}
      `;
    }
    await tx`DELETE FROM event_reminders
      WHERE user_id = ${userId} AND event_id IN (SELECT id FROM events WHERE calendar_id = ${calendar.id})`;
    await tx`
      DELETE FROM notifications n
      WHERE n.user_id = ${userId}
        AND (
          (n.reference_type = 'calendar' AND n.reference_id = ${calendar.id})
          OR (n.reference_type = 'event' AND n.reference_id IN (SELECT id FROM events WHERE calendar_id = ${calendar.id}))
          OR (n.reference_type = 'task' AND n.reference_id IN (SELECT id FROM tasks WHERE calendar_id = ${calendar.id}))
        )
    `;
  }
}

export async function canManage(actorId: string, personId: string): Promise<boolean> {
  const sql = getDb();
  const rows = await sql`
    SELECT id FROM persons WHERE id = ${personId} AND deleted_at IS NULL
      AND (id = ${actorId} OR EXISTS (
        SELECT 1 FROM person_managers WHERE person_id = ${personId} AND manager_id = ${actorId}
      ))
  `;
  return rows.length > 0;
}

export async function listPeople(actorId: string): Promise<Person[]> {
  const sql = getDb();
  return sql<Person[]>`
    SELECT p.id, p.user_id, p.display_name,
      (p.id = ${actorId} OR EXISTS (
        SELECT 1 FROM person_managers pm WHERE pm.person_id = p.id AND pm.manager_id = ${actorId}
      )) AS can_manage,
      (p.created_by = ${actorId} AND p.creator_released_at IS NULL AND p.user_id IS NOT NULL AND EXISTS (
        SELECT 1 FROM person_managers pm WHERE pm.person_id = p.id AND pm.manager_id = ${actorId}
      )) AS can_release
    FROM persons p
    WHERE p.deleted_at IS NULL AND (
      p.id = ${actorId}
      OR EXISTS (SELECT 1 FROM person_managers pm WHERE pm.person_id = p.id AND pm.manager_id = ${actorId})
      OR EXISTS (SELECT 1 FROM person_shares ps WHERE ps.person_id = p.id AND ps.recipient_id = ${actorId} AND ps.visibility <> 'none')
      OR EXISTS (
        SELECT 1 FROM calendar_members mine JOIN calendar_members theirs ON theirs.calendar_id = mine.calendar_id
        JOIN calendars c ON c.id = mine.calendar_id AND c.deleted_at IS NULL
        WHERE mine.user_id = ${actorId} AND theirs.user_id = p.id
          AND mine.accepted_at IS NOT NULL AND theirs.accepted_at IS NOT NULL
      )
      OR EXISTS (
        SELECT 1 FROM group_members mine
        JOIN group_members theirs ON theirs.group_id = mine.group_id
        JOIN groups g ON g.id = mine.group_id AND g.deleted_at IS NULL
        WHERE mine.person_id = ${actorId} AND theirs.person_id = p.id
          AND mine.accepted_at IS NOT NULL AND theirs.accepted_at IS NOT NULL
      )
    ) ORDER BY p.display_name, p.id
  `;
}

export async function createPerson(actorId: string, displayName: string) {
  const sql = getDb();
  return sql.begin(async (tx) => {
    const [person] = await tx`INSERT INTO persons (display_name, created_by) VALUES (${displayName}, ${actorId}) RETURNING id, user_id, display_name`;
    await tx`INSERT INTO person_managers (person_id, manager_id) VALUES (${person.id}, ${actorId})`;
    return { ...person, can_manage: true, can_release: false };
  });
}

export async function releasePerson(actorId: string, personId: string) {
  const sql = getDb();
  return sql.begin(async (tx) => {
    const [person] = await tx<{ user_id: string | null; created_by: string | null; creator_released_at: Date | null }[]>`
      SELECT user_id, created_by, creator_released_at FROM persons WHERE id = ${personId} AND deleted_at IS NULL FOR UPDATE
    `;
    if (!person) return 'not_found' as const;
    if (person.created_by !== actorId) return 'forbidden' as const;
    if (person.creator_released_at) return 'already_released' as const;
    if (!person.user_id) return 'no_login' as const;

    await tx`UPDATE persons SET creator_released_at = now(), updated_at = now() WHERE id = ${personId}`;
    const released = await tx`
      DELETE FROM person_managers WHERE person_id = ${personId} AND manager_id = ${actorId} RETURNING person_id
    `;
    if (released.length === 0) return 'already_released' as const;

    const calendars = await tx<{ id: string }[]>`
      SELECT id FROM calendars WHERE personal_user_id = ${person.user_id} AND deleted_at IS NULL
    `;
    const [actorCalendar] = await tx<{ id: string }[]>`
      SELECT id FROM calendars WHERE personal_user_id = ${actorId} AND deleted_at IS NULL
    `;
    for (const calendar of calendars) {
      await tx`DELETE FROM calendar_members WHERE calendar_id = ${calendar.id} AND user_id = ${actorId}`;
      await tx`
        INSERT INTO calendar_access_revocations (calendar_id, user_id, revoked_at)
        VALUES (${calendar.id}, ${actorId}, now())
        ON CONFLICT (calendar_id, user_id) DO UPDATE SET revoked_at = now()
      `;
      if (actorCalendar) {
        await tx`UPDATE users SET
          default_event_calendar_id = CASE WHEN default_event_calendar_id = ${calendar.id} THEN ${actorCalendar.id} ELSE default_event_calendar_id END,
          default_task_calendar_id = CASE WHEN default_task_calendar_id = ${calendar.id} THEN ${actorCalendar.id} ELSE default_task_calendar_id END,
          default_memo_calendar_id = CASE WHEN default_memo_calendar_id = ${calendar.id} THEN ${actorCalendar.id} ELSE default_memo_calendar_id END,
          updated_at = now()
          WHERE id = ${actorId}
        `;
      }
      await tx`DELETE FROM event_reminders
        WHERE user_id = ${actorId} AND event_id IN (SELECT id FROM events WHERE calendar_id = ${calendar.id})`;
      await tx`DELETE FROM notifications n
        WHERE n.user_id = ${actorId} AND (
          (n.reference_type = 'calendar' AND n.reference_id = ${calendar.id})
          OR (n.reference_type = 'event' AND n.reference_id IN (SELECT id FROM events WHERE calendar_id = ${calendar.id}))
          OR (n.reference_type = 'task' AND n.reference_id IN (SELECT id FROM tasks WHERE calendar_id = ${calendar.id}))
        )`;
    }
    return 'released' as const;
  });
}

export async function listGroups(actorId: string): Promise<Group[]> {
  const sql = getDb();
  return sql<Group[]>`
    SELECT g.id, g.name, gm.role, gm.accepted_at FROM groups g
    JOIN group_members gm ON gm.group_id = g.id
    WHERE gm.person_id = ${actorId} AND g.deleted_at IS NULL ORDER BY g.name
  `;
}

export async function createGroup(actorId: string, name: string) {
  const sql = getDb();
  return sql.begin(async (tx) => {
    const [group] = await tx`INSERT INTO groups (name, created_by) VALUES (${name}, ${actorId}) RETURNING id, name`;
    const [member] = await tx`INSERT INTO group_members (group_id, person_id, role, accepted_at)
      VALUES (${group.id}, ${actorId}, 'admin', now()) RETURNING role, accepted_at`;
    return { ...group, ...member };
  });
}

export async function groupMembership(actorId: string, groupId: string) {
  const sql = getDb();
  const rows = await sql`
    SELECT gm.id, gm.role, gm.accepted_at FROM group_members gm
    JOIN groups g ON g.id = gm.group_id AND g.deleted_at IS NULL
    WHERE gm.group_id = ${groupId} AND gm.person_id = ${actorId}
  `;
  return rows[0] ?? null;
}

export async function groupMembers(groupId: string): Promise<GroupMember[]> {
  const sql = getDb();
  return sql<GroupMember[]>`
    SELECT gm.id, gm.person_id, p.display_name, gm.role, gm.accepted_at
    FROM group_members gm JOIN persons p ON p.id = gm.person_id AND p.deleted_at IS NULL
    WHERE gm.group_id = ${groupId} ORDER BY p.display_name
  `;
}

export async function addGroupMember(groupId: string, personId: string, role: string, accepted: boolean) {
  const sql = getDb();
  return sql.begin(async (tx) => {
    const rows = await tx`
      INSERT INTO group_members (group_id, person_id, role, accepted_at)
      VALUES (${groupId}, ${personId}, ${role}, ${accepted ? new Date() : null})
      ON CONFLICT (group_id, person_id) DO NOTHING RETURNING id, person_id, role, accepted_at
    `;
    if (accepted && rows[0]) await updateGroupCalendarAccess(tx, groupId, personId, true);
    return rows[0] ?? null;
  });
}

export async function respondGroup(actorId: string, groupId: string, accept: boolean) {
  const sql = getDb();
  if (accept) {
    return sql.begin(async (tx) => {
      const rows = await tx`UPDATE group_members SET accepted_at = now(), updated_at = now()
        WHERE group_id = ${groupId} AND person_id = ${actorId} AND accepted_at IS NULL RETURNING id`;
      if (rows[0]) await updateGroupCalendarAccess(tx, groupId, actorId, true);
      return rows[0] ?? null;
    });
  }
  const rows = await sql`DELETE FROM group_members WHERE group_id = ${groupId}
    AND person_id = ${actorId} AND accepted_at IS NULL RETURNING id`;
  return rows[0] ?? null;
}

export async function listShares(personId: string) {
  const sql = getDb();
  return sql`SELECT recipient_id, visibility FROM person_shares WHERE person_id = ${personId}`;
}

export async function setShare(personId: string, recipientId: string, visibility: Visibility) {
  const sql = getDb();
  const [row] = await sql`INSERT INTO person_shares (person_id, recipient_id, visibility)
    VALUES (${personId}, ${recipientId}, ${visibility}) ON CONFLICT (person_id, recipient_id)
    DO UPDATE SET visibility = EXCLUDED.visibility, updated_at = now() RETURNING recipient_id, visibility`;
  return row;
}

export async function setManager(personId: string, managerId: string) {
  const sql = getDb();
  return sql.begin(async (tx) => {
    const [person] = await tx<{ created_by: string | null; creator_released_at: Date | null }[]>`
      SELECT created_by, creator_released_at FROM persons WHERE id = ${personId} AND deleted_at IS NULL FOR UPDATE
    `;
    if (person?.creator_released_at && person.created_by === managerId) return false;
    await tx`INSERT INTO person_managers (person_id, manager_id) VALUES (${personId}, ${managerId}) ON CONFLICT DO NOTHING`;
    return true;
  });
}

export async function activatePerson(personId: string, username: string, passwordHash: string) {
  const sql = getDb();
  return sql.begin(async (tx) => {
    const [person] = await tx`SELECT id, display_name, user_id FROM persons WHERE id = ${personId} AND deleted_at IS NULL FOR UPDATE`;
    if (!person || person.user_id) return null;
    const [user] = await tx`INSERT INTO users (id, username, password_hash, display_name)
      VALUES (${personId}, ${username}, ${passwordHash}, ${person.display_name}) RETURNING id, username`;
    const [calendar] = await tx`
      INSERT INTO calendars (owner_id, personal_user_id, name, color, is_default)
      VALUES (${personId}, ${user.id}, ${personalCalendarName(person.display_name, 'en')}, '#2E6F40', TRUE)
      RETURNING id
    `;
    await tx`INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at)
      VALUES (${calendar.id}, ${user.id}, 'owner', now())`;
    await tx`UPDATE users SET
      default_event_calendar_id = ${calendar.id},
      default_task_calendar_id = ${calendar.id},
      default_memo_calendar_id = ${calendar.id}
      WHERE id = ${user.id}`;
    return user;
  });
}

export async function changeGroupMember(groupId: string, memberId: string, role: 'admin' | 'member' | null, actorId: string) {
  const sql = getDb();
  return sql.begin(async (tx) => {
    await tx`SELECT id FROM groups WHERE id = ${groupId} AND deleted_at IS NULL FOR UPDATE`;
    const [actor] = await tx`SELECT role FROM group_members WHERE group_id = ${groupId} AND person_id = ${actorId} AND accepted_at IS NOT NULL`;
    const [target] = await tx`SELECT id, person_id, role, accepted_at FROM group_members WHERE group_id = ${groupId} AND id = ${memberId}`;
    if (!actor || !target || (actor.role !== 'admin' && !(role === null && target.person_id === actorId))) return 'not_found';
    if (target.role === 'admin' && target.accepted_at && role !== 'admin') {
      const [count] = await tx`SELECT COUNT(*)::int AS total FROM group_members WHERE group_id = ${groupId} AND role = 'admin' AND accepted_at IS NOT NULL`;
      if (count.total <= 1) return 'last_admin';
    }
    if (role === null) {
      if (target.accepted_at) await updateGroupCalendarAccess(tx, groupId, target.person_id, false);
      await tx`DELETE FROM group_members WHERE id = ${memberId}`;
    }
    else await tx`UPDATE group_members SET role = ${role}, updated_at = now() WHERE id = ${memberId}`;
    return 'ok';
  });
}

export async function touchPersonEvents(personId: string) {
  const sql = getDb();
  await sql`UPDATE events SET updated_at = now() WHERE calendar_id IN (SELECT id FROM calendars WHERE owner_id = ${personId})
    OR id IN (SELECT event_id FROM event_attendees WHERE user_id = ${personId})`;
}