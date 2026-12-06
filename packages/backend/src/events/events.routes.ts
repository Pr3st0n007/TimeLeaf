import type { FastifyPluginAsync } from 'fastify';
import {
  CreateEventSchema,
  UpdateEventSchema,
  AddAttendeeSchema,
  UpdateAttendeeResponseSchema,
  UpdateEventAttendeeSchema,
  EventAttendeeRosterReplaySchema,
  ErrorCodes,
} from '@timeleaf/shared';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './events.service.js';
import { AppError, ConflictError } from '@timeleaf/shared';
import { broadcastToUser } from '../sync/sse.js';
import { PeopleEventsQuerySchema, EventPermissionSchema } from '@timeleaf/shared';
import { z } from 'zod';
import { getDb } from '../db/index.js';
import {
  eventRecipients,
  notifyEventAccessChange,
  notifyEventParticipants,
  notifyEventUnavailable,
} from '../notifications/notification-activity.service.js';
import { eventAccess } from './event-access.repo.js';

const EVENT_NOTIFICATION_FIELDS = [
  'title',
  'description',
  'start_at',
  'end_at',
  'all_day',
  'location',
  'status',
  'recurrence_rule',
  'recurrence_until',
  'calendar_id',
  'attendee_group_id',
] as const;

function comparableEventValue(value: unknown): unknown {
  if (value instanceof Date) return value.getTime();
  if (typeof value === 'string' && /^\d{4}-\d{2}-\d{2}T/.test(value)) {
    const time = Date.parse(value);
    if (!Number.isNaN(time)) return time;
  }
  return value;
}

async function eventAssignmentSignature(event: { id: string; parent_event_id?: string | null }): Promise<string> {
  const rows = await getDb()<{
    user_id: string;
    is_optional: boolean;
    response_status: string;
  }[]>`
    SELECT user_id, is_optional, response_status
    FROM event_attendees
    WHERE event_id = ${event.parent_event_id ?? event.id}
    ORDER BY user_id
  `;
  return JSON.stringify(rows);
}

type NotificationComparableEvent = { [K in typeof EVENT_NOTIFICATION_FIELDS[number]]: unknown };

function eventNotificationChanged(before: NotificationComparableEvent, after: NotificationComparableEvent): boolean {
  return EVENT_NOTIFICATION_FIELDS.some((field) =>
    comparableEventValue(before[field]) !== comparableEventValue(after[field]));
}

function recurrenceNotificationScope(
  before: { recurrence_rule?: string | null; parent_event_id?: string | null },
  after: { recurrence_rule?: string | null; parent_event_id?: string | null },
  scope: string,
): 'series' | 'occurrence' | 'this_and_future' | undefined {
  if (!(before.recurrence_rule || before.parent_event_id || after.recurrence_rule || after.parent_event_id)) return undefined;
  if (scope === 'all') return 'series';
  if (scope === 'this_and_future') return 'this_and_future';
  return 'occurrence';
}

async function broadcastEventUpdate(calendarId: string, payload: unknown) {
  try {
    void payload;
    const sql = getDb();
    const members = await sql<{ user_id: string }[]>`
      SELECT DISTINCT p.user_id FROM persons p WHERE p.user_id IS NOT NULL AND (
        EXISTS (SELECT 1 FROM calendar_members cm WHERE cm.calendar_id = ${calendarId} AND cm.user_id = p.id AND cm.accepted_at IS NOT NULL)
        OR EXISTS (SELECT 1 FROM calendars c JOIN group_members gm ON gm.group_id = c.group_id
          WHERE c.id = ${calendarId} AND gm.person_id = p.id AND gm.accepted_at IS NOT NULL)
        OR EXISTS (SELECT 1 FROM events e JOIN event_attendees ea ON ea.event_id = COALESCE(e.parent_event_id, e.id)
          WHERE e.calendar_id = ${calendarId} AND ea.user_id = p.id)
        OR EXISTS (SELECT 1 FROM calendars c WHERE c.id = ${calendarId} AND c.owner_id = p.id)
        OR EXISTS (SELECT 1 FROM person_shares ps WHERE ps.recipient_id = p.id)
        OR EXISTS (SELECT 1 FROM person_managers pm WHERE pm.manager_id = p.id)
      ) AND NOT EXISTS (
        SELECT 1 FROM calendar_access_revocations car WHERE car.calendar_id = ${calendarId} AND car.user_id = p.user_id
      )
    `;
    for (const member of members) {
      broadcastToUser(member.user_id, { type: 'calendar_event_updated', payload: { action: 'invalidate' } });
    }
  } catch {
    // broadcast failure must not crash the request
  }
}

export const eventsRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.addHook('preHandler', authenticate);

  fastify.get('/api/v1/events/people', async (request) => {
    const query = PeopleEventsQuerySchema.parse(request.query);
    return { data: await service.listPeopleEvents(request.user.sub, query.person_ids, query.start, query.end, query.match), error: null };
  });

  fastify.get('/api/v1/events/invitees', async (request) => {
    const query = z.object({ calendar_id: z.string().uuid() }).parse(request.query);
    return { data: await service.listEventInvitees(query.calendar_id, request.user.sub), error: null };
  });

  fastify.get('/api/v1/events/:id/permissions', async (request) => {
    const { id } = z.object({ id: z.string().uuid() }).parse(request.params);
    return { data: await service.listEventPermissions(id, request.user.sub), error: null };
  });
  fastify.put('/api/v1/events/:id/permissions', async (request) => {
    const { id } = z.object({ id: z.string().uuid() }).parse(request.params);
    const body = EventPermissionSchema.parse(request.body);
    const event = await service.getEvent(id, request.user.sub);
    const previousVisibility = (await eventAccess(body.person_id, [event], false)).get(id)?.visibility;
    const data = await service.setEventPermission(id, request.user.sub, body.person_id, body.visibility, body.can_edit);
    const updatedVisibility = (await eventAccess(body.person_id, [event], false)).get(id)?.visibility;
    if (previousVisibility && previousVisibility !== 'none' && updatedVisibility === 'none') {
      await notifyEventUnavailable(id, body.person_id, request.user.sub).catch(() => undefined);
    }
    void broadcastEventUpdate(event.calendar_id, null);
    return { data, error: null };
  });
  fastify.put('/api/v1/events/:id/private-note', async (request) => {
    const { id } = z.object({ id: z.string().uuid() }).parse(request.params);
    const body = z.object({ private_note: z.string().max(4000) }).strict().parse(request.body);
    return { data: await service.setEventPrivateNote(id, request.user.sub, body.private_note), error: null };
  });
  fastify.patch('/api/v1/events/:id/attendees/:personId', async (request, reply) => {
    const { id, personId } = z.object({ id: z.string().uuid(), personId: z.string().uuid() }).parse(request.params);
    const body = UpdateEventAttendeeSchema.parse(request.body);
    let data;
    let before: Awaited<ReturnType<typeof service.getEvent>>;
    let previousRecipients: Iterable<string> = [];
    try {
      before = await service.getEvent(id, request.user.sub);
      previousRecipients = (await eventRecipients(before)).keys();
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
    if (body.response_status !== undefined) {
      data = personId === request.user.sub
        ? await service.updateOwnEventAttendance(id, request.user.sub, body.response_status)
        : await service.updateManagedAttendance(id, request.user.sub, personId, body.response_status);
    }
    if (body.is_optional !== undefined) {
      data = await service.setEventAttendeeOptional(id, request.user.sub, personId, body.is_optional);
    }
    const event = await service.getEvent(id, request.user.sub);
    if (before && (body.response_status !== undefined || body.is_optional !== undefined)) {
      await notifyEventAccessChange(event, request.user.sub, previousRecipients, 'event_update')
        .catch(() => undefined);
    }
    void broadcastEventUpdate(event.calendar_id, null);
    return { data, error: null };
  });

  fastify.get<{ Querystring: { calendar_id: string; start: string; end: string } }>('/api/v1/events', async (request, reply) => {
    const { calendar_id, start, end } = request.query;
    if (!calendar_id || !start || !end) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'calendar_id, start, end are required' } });
    }
    try {
      const events = await service.listEvents(request.user.sub, calendar_id, start, end);
      return reply.send({ data: events, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.post('/api/v1/events', async (request, reply) => {
    const parsed = CreateEventSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    try {
      const event = await service.createEvent(request.user.sub, parsed.data);
      await notifyEventParticipants(event, request.user.sub, 'new_event', {
        recurrenceScope: event.recurrence_rule ? 'series' : undefined,
      }).catch(() => undefined);
      void broadcastEventUpdate(event.calendar_id, { action: 'created', event });
      return reply.status(201).send({ data: event, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  // NOTE: registered before /api/v1/events/:id so 'search' is never captured as an id.
  fastify.get<{ Querystring: { query?: string; limit?: string } }>('/api/v1/events/search', async (request, reply) => {
    const query = request.query.query ?? '';
    if (query.trim().length === 0) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'query must not be empty' } });
    }
    const parsedLimit = request.query.limit ? Number.parseInt(request.query.limit, 10) : service.SEARCH_DEFAULT_LIMIT;
    const limit = Number.isFinite(parsedLimit) && parsedLimit > 0 ? parsedLimit : service.SEARCH_DEFAULT_LIMIT;
    try {
      const events = await service.searchEvents(request.user.sub, query, limit);
      return reply.send({ data: events, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.get<{ Params: { id: string } }>('/api/v1/events/:id', async (request, reply) => {
    try {
      const event = await service.getEvent(request.params.id, request.user.sub);
      return reply.send({ data: event, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.patch<{ Params: { id: string }; Querystring: { scope?: string; occurrence_start?: string } }>('/api/v1/events/:id', async (request, reply) => {
    const parsed = UpdateEventSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    const { version, base_values: baseValues, ...rest } = parsed.data;
    const scope = request.query.scope ?? 'this';
    const occurrenceStart = request.query.occurrence_start;
    try {
      // Capture the source calendar id BEFORE the update so that, if the user
      // moved the event to a different calendar, both the source and target
      // calendar subscribers receive a sync event (the source needs to drop
      // the event from its visible range).
      const before = await service.getEvent(request.params.id, request.user.sub).catch(() => null);
      const previousRecipients = before
        ? (await eventRecipients(before)).keys()
        : [];
      const previousAssignments = before ? await eventAssignmentSignature(before) : null;
      const updated = await service.updateEvent(
        request.params.id,
        request.user.sub,
        version,
        rest,
        scope,
        occurrenceStart,
        baseValues,
      );
      const assignmentsChanged = before && previousAssignments !== await eventAssignmentSignature(updated);
      if (before && (eventNotificationChanged(before, updated) || assignmentsChanged || scope === 'this_and_future')) {
        const recurrenceScope = recurrenceNotificationScope(before, updated, scope);
        await notifyEventAccessChange(updated, request.user.sub, previousRecipients, 'event_update', {
          occurrenceStart: recurrenceScope && scope !== 'all'
            ? occurrenceStart ?? (scope === 'this' ? updated.start_at : null)
            : null,
          recurrenceScope,
        }).catch(() => undefined);
      }
      void broadcastEventUpdate(updated.calendar_id, { action: 'updated', event: updated });
      if (before && before.calendar_id !== updated.calendar_id) {
        void broadcastEventUpdate(before.calendar_id, { action: 'updated', event: updated });
      }
      return reply.send({ data: updated, error: null });
    } catch (err) {
      if (err instanceof ConflictError) {
        return reply.status(409).send({ data: null, error: { code: ErrorCodes.CONFLICT, message: err.message, details: err.conflictDetails } });
      }
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.delete<{ Params: { id: string }; Querystring: { scope?: string; occurrence_start?: string; version?: string } }>('/api/v1/events/:id', async (request, reply) => {
    const scope = request.query.scope ?? 'this';
    const occurrenceStart = request.query.occurrence_start;
    const version = request.query.version === undefined ? undefined : Number(request.query.version);
    if (version !== undefined && (!Number.isInteger(version) || version < 1)) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'version must be a positive integer' } });
    }
    try {
      const before = await service.getEvent(request.params.id, request.user.sub).catch(() => null);
      const previousRecipients = before ? (await eventRecipients(before)).keys() : [];
      const deletedEvent = await service.deleteEvent(request.params.id, request.user.sub, scope, occurrenceStart, version);
      if (deletedEvent) {
        const recurrenceScope = before
          ? recurrenceNotificationScope(before, deletedEvent, scope)
          : undefined;
        const removesSeries = !recurrenceScope || scope === 'all';
        if (removesSeries) {
          const unavailablePayload = recurrenceScope
            ? {
              recurrence_scope: recurrenceScope,
              ...(scope !== 'all'
                ? { occurrence_start: occurrenceStart ?? before?.start_at.toISOString() }
                : {}),
            }
            : {};
          for (const recipientId of previousRecipients) {
            await notifyEventUnavailable(deletedEvent.id, recipientId, request.user.sub, unavailablePayload)
              .catch(() => undefined);
          }
        } else {
          await notifyEventParticipants(deletedEvent, request.user.sub, 'event_update', {
            occurrenceStart: occurrenceStart ?? before?.start_at.toISOString(),
            recurrenceScope,
          }).catch(() => undefined);
        }
        void broadcastEventUpdate(deletedEvent.calendar_id, { action: 'deleted', event_id: request.params.id });
      }
      return reply.send({ data: { message: 'Event deleted' }, error: null });
    } catch (err) {
      if (err instanceof ConflictError) {
        return reply.status(409).send({ data: null, error: { code: ErrorCodes.CONFLICT, message: err.message, details: err.conflictDetails } });
      }
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.post<{ Params: { id: string }; Body: { from?: string | null; to?: string | null } }>(
    '/api/v1/events/:id/restore',
    async (request, reply) => {
      try {
        const body = request.body ?? {};
        const updated = await service.restoreOccurrences(
          request.params.id,
          request.user.sub,
          body.from ?? null,
          body.to ?? null,
        );
        void broadcastEventUpdate(updated.calendar_id, { action: 'updated', event: updated });
        return reply.send({ data: updated, error: null });
      } catch (err) {
        if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
        throw err;
      }
    },
  );

  fastify.post<{ Params: { id: string } }>('/api/v1/events/:id/duplicate', async (request, reply) => {
    try {
      const created = await service.duplicateEvent(request.params.id, request.user.sub);
      void broadcastEventUpdate(created.calendar_id, { action: 'created', event: created });
      return reply.status(201).send({ data: created, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.get<{ Params: { id: string } }>("/api/v1/events/:id/attendees", async (request, reply) => {
    try {
      const attendees = await service.listEventAttendees(request.params.id, request.user.sub);
      return reply.send({ data: attendees, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.post<{ Params: { id: string } }>("/api/v1/events/:id/attendees", async (request, reply) => {
    const parsed = AddAttendeeSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: "Validation failed", details: parsed.error.flatten() } });
    }
    try {
      const before = await service.getEvent(request.params.id, request.user.sub);
      const previousRecipients = (await eventRecipients(before)).keys();
      const attendee = await service.addEventAttendee(request.params.id, request.user.sub, parsed.data.user_id, parsed.data.is_optional);
      const event = await service.getEvent(request.params.id, request.user.sub);
      const [person] = await getDb()<{
        user_id: string | null;
      }[]>`SELECT user_id FROM persons WHERE id = ${attendee.user_id} AND deleted_at IS NULL`;
      if (person?.user_id) {
        await notifyEventParticipants(event, request.user.sub, 'new_event', { onlyUserIds: [person.user_id] })
          .catch(() => undefined);
      }
      await notifyEventAccessChange(event, request.user.sub, previousRecipients, 'event_update', {
        excludeUserIds: person?.user_id ? [person.user_id] : [],
      }).catch(() => undefined);
      return reply.status(201).send({ data: attendee, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.post<{ Params: { id: string } }>("/api/v1/events/:id/attendees/mutations", async (request, reply) => {
    const { id } = z.object({ id: z.string().uuid() }).parse(request.params);
    const body = EventAttendeeRosterReplaySchema.parse(request.body);
    try {
      const before = await service.getEvent(id, request.user.sub);
      const previousRecipients = (await eventRecipients(before)).keys();
      const attendees = await service.replayEventAttendeeRoster(id, request.user.sub, body);
      const event = await service.getEvent(id, request.user.sub);
      if (body.additions.length === 0 && body.removals.length === 0) {
        return reply.send({ data: attendees, error: null });
      }
      const addedPersonIds = body.additions.map((addition) => addition.user_id);
      const addedUsers = addedPersonIds.length > 0
        ? await getDb()<Array<{ user_id: string }>>`
            SELECT user_id FROM persons
            WHERE id = ANY(${addedPersonIds}::uuid[]) AND user_id IS NOT NULL AND deleted_at IS NULL
          `
        : [];
      await notifyEventParticipants(event, request.user.sub, 'new_event', {
        onlyUserIds: addedUsers.map((person) => person.user_id),
      }).catch(() => undefined);
      await notifyEventAccessChange(event, request.user.sub, previousRecipients, 'event_update', {
        excludeUserIds: addedUsers.map((person) => person.user_id),
      }).catch(() => undefined);
      void broadcastEventUpdate(event.calendar_id, null);
      return reply.send({ data: attendees, error: null });
    } catch (err) {
      if (err instanceof ConflictError) {
        return reply.status(409).send({
          data: null,
          error: {
            code: ErrorCodes.CONFLICT,
            message: err.message,
            details: err.conflictDetails,
          },
        });
      }
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({
          data: null,
          error: { code: err.code, message: err.message },
        });
      }
      throw err;
    }
  });

  fastify.delete<{ Params: { id: string; personId: string } }>("/api/v1/events/:id/attendees/:personId", async (request, reply) => {
    const { id, personId } = z.object({ id: z.string().uuid(), personId: z.string().uuid() }).parse(request.params);
    try {
      const before = await service.getEvent(id, request.user.sub);
      const previousRecipients = (await eventRecipients(before)).keys();
      const data = await service.removeEventAttendee(id, request.user.sub, personId);
      const event = await service.getEvent(id, request.user.sub);
      await notifyEventAccessChange(event, request.user.sub, previousRecipients, 'event_update')
        .catch(() => undefined);
      void broadcastEventUpdate(event.calendar_id, null);
      return reply.send({ data, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.patch<{ Params: { id: string } }>("/api/v1/events/:id/attendees/me", async (request, reply) => {
    const parsed = UpdateAttendeeResponseSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: "Validation failed", details: parsed.error.flatten() } });
    }
    try {
      const attendee = await service.updateOwnEventAttendance(request.params.id, request.user.sub, parsed.data.response_status);
      return reply.send({ data: attendee, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });
};
