import type postgres from 'postgres';

export type GroupAssignmentDatabase = postgres.Sql | postgres.TransactionSql;

export async function addGroupEventAttendees(
  sql: GroupAssignmentDatabase,
  eventId: string,
  groupId: string,
  creatorId: string,
): Promise<void> {
  await sql`
    INSERT INTO event_attendees (event_id, user_id, response_status, is_optional)
    SELECT ${eventId}, gm.person_id,
      CASE WHEN gm.person_id = ${creatorId} THEN 'accepted' ELSE 'pending' END,
      FALSE
    FROM group_members gm
    WHERE gm.group_id = ${groupId} AND gm.accepted_at IS NOT NULL
    ON CONFLICT (event_id, user_id) DO NOTHING
  `;
}

export async function refreshGroupAssignments(sql: GroupAssignmentDatabase, groupId: string): Promise<void> {
  await sql`
    DELETE FROM event_attendees ea
    USING events e
    WHERE e.attendee_group_id = ${groupId}
      AND ea.event_id = e.id
      AND NOT EXISTS (
        SELECT 1 FROM group_members gm
        WHERE gm.group_id = ${groupId}
          AND gm.person_id = ea.user_id
          AND gm.accepted_at IS NOT NULL
      )
  `;
  await sql`
    INSERT INTO event_attendees (event_id, user_id, response_status, is_optional)
    SELECT e.id, gm.person_id, 'pending', FALSE
    FROM events e
    JOIN group_members gm ON gm.group_id = ${groupId} AND gm.accepted_at IS NOT NULL
    WHERE e.attendee_group_id = ${groupId} AND e.deleted_at IS NULL
    ON CONFLICT (event_id, user_id) DO NOTHING
  `;
  await sql`UPDATE events SET updated_at = now() WHERE attendee_group_id = ${groupId} AND deleted_at IS NULL`;
  await sql`UPDATE tasks SET updated_at = now() WHERE assignee_group_id = ${groupId} AND deleted_at IS NULL`;
}

export async function materializeGroupAssignments(sql: GroupAssignmentDatabase, groupId: string): Promise<void> {
  await refreshGroupAssignments(sql, groupId);
  await sql`
    INSERT INTO task_assignees (task_id, person_id)
    SELECT t.id, gm.person_id
    FROM tasks t
    JOIN group_members gm ON gm.group_id = ${groupId} AND gm.accepted_at IS NOT NULL
    WHERE t.assignee_group_id = ${groupId} AND t.deleted_at IS NULL
    ON CONFLICT (task_id, person_id) DO NOTHING
  `;
  await sql`UPDATE events SET attendee_group_id = NULL, updated_at = now() WHERE attendee_group_id = ${groupId}`;
  await sql`UPDATE tasks SET assignee_group_id = NULL, updated_at = now() WHERE assignee_group_id = ${groupId}`;
}
