import { getDb } from '../db/index.js';
import type { DbEvent } from '../events/events.repo.js';
import { eventAccess } from '../events/event-access.repo.js';
import { createAndDispatch, createEventUnavailableAndDispatch } from './notifications.service.js';

type EventActivityType = 'new_event' | 'event_update' | 'event_activity';
type EventRecipientAccess = {
  visibility: 'full' | 'title' | 'busy' | 'none';
  participant: boolean;
  response_status: string | null;
};

export async function eventRecipients(event: DbEvent): Promise<Map<string, EventRecipientAccess>> {
  const rows = await getDb()<{
    user_id: string;
  }[]>`
    SELECT DISTINCT p.user_id
    FROM events e
    JOIN calendars c ON c.id = e.calendar_id
    JOIN persons p ON p.user_id IS NOT NULL AND p.deleted_at IS NULL
    WHERE e.id = ${event.id}
      AND (
        e.created_by = p.id
        OR c.owner_id = p.id
        OR EXISTS (
          SELECT 1 FROM calendar_members cm
          WHERE cm.calendar_id = c.id AND cm.user_id = p.id AND cm.accepted_at IS NOT NULL
        )
        OR EXISTS (
          SELECT 1 FROM group_members gm
          WHERE gm.group_id = c.group_id AND gm.person_id = p.id AND gm.accepted_at IS NOT NULL
        )
        OR EXISTS (
          SELECT 1 FROM event_attendees ea
          WHERE ea.event_id = COALESCE(e.parent_event_id, e.id) AND ea.user_id = p.id
        )
        OR EXISTS (
          SELECT 1 FROM event_permissions ep
          WHERE ep.event_id = COALESCE(e.parent_event_id, e.id) AND ep.person_id = p.id
        )
        OR EXISTS (
          SELECT 1 FROM person_managers pm
          WHERE pm.manager_id = p.id AND (
            pm.person_id = c.owner_id OR pm.person_id = e.created_by
            OR pm.person_id IN (
              SELECT ea.user_id FROM event_attendees ea
              WHERE ea.event_id = COALESCE(e.parent_event_id, e.id)
            )
          )
        )
        OR EXISTS (
          SELECT 1 FROM person_shares ps
          WHERE ps.recipient_id = p.id AND (
            ps.person_id = c.owner_id
            OR ps.person_id IN (
              SELECT ea.user_id FROM event_attendees ea
              WHERE ea.event_id = COALESCE(e.parent_event_id, e.id)
                AND ea.response_status <> 'declined'
            )
          )
        )
      )
  `;
  const accessRows = await Promise.all(rows.map(async ({ user_id }) => {
    const access = (await eventAccess(user_id, [event], false)).get(event.id);
    if (!access || access.visibility === 'none') return null;
    return [user_id, {
      visibility: access.visibility,
      participant: access.participant,
      response_status: access.response_status,
    }] as const;
  }));
  return new Map(accessRows.filter((row): row is NonNullable<typeof row> => row !== null));
}

function eventNotificationPayload(
  event: DbEvent,
  options: {
    occurrenceStart?: string | Date | null;
    recurrenceScope?: 'series' | 'occurrence' | 'this_and_future';
  },
): Record<string, unknown> {
  const payload: Record<string, unknown> = {};
  if (options.occurrenceStart) {
    const occurrence = options.occurrenceStart instanceof Date
      ? options.occurrenceStart
      : new Date(options.occurrenceStart);
    if (!Number.isNaN(occurrence.getTime())) payload.occurrence_start = occurrence.toISOString();
  }
  if (options.recurrenceScope) payload.recurrence_scope = options.recurrenceScope;
  if (event.recurrence_rule || event.parent_event_id) payload.series = true;
  return payload;
}

async function notifyAuthorizedEventUsers(
  event: DbEvent,
  recipients: Map<string, EventRecipientAccess>,
  actorId: string,
  type: EventActivityType,
  options: {
    onlyUserIds?: string[];
    excludeUserIds?: string[];
    occurrenceStart?: string | Date | null;
    recurrenceScope?: 'series' | 'occurrence' | 'this_and_future';
  } = {},
): Promise<void> {
  const allowedRecipients = options.onlyUserIds ? new Set(options.onlyUserIds) : null;
  const excludedRecipients = new Set(options.excludeUserIds ?? []);
  const payload = eventNotificationPayload(event, options);
  for (const [recipientId, access] of recipients) {
    if (recipientId === actorId || excludedRecipients.has(recipientId) ||
        (allowedRecipients && !allowedRecipients.has(recipientId))) continue;
    await createAndDispatch({
      user_id: recipientId,
      reference_type: 'event',
      reference_id: event.id,
      type,
      channel: 'browser',
      payload: {
        ...payload,
        participant: access.participant,
        response_status: access.participant ? access.response_status : null,
      },
      trigger_at: new Date(),
    });
  }
}

export async function notifyEventParticipants(
  event: DbEvent,
  actorId: string,
  type: EventActivityType,
  options: {
    excludeUserIds?: string[];
    onlyUserIds?: string[];
    occurrenceStart?: string | Date | null;
    recurrenceScope?: 'series' | 'occurrence' | 'this_and_future';
  } = {},
): Promise<void> {
  await notifyAuthorizedEventUsers(event, await eventRecipients(event), actorId, type, options);
}

export async function notifyEventAccessChange(
  event: DbEvent,
  actorId: string,
  previousRecipients: Iterable<string>,
  type: EventActivityType,
  options: {
    excludeUserIds?: string[];
    occurrenceStart?: string | Date | null;
    recurrenceScope?: 'series' | 'occurrence' | 'this_and_future';
  } = {},
): Promise<void> {
  const currentRecipients = await eventRecipients(event);
  const currentIds = new Set(currentRecipients.keys());
  for (const userId of previousRecipients) {
    if (!currentIds.has(userId) && userId !== actorId) {
      await createEventUnavailableAndDispatch({
        user_id: userId,
        reference_type: 'event',
        reference_id: event.id,
        type: 'event_unavailable',
        channel: 'browser',
        payload: {},
        trigger_at: new Date(),
      });
    }
  }
  await notifyAuthorizedEventUsers(event, currentRecipients, actorId, type, options);
}

export async function notifyEventUnavailable(
  eventId: string,
  recipientId: string,
  actorId: string,
  payload: Record<string, unknown> = {},
): Promise<void> {
  if (recipientId === actorId) return;
  await createEventUnavailableAndDispatch({
    user_id: recipientId,
    reference_type: 'event',
    reference_id: eventId,
    type: 'event_unavailable',
    channel: 'browser',
    payload,
    trigger_at: new Date(),
  });
}

export async function notifyCalendarMembershipChange(
  calendarId: string,
  actorId: string,
  recipientId: string,
  unavailable = false,
): Promise<void> {
  if (recipientId === actorId) return;
  await createAndDispatch({
    user_id: recipientId,
    reference_type: 'calendar',
    reference_id: calendarId,
    type: unavailable ? 'event_unavailable' : 'calendar_membership',
    channel: 'browser',
    payload: {},
    trigger_at: new Date(),
  });
}

export async function notifyTaskAssignmentChanges(
  task: { id: string; assignee_ids: string[] },
  actorId: string,
  previousAssigneeIds: string[] = [],
): Promise<void> {
  const before = new Set(previousAssigneeIds);
  const after = new Set(task.assignee_ids);
  const changed = [
    ...[...after].filter((personId) => !before.has(personId)).map((personId) => [personId, 'assigned'] as const),
    ...[...before].filter((personId) => !after.has(personId)).map((personId) => [personId, 'unassigned'] as const),
  ];

  for (const [personId, action] of changed) {
    const [person] = await getDb()<{
      user_id: string | null;
    }[]>`SELECT user_id FROM persons WHERE id = ${personId} AND deleted_at IS NULL`;
    const recipientId = person?.user_id;
    if (!recipientId || recipientId === actorId) continue;
    await createAndDispatch({
      user_id: recipientId,
      reference_type: 'task',
      reference_id: task.id,
      type: 'task_assignment',
      channel: 'browser',
      payload: { assignment_action: action },
      trigger_at: new Date(),
    });
  }
}
