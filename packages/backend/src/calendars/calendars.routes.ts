import type { FastifyPluginAsync } from 'fastify';
import { CreateCalendarSchema, UpdateCalendarSchema, InviteUserSchema, RespondToInviteSchema, ErrorCodes } from '@timeleaf/shared';
import { authenticate } from '../middleware/authenticate.js';
import { authorizeCalendarOwner } from '../middleware/authorize.js';
import * as service from './calendars.service.js';
import { AppError } from '@timeleaf/shared';

export const calendarsRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.addHook('preHandler', authenticate);

  fastify.get('/api/v1/calendars', async (request, reply) => {
    const data = await service.listCalendars(request.user.sub);
    return reply.send({ data, error: null });
  });

  fastify.post('/api/v1/calendars', async (request, reply) => {
    const parsed = CreateCalendarSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    try {
      const calendar = await service.createCalendar(request.user.sub, parsed.data);
      return reply.status(201).send({ data: calendar, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.get<{ Params: { id: string } }>('/api/v1/calendars/:id', async (request, reply) => {
    try {
      const calendar = await service.getCalendar(request.params.id, request.user.sub);
      return reply.send({ data: calendar, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.patch<{ Params: { id: string } }>('/api/v1/calendars/:id', {
    preHandler: [authorizeCalendarOwner],
  }, async (request, reply) => {
    const parsed = UpdateCalendarSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    try {
      const updated = await service.updateCalendar(request.params.id, parsed.data);
      return reply.send({ data: updated, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.delete<{ Params: { id: string } }>('/api/v1/calendars/:id', {
    preHandler: [authorizeCalendarOwner],
  }, async (request, reply) => {
    await service.deleteCalendar(request.params.id);
    return reply.send({ data: { message: 'Calendar deleted' }, error: null });
  });

  fastify.post<{ Params: { id: string } }>('/api/v1/calendars/:id/invites', {
    preHandler: [authorizeCalendarOwner],
  }, async (request, reply) => {
    const parsed = InviteUserSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    try {
      const member = await service.inviteUser(request.params.id, parsed.data.email);
      return reply.status(201).send({ data: member, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.patch<{ Params: { id: string; inviteId: string } }>('/api/v1/calendars/:id/invites/:inviteId', async (request, reply) => {
    const parsed = RespondToInviteSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    try {
      const result = await service.respondToInvite(request.params.id, request.params.inviteId, request.user.sub, parsed.data.action);
      return reply.send({ data: result, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });
};
