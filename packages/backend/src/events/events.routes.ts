import type { FastifyPluginAsync } from 'fastify';
import { CreateEventSchema, UpdateEventSchema, AddAttendeeSchema, UpdateAttendeeResponseSchema, UpdateEventAttendeeSchema, ErrorCodes } from '@timeleaf/shared';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './events.service.js';
import { AppError, ConflictError } from '@timeleaf/shared';
import { broadcastToUser } from '../sync/sse.js';
import { PeopleEventsQuerySchema, EventPermissionSchema } from '@timeleaf/shared';
import { z } from 'zod';
import { getDb } from '../db/index.js';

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
    const data = await service.setEventPermission(id, request.user.sub, body.person_id, body.visibility, body.can_edit);
    const event = await service.getEvent(id, request.user.sub);
    void broadcastEventUpdate(event.calendar_id, null);
    return { data, error: null };
  });
  fastify.put('/api/v1/events/:id/private-note', async (request) => {
    const { id } = z.object({ id: z.string().uuid() }).parse(request.params);
    const body = z.object({ private_note: z.string().max(4000) }).strict().parse(request.body);
    return { data: await service.setEventPrivateNote(id, request.user.sub, body.private_note), error: null };
  });
  fastify.patch('/api/v1/events/:id/attendees/:personId', async (request) => {
    const { id, personId } = z.object({ id: z.string().uuid(), personId: z.string().uuid() }).parse(request.params);
    const body = UpdateEventAttendeeSchema.parse(request.body);
    let data;
    if (body.response_status !== undefined) {
      data = personId === request.user.sub
        ? await service.updateOwnEventAttendance(id, request.user.sub, body.response_status)
        : await service.updateManagedAttendance(id, request.user.sub, personId, body.response_status);
    }
    if (body.is_optional !== undefined) {
      data = await service.setEventAttendeeOptional(id, request.user.sub, personId, body.is_optional);
    }
    const event = await service.getEvent(id, request.user.sub);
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
    const { version, ...rest } = parsed.data;
    const scope = request.query.scope ?? 'this';
    const occurrenceStart = request.query.occurrence_start;
    try {
      // Capture the source calendar id BEFORE the update so that, if the user
      // moved the event to a different calendar, both the source and target
      // calendar subscribers receive a sync event (the source needs to drop
      // the event from its visible range).
      const before = await service.getEvent(request.params.id, request.user.sub).catch(() => null);
      const updated = await service.updateEvent(request.params.id, request.user.sub, version, rest, scope, occurrenceStart);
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
      const deletedEvent = await service.deleteEvent(request.params.id, request.user.sub, scope, occurrenceStart, version);
      if (deletedEvent) void broadcastEventUpdate(deletedEvent.calendar_id, { action: 'deleted', event_id: request.params.id });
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
      const attendee = await service.addEventAttendee(request.params.id, request.user.sub, parsed.data.user_id, parsed.data.is_optional);
      return reply.status(201).send({ data: attendee, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.delete<{ Params: { id: string; personId: string } }>("/api/v1/events/:id/attendees/:personId", async (request, reply) => {
    const { id, personId } = z.object({ id: z.string().uuid(), personId: z.string().uuid() }).parse(request.params);
    try {
      const data = await service.removeEventAttendee(id, request.user.sub, personId);
      const event = await service.getEvent(id, request.user.sub);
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
