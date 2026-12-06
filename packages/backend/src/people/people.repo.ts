import { getDb } from '../db/index.js';
import { personalCalendarName } from '../calendars/personal-calendar.js';
import { listCalendarsForUser } from '../calendars/calendars.repo.js';
import { eventAccess } from '../events/event-access.repo.js';
import { materializeGroupAssignments, refreshGroupAssignments } from './group-assignments.repo.js';
import type { DbEvent } from '../events/events.repo.js';
import type postgres from 'postgres';
import type { Person, PersonManager, Group, GroupMember, Visibility } from '@timeleaf/shared';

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

  const events = await tx<DbEvent[]>`
    SELECT e.* FROM events e
    WHERE e.calendar_id = ANY(${calendars.map((calendar) => calendar.id)}::uuid[])
      AND e.deleted_at IS NULL
  `;
  const before = await eventAccess(userId, events, false, tx);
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
  }
  const after = await eventAccess(userId, events, false, tx);
  const lostEvents = events.filter((event) =>
    before.get(event.id)?.visibility !== 'none' && after.get(event.id)?.visibility === 'none');
  const lostDetails = events.filter((event) =>
    before.get(event.id)?.visibility === 'full' && after.get(event.id)?.visibility !== 'full' && after.get(event.id)?.visibility !== 'none');
  await purgeStaleEventNotifications(tx, userId, [...lostEvents, ...lostDetails].map((event) => event.id));
  for (const event of lostEvents) await insertEventUnavailableNotice(tx, userId, event.id);
}

async function insertEventUnavailableNotice(
  tx: postgres.TransactionSql,
  userId: string,
  eventId: string,
) {
  await purgeStaleEventNotifications(tx, userId, [eventId]);
  await tx`
    INSERT INTO notifications (user_id, reference_type, reference_id, type, channel, payload, trigger_at)
    VALUES (${userId}, 'event', ${eventId}, 'event_unavailable', 'browser', ${tx.json({})}, now())
    ON CONFLICT (user_id, reference_id)
      WHERE reference_type = 'event' AND type = 'event_unavailable'
      DO NOTHING
  `;
}

async function purgeStaleEventNotifications(
  tx: postgres.TransactionSql,
  userId: string,
  eventIds: string[],
) {
  if (eventIds.length === 0) return;
  await tx`
    DELETE FROM notifications
    WHERE user_id = ${userId}
      AND reference_type = 'event'
      AND reference_id = ANY(${eventIds}::uuid[])
  `;
}

export async function canManage(actorId: string, personId: string): Promise<boolean> {
  return canManageWithSql(actorId, personId, getDb());
}

export async function canManageWithSql(
  actorId: string,
  personId: string,
  sql: postgres.Sql | postgres.TransactionSql,
): Promise<boolean> {
  const rows = await sql`
    SELECT id FROM persons WHERE id = ${personId} AND deleted_at IS NULL
      AND (id = ${actorId} OR EXISTS (
        SELECT 1 FROM person_managers WHERE person_id = ${personId} AND manager_id = ${actorId}
      ))
  `;
  return rows.length > 0;
}

export async function listPeople(
  actorId: string,
  sql: postgres.Sql | postgres.TransactionSql = getDb(),
): Promise<Person[]> {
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

async function archiveCalendars(tx: postgres.TransactionSql, calendarIds: string[]) {
  if (!calendarIds.length) return;
  const affected = await tx<{ calendar_id: string; user_id: string; event_id: string }[]>`
    SELECT DISTINCT c.id AS calendar_id, u.id AS user_id, e.id AS event_id
    FROM calendars c
    JOIN events e ON e.calendar_id = c.id AND e.deleted_at IS NULL
    JOIN users u ON (
      c.owner_id = u.id
      OR EXISTS (SELECT 1 FROM calendar_members cm WHERE cm.calendar_id = c.id AND cm.user_id = u.id AND cm.accepted_at IS NOT NULL)
      OR EXISTS (SELECT 1 FROM person_managers pm WHERE pm.person_id = c.owner_id AND pm.manager_id = u.id)
      OR EXISTS (SELECT 1 FROM group_members gm WHERE gm.group_id = c.group_id AND gm.person_id = u.id AND gm.accepted_at IS NOT NULL)
      OR u.default_event_calendar_id = c.id OR u.default_task_calendar_id = c.id OR u.default_memo_calendar_id = c.id
    )
    WHERE c.id = ANY(${calendarIds}::uuid[])
  `;
  await tx`
    INSERT INTO calendar_access_revocations (calendar_id, user_id, revoked_at)
    SELECT c.id, u.id, now() FROM calendars c JOIN users u ON (
      c.owner_id = u.id
      OR EXISTS (SELECT 1 FROM calendar_members cm WHERE cm.calendar_id = c.id AND cm.user_id = u.id)
      OR EXISTS (SELECT 1 FROM person_managers pm WHERE pm.person_id = c.owner_id AND pm.manager_id = u.id)
      OR EXISTS (SELECT 1 FROM group_members gm WHERE gm.group_id = c.group_id AND gm.person_id = u.id)
      OR u.default_event_calendar_id = c.id OR u.default_task_calendar_id = c.id OR u.default_memo_calendar_id = c.id
    ) WHERE c.id = ANY(${calendarIds}::uuid[])
    ON CONFLICT (calendar_id, user_id) DO UPDATE SET revoked_at = now()
  `;
  await tx`
    UPDATE users u SET
      default_event_calendar_id = CASE WHEN u.default_event_calendar_id = ANY(${calendarIds}::uuid[]) THEN personal.id ELSE u.default_event_calendar_id END,
      default_task_calendar_id = CASE WHEN u.default_task_calendar_id = ANY(${calendarIds}::uuid[]) THEN personal.id ELSE u.default_task_calendar_id END,
      default_memo_calendar_id = CASE WHEN u.default_memo_calendar_id = ANY(${calendarIds}::uuid[]) THEN personal.id ELSE u.default_memo_calendar_id END,
      updated_at = now()
    FROM calendars personal WHERE personal.personal_user_id = u.id AND personal.deleted_at IS NULL
      AND (u.default_event_calendar_id = ANY(${calendarIds}::uuid[])
        OR u.default_task_calendar_id = ANY(${calendarIds}::uuid[])
        OR u.default_memo_calendar_id = ANY(${calendarIds}::uuid[]))
  `;
  await tx`DELETE FROM calendar_members WHERE calendar_id = ANY(${calendarIds}::uuid[])`;
  await tx`DELETE FROM event_reminders WHERE event_id IN (SELECT id FROM events WHERE calendar_id = ANY(${calendarIds}::uuid[]))`;
  await tx`DELETE FROM notifications
    WHERE reference_type = 'calendar' AND reference_id = ANY(${calendarIds}::uuid[])
      OR reference_type = 'event' AND reference_id IN (SELECT id FROM events WHERE calendar_id = ANY(${calendarIds}::uuid[]))
      OR reference_type = 'task' AND reference_id IN (SELECT id FROM tasks WHERE calendar_id = ANY(${calendarIds}::uuid[]))`;
  for (const row of affected) {
    await tx`
      INSERT INTO notifications (user_id, reference_type, reference_id, type, channel, payload, trigger_at)
      VALUES (${row.user_id}, 'event', ${row.event_id}, 'event_unavailable', 'browser', ${tx.json({})}, now())
      ON CONFLICT (user_id, reference_id)
        WHERE reference_type = 'event' AND type = 'event_unavailable'
        DO NOTHING
    `;
  }
  await tx`UPDATE calendars SET deleted_at = now(), updated_at = now() WHERE id = ANY(${calendarIds}::uuid[])`;
}

async function lifecycleRecipients(tx: postgres.TransactionSql, personId: string | null, groupId: string | null) {
  const users = await tx<{ id: string }[]>`
    SELECT u.id FROM users u WHERE u.id = ${personId}
      OR EXISTS (SELECT 1 FROM person_managers pm WHERE pm.person_id = ${personId} AND pm.manager_id = u.id)
      OR EXISTS (SELECT 1 FROM person_shares ps WHERE ps.person_id = ${personId} AND ps.recipient_id = u.id)
      OR EXISTS (
        SELECT 1 FROM group_members gm WHERE gm.person_id = u.id AND (
          gm.group_id = ${groupId} OR gm.group_id IN (SELECT group_id FROM group_members WHERE person_id = ${personId})
        )
      )
      OR EXISTS (
        SELECT 1 FROM calendar_members cm JOIN calendars c ON c.id = cm.calendar_id
        WHERE cm.user_id = u.id AND (c.owner_id = ${personId} OR c.group_id = ${groupId})
      )
  `;
  return users.map((user) => user.id);
}

export function mutateManagedPerson(actorId: string, personId: string, displayName: string): Promise<Person | 'forbidden' | 'login_backed' | 'last_admin'>;
export function mutateManagedPerson(actorId: string, personId: string, displayName: null): Promise<{ recipients: string[] } | 'forbidden' | 'login_backed' | 'last_admin'>;
export async function mutateManagedPerson(actorId: string, personId: string, displayName: string | null): Promise<Person | { recipients: string[] } | 'forbidden' | 'login_backed' | 'last_admin'> {
  return getDb().begin(async (tx) => {
    const [person] = await tx<{ id: string; user_id: string | null; display_name: string }[]>`
      SELECT id, user_id, display_name FROM persons WHERE id = ${personId} AND deleted_at IS NULL FOR UPDATE
    `;
    const managers = await tx<{ manager_id: string }[]>`SELECT manager_id FROM person_managers WHERE person_id = ${personId}`;
    if (!person || (personId !== actorId && !managers.some((manager) => manager.manager_id === actorId))) return 'forbidden' as const;
    if (person.user_id || personId === actorId) return 'login_backed' as const;
    if (displayName !== null) {
      await tx`UPDATE persons SET display_name = ${displayName}, updated_at = now() WHERE id = ${personId}`;
      return { ...person, display_name: displayName, can_manage: true, can_release: false };
    }
    const groups = await tx<{ id: string }[]>`
      SELECT id FROM groups WHERE deleted_at IS NULL AND id IN (
        SELECT group_id FROM group_members WHERE person_id = ${personId}
      ) ORDER BY id FOR UPDATE
    `;
    for (const group of groups) {
      const [lastAdmin] = await tx`
        SELECT id FROM group_members WHERE group_id = ${group.id} AND person_id = ${personId}
          AND role = 'admin' AND accepted_at IS NOT NULL AND NOT EXISTS (
            SELECT 1 FROM group_members other JOIN persons p ON p.id = other.person_id AND p.deleted_at IS NULL
            WHERE other.group_id = ${group.id} AND other.person_id <> ${personId}
              AND other.role = 'admin' AND other.accepted_at IS NOT NULL
          )
      `;
      if (lastAdmin) return 'last_admin' as const;
    }
    const recipients = await lifecycleRecipients(tx, personId, null);
    const calendars = await tx<{ id: string }[]>`SELECT id FROM calendars WHERE owner_id = ${personId} AND deleted_at IS NULL FOR UPDATE`;
    await archiveCalendars(tx, calendars.map((calendar) => calendar.id));
    await tx`UPDATE events SET updated_at = now() WHERE id IN (SELECT event_id FROM event_attendees WHERE user_id = ${personId})`;
    await tx`DELETE FROM group_members WHERE person_id = ${personId}`;
    for (const group of groups) await refreshGroupAssignments(tx, group.id);
    await tx`DELETE FROM person_shares WHERE person_id = ${personId} OR recipient_id = ${personId}`;
    await tx`DELETE FROM person_managers WHERE person_id = ${personId} OR manager_id = ${personId}`;
    await tx`DELETE FROM event_permissions WHERE person_id = ${personId}`;
    await tx`UPDATE persons SET deleted_at = now(), updated_at = now() WHERE id = ${personId}`;
    return { recipients };
  });
}

export async function mutateGroup(actorId: string, groupId: string, name: string | null) {
  return getDb().begin(async (tx) => {
    const [group] = await tx<{ id: string; name: string }[]>`SELECT id, name FROM groups WHERE id = ${groupId} AND deleted_at IS NULL FOR UPDATE`;
    const [member] = await tx<{ role: 'admin'; accepted_at: Date }[]>`
      SELECT role, accepted_at FROM group_members WHERE group_id = ${groupId}
        AND person_id = ${actorId} AND role = 'admin' AND accepted_at IS NOT NULL
    `;
    if (!group || !member) return null;
    const recipients = await lifecycleRecipients(tx, null, groupId);
    if (name !== null) {
      await tx`UPDATE groups SET name = ${name}, updated_at = now() WHERE id = ${groupId}`;
    } else {
      const calendars = await tx<{ id: string }[]>`SELECT id FROM calendars WHERE group_id = ${groupId} AND deleted_at IS NULL FOR UPDATE`;
      await materializeGroupAssignments(tx, groupId);
      await archiveCalendars(tx, calendars.map((calendar) => calendar.id));
      await tx`DELETE FROM group_members WHERE group_id = ${groupId}`;
      await tx`UPDATE groups SET deleted_at = now(), updated_at = now() WHERE id = ${groupId}`;
    }
    return { group: { ...group, ...member, name: name ?? group.name }, recipients };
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
    SELECT gm.id, gm.person_id, p.display_name, gm.role, gm.calendar_role, gm.accepted_at
    FROM group_members gm JOIN persons p ON p.id = gm.person_id AND p.deleted_at IS NULL
    WHERE gm.group_id = ${groupId} ORDER BY p.display_name
  `;
}

export async function addGroupMember(groupId: string, personId: string, role: string, accepted: boolean, calendarRole: 'editor' | 'reader' = 'reader') {
  const sql = getDb();
  return sql.begin(async (tx) => {
    const [person] = await tx`SELECT id FROM persons WHERE id = ${personId} AND deleted_at IS NULL FOR UPDATE`;
    const [group] = await tx`SELECT id FROM groups WHERE id = ${groupId} AND deleted_at IS NULL FOR UPDATE`;
    if (!person || !group) return null;
    const rows = await tx`
      INSERT INTO group_members (group_id, person_id, role, calendar_role, accepted_at)
      VALUES (${groupId}, ${personId}, ${role}, ${calendarRole}, ${accepted ? new Date() : null})
      ON CONFLICT (group_id, person_id) DO NOTHING RETURNING id, person_id, role, calendar_role, accepted_at
    `;
    if (accepted && rows[0]) await updateGroupCalendarAccess(tx, groupId, personId, true);
    if (accepted && rows[0]) await refreshGroupAssignments(tx, groupId);
    return rows[0] ?? null;
  });
}

export async function respondGroup(actorId: string, groupId: string, accept: boolean) {
  const sql = getDb();
  if (accept) {
    return sql.begin(async (tx) => {
      const [group] = await tx`SELECT id FROM groups WHERE id = ${groupId} AND deleted_at IS NULL FOR UPDATE`;
      if (!group) return null;
      const rows = await tx`UPDATE group_members SET accepted_at = now(), updated_at = now()
        WHERE group_id = ${groupId} AND person_id = ${actorId} AND accepted_at IS NULL RETURNING id`;
      if (rows[0]) await updateGroupCalendarAccess(tx, groupId, actorId, true);
      if (rows[0]) await refreshGroupAssignments(tx, groupId);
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

export async function listOfflineShares(
  personIds: string[],
  sql: postgres.Sql | postgres.TransactionSql = getDb(),
) {
  if (personIds.length === 0) return [];
  return sql<Array<{ person_id: string; recipient_id: string; visibility: Visibility }>>`
    SELECT person_id, recipient_id, visibility
    FROM person_shares
    WHERE person_id = ANY(${personIds}::uuid[])
    ORDER BY person_id, recipient_id
  `;
}

export async function listOfflineManagers(
  personIds: string[],
  sql: postgres.Sql | postgres.TransactionSql = getDb(),
) {
  if (personIds.length === 0) return [];
  return sql<Array<{
    person_id: string;
    manager_id: string;
    display_name: string;
    can_revoke: boolean;
  }>>`
    SELECT pm.person_id, pm.manager_id, u.display_name,
      (pm.manager_id IS DISTINCT FROM p.created_by::uuid
        AND (p.user_id::uuid IS NOT NULL OR (
          SELECT COUNT(*) FROM person_managers other
          JOIN users manager ON manager.id = other.manager_id
          WHERE other.person_id = p.id
        ) > 1)) AS can_revoke
    FROM person_managers pm
    JOIN persons p ON p.id = pm.person_id AND p.deleted_at IS NULL
    JOIN users u ON u.id = pm.manager_id
    WHERE pm.person_id = ANY(${personIds}::uuid[])
    ORDER BY p.id, u.display_name, pm.manager_id
  `;
}

export async function listAcceptedGroupMembersByGroups(
  groupIds: string[],
  sql: postgres.Sql | postgres.TransactionSql = getDb(),
) {
  if (groupIds.length === 0) return [];
  return sql<Array<GroupMember & { group_id: string }>>`
    SELECT gm.id, gm.group_id, gm.person_id, p.display_name, gm.role,
      gm.calendar_role, gm.accepted_at
    FROM group_members gm
    JOIN persons p ON p.id = gm.person_id AND p.deleted_at IS NULL
    WHERE gm.group_id = ANY(${groupIds}::uuid[]) AND gm.accepted_at IS NOT NULL
    ORDER BY gm.group_id, p.display_name, gm.person_id
  `;
}

export async function setShare(personId: string, recipientId: string, visibility: Visibility) {
  return getDb().begin(async (tx) => {
    const events = await tx<DbEvent[]>`
      SELECT e.* FROM events e
      JOIN calendars c ON c.id = e.calendar_id AND c.deleted_at IS NULL
      WHERE e.deleted_at IS NULL AND (
        c.owner_id = ${personId}
        OR COALESCE(e.parent_event_id, e.id) IN (
          SELECT event_id FROM event_attendees WHERE user_id = ${personId}
        )
      )
    `;
    const before = await eventAccess(recipientId, events, false, tx);
    const [row] = await tx`INSERT INTO person_shares (person_id, recipient_id, visibility)
      VALUES (${personId}, ${recipientId}, ${visibility}) ON CONFLICT (person_id, recipient_id)
      DO UPDATE SET visibility = EXCLUDED.visibility, updated_at = now() RETURNING recipient_id, visibility`;
    const after = await eventAccess(recipientId, events, false, tx);
    const lostEvents = events.filter((event) =>
      before.get(event.id)?.visibility !== 'none' && after.get(event.id)?.visibility === 'none');
    const lostDetails = events.filter((event) =>
      before.get(event.id)?.visibility === 'full' && after.get(event.id)?.visibility !== 'full' && after.get(event.id)?.visibility !== 'none');
    await purgeStaleEventNotifications(tx, recipientId, [...lostEvents, ...lostDetails].map((event) => event.id));
    for (const event of lostEvents) await insertEventUnavailableNotice(tx, recipientId, event.id);
    return row;
  });
}

async function lockManagedPerson(tx: postgres.TransactionSql, actorId: string, personId: string) {
  const [person] = await tx<{ user_id: string | null; created_by: string | null; creator_released_at: Date | null }[]>`
    SELECT user_id, created_by, creator_released_at FROM persons
    WHERE id = ${personId} AND deleted_at IS NULL FOR UPDATE
  `;
  if (!person) return null;
  const [manager] = await tx`SELECT manager_id FROM person_managers WHERE person_id = ${personId} AND manager_id = ${actorId}`;
  return personId === actorId || manager ? person : null;
}

export async function listManagers(actorId: string, personId: string): Promise<PersonManager[] | null> {
  return getDb().begin(async (tx) => {
    const person = await lockManagedPerson(tx, actorId, personId);
    if (!person) return null;
    return tx<PersonManager[]>`
      SELECT pm.manager_id, u.display_name,
        (pm.manager_id IS DISTINCT FROM ${person.created_by}::uuid
          AND (${person.user_id}::uuid IS NOT NULL OR (SELECT COUNT(*) FROM person_managers other
            JOIN users manager ON manager.id = other.manager_id WHERE other.person_id = ${personId}) > 1)) AS can_revoke
      FROM person_managers pm JOIN users u ON u.id = pm.manager_id
      WHERE pm.person_id = ${personId} ORDER BY u.display_name, pm.manager_id
    `;
  });
}

export async function setManager(personId: string, managerId: string, actorId: string) {
  return getDb().begin(async (tx) => {
    const person = await lockManagedPerson(tx, actorId, personId);
    if (!person) return 'forbidden' as const;
    if (person.creator_released_at && person.created_by === managerId) return 'released' as const;
    const [target] = await tx`SELECT p.id FROM persons p JOIN users u ON u.id = p.user_id
      WHERE p.id = ${managerId} AND p.deleted_at IS NULL`;
    if (!target) return 'invalid_manager' as const;
    const recipients = await lifecycleRecipients(tx, personId, null);
    await tx`INSERT INTO person_managers (person_id, manager_id) VALUES (${personId}, ${managerId}) ON CONFLICT DO NOTHING`;
    await tx`DELETE FROM calendar_access_revocations WHERE user_id = ${managerId}
      AND calendar_id IN (SELECT id FROM calendars WHERE owner_id = ${personId} AND deleted_at IS NULL)`;
    await tx`UPDATE events SET updated_at = now() WHERE created_by = ${personId}
      OR calendar_id IN (SELECT id FROM calendars WHERE owner_id = ${personId})
      OR COALESCE(parent_event_id, id) IN (SELECT event_id FROM event_attendees WHERE user_id = ${personId})`;
    return { recipients: [...new Set([...recipients, managerId])] };
  });
}

export async function removeManager(actorId: string, personId: string, managerId: string) {
  return getDb().begin(async (tx) => {
    const person = await lockManagedPerson(tx, actorId, personId);
    if (!person) return 'forbidden' as const;
    const managers = await tx<{ manager_id: string; login_backed: boolean }[]>`
      SELECT pm.manager_id, EXISTS (SELECT 1 FROM users u WHERE u.id = pm.manager_id) AS login_backed
      FROM person_managers pm WHERE pm.person_id = ${personId}`;
    if (!managers.some((manager) => manager.manager_id === managerId)) return 'not_found' as const;
    if (managerId === person.created_by) return 'creator' as const;
    if (!person.user_id && managers.some((manager) => manager.manager_id === managerId && manager.login_backed)
      && managers.filter((manager) => manager.login_backed).length <= 1) return 'last_manager' as const;
    const recipients = await lifecycleRecipients(tx, personId, null);
    const events = await tx<DbEvent[]>`SELECT e.* FROM events e JOIN calendars c ON c.id = e.calendar_id
      WHERE c.deleted_at IS NULL AND e.deleted_at IS NULL AND (c.owner_id = ${personId} OR e.created_by = ${personId}
        OR COALESCE(e.parent_event_id, e.id) IN (SELECT event_id FROM event_attendees WHERE user_id = ${personId}))`;
    const before = await eventAccess(managerId, events, true, tx);
    await tx`DELETE FROM person_managers WHERE person_id = ${personId} AND manager_id = ${managerId}`;
    const after = await eventAccess(managerId, events, true, tx);
    const lostEvents = events.filter((event) => before.get(event.id)?.visibility !== 'none' && after.get(event.id)?.visibility === 'none').map((event) => event.id);
    const lostDetails = events.filter((event) => before.get(event.id)?.visibility === 'full' && after.get(event.id)?.visibility !== 'full').map((event) => event.id);
    const staleEvents = [...new Set([...lostEvents, ...lostDetails])];
    await purgeStaleEventNotifications(tx, managerId, staleEvents);
    for (const eventId of lostEvents) await insertEventUnavailableNotice(tx, managerId, eventId);
    const calendars = await tx<{ id: string; shared: boolean }[]>`
      SELECT c.id, EXISTS (SELECT 1 FROM person_shares ps WHERE ps.person_id = c.owner_id
        AND ps.recipient_id = ${managerId} AND ps.visibility <> 'none') AS shared
      FROM calendars c WHERE c.owner_id = ${personId} AND c.deleted_at IS NULL`;
    const retained = new Set((await listCalendarsForUser(managerId, tx)).map((calendar) => calendar.id));
    const lostCalendars = calendars.filter((calendar) => !retained.has(calendar.id)).map((calendar) => calendar.id);
    const revokedCalendars = calendars.filter((calendar) => !retained.has(calendar.id) && !calendar.shared
      && !events.some((event) => event.calendar_id === calendar.id && after.get(event.id)?.visibility !== 'none')).map((calendar) => calendar.id);
    if (revokedCalendars.length) await tx`
      INSERT INTO calendar_access_revocations (calendar_id, user_id, revoked_at)
      SELECT id, ${managerId}, now() FROM calendars WHERE id = ANY(${revokedCalendars}::uuid[])
      ON CONFLICT (calendar_id, user_id) DO UPDATE SET revoked_at = now()`;
    await tx`UPDATE users u SET
      default_event_calendar_id = CASE WHEN u.default_event_calendar_id = ANY(${lostCalendars}::uuid[]) THEN personal.id ELSE u.default_event_calendar_id END,
      default_task_calendar_id = CASE WHEN u.default_task_calendar_id = ANY(${lostCalendars}::uuid[]) THEN personal.id ELSE u.default_task_calendar_id END,
      default_memo_calendar_id = CASE WHEN u.default_memo_calendar_id = ANY(${lostCalendars}::uuid[]) THEN personal.id ELSE u.default_memo_calendar_id END,
      updated_at = now()
      FROM calendars personal WHERE personal.personal_user_id = u.id AND personal.deleted_at IS NULL AND u.id = ${managerId}`;
    await tx`DELETE FROM event_reminders WHERE user_id = ${managerId} AND event_id = ANY(${staleEvents}::uuid[])`;
    if (lostCalendars.length > 0) {
      await tx`DELETE FROM notifications WHERE user_id = ${managerId} AND (
        reference_type = 'calendar' AND reference_id = ANY(${lostCalendars}::uuid[])
        OR reference_type = 'task' AND reference_id IN (
          SELECT id FROM tasks WHERE calendar_id = ANY(${lostCalendars}::uuid[])
        )
      )`;
    }
    await tx`UPDATE events SET updated_at = now() WHERE id = ANY(${events.map((event) => event.id)}::uuid[])`;
    return { recipients: [...new Set([...recipients, managerId])] };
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
      INSERT INTO calendars (
        owner_id, personal_user_id, name, color, is_default,
        default_event_assignment, default_task_assignment
      )
      VALUES (${personId}, ${user.id}, ${personalCalendarName(person.display_name, 'en')}, '#2E6F40', TRUE, 'creator', 'creator')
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

export async function changeGroupMember(groupId: string, memberId: string, role: 'admin' | 'member' | null, actorId: string, calendarRole?: 'editor' | 'reader') {
  const sql = getDb();
  return sql.begin(async (tx) => {
    const [group] = await tx`SELECT id FROM groups WHERE id = ${groupId} AND deleted_at IS NULL FOR UPDATE`;
    if (!group) return 'not_found';
    const [actor] = await tx`SELECT role FROM group_members WHERE group_id = ${groupId} AND person_id = ${actorId} AND accepted_at IS NOT NULL`;
    const [target] = await tx`SELECT id, person_id, role, accepted_at FROM group_members WHERE group_id = ${groupId} AND id = ${memberId}`;
    if (!actor || !target || (actor.role !== 'admin' && !(role === null && target.person_id === actorId))) return 'not_found';
    if (!calendarRole && target.role === 'admin' && target.accepted_at && role !== 'admin') {
      const [count] = await tx`SELECT COUNT(*)::int AS total FROM group_members WHERE group_id = ${groupId} AND role = 'admin' AND accepted_at IS NOT NULL`;
      if (count.total <= 1) return 'last_admin';
    }
    if (calendarRole) await tx`UPDATE group_members SET calendar_role = ${calendarRole}, updated_at = now() WHERE id = ${memberId}`;
    else if (role === null) {
      if (target.accepted_at) await updateGroupCalendarAccess(tx, groupId, target.person_id, false);
      await tx`DELETE FROM group_members WHERE id = ${memberId}`;
      if (target.accepted_at) await refreshGroupAssignments(tx, groupId);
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