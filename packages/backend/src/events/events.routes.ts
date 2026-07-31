import type { FastifyPluginAsync } from 'fastify';
import { CreateEventSchema, UpdateEventSchema, AddAttendeeSchema, UpdateAttendeeResponseSchema, ErrorCodes } from '@timeleaf/shared';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './events.service.js';
import { AppError, ConflictError } from '@timeleaf/shared';
import { broadcastToUser } from '../sync/sse.js';
import { listCalendarMembers } from '../calendars/calendars.repo.js';

async function broadcastEventUpdate(calendarId: string, payload: unknown) {
  try {
    const members = await listCalendarMembers(calendarId);
    for (const m of members) {
      if (m.accepted_at) {
        broadcastToUser(m.user_id, { type: 'calendar_event_updated', payload });
      }
    }
  } catch {
    // broadcast failure must not crash the request
  }
}

export const eventsRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.addHook('preHandler', authenticate);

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

  fastify.delete<{ Params: { id: string }; Querystring: { scope?: string; occurrence_start?: string } }>('/api/v1/events/:id', async (request, reply) => {
    const scope = request.query.scope ?? 'this';
    const occurrenceStart = request.query.occurrence_start;
    try {
      const deletedEvent = await service.deleteEvent(request.params.id, request.user.sub, scope, occurrenceStart);
      if (deletedEvent) void broadcastEventUpdate(deletedEvent.calendar_id, { action: 'deleted', event_id: request.params.id });
      return reply.send({ data: { message: 'Event deleted' }, error: null });
    } catch (err) {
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
      const attendee = await service.addEventAttendee(request.params.id, request.user.sub, parsed.data.user_id);
      return reply.status(201).send({ data: attendee, error: null });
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
