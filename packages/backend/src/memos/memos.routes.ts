import type { FastifyPluginAsync } from 'fastify';
import { CreateMemoSchema, UpdateMemoSchema, ErrorCodes, AppError } from '@timeleaf/shared';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './memos.service.js';

export const memosRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.addHook('preHandler', authenticate);

  fastify.get<{ Params: { calendarId: string } }>(
    '/api/v1/calendars/:calendarId/memos',
    async (request, reply) => {
      try {
        const memos = await service.listMemos(request.params.calendarId, request.user.sub);
        return reply.send({ data: memos, error: null });
      } catch (err) {
        if (err instanceof AppError) {
          return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
        }
        throw err;
      }
    },
  );

  fastify.post<{ Params: { calendarId: string } }>(
    '/api/v1/calendars/:calendarId/memos',
    async (request, reply) => {
      const parsed = CreateMemoSchema.safeParse(request.body);
      if (!parsed.success) {
        return reply.status(400).send({
          data: null,
          error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() },
        });
      }
      try {
        const memo = await service.createMemo(request.params.calendarId, request.user.sub, parsed.data.body);
        return reply.status(201).send({ data: memo, error: null });
      } catch (err) {
        if (err instanceof AppError) {
          return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
        }
        throw err;
      }
    },
  );

  fastify.patch<{ Params: { id: string } }>('/api/v1/memos/:id', async (request, reply) => {
    const parsed = UpdateMemoSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({
        data: null,
        error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() },
      });
    }
    try {
      const memo = await service.updateMemo(request.params.id, request.user.sub, parsed.data.body);
      return reply.send({ data: memo, error: null });
    } catch (err) {
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      }
      throw err;
    }
  });

  fastify.delete<{ Params: { id: string } }>('/api/v1/memos/:id', async (request, reply) => {
    try {
      await service.deleteMemo(request.params.id, request.user.sub);
      return reply.status(204).send();
    } catch (err) {
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      }
      throw err;
    }
  });
};
