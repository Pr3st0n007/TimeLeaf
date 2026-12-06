import type { FastifyPluginAsync } from 'fastify';
import {
  AppError,
  ConflictError,
  CreateMemoSchema,
  DeleteMemoQuerySchema,
  ErrorCodes,
  UpdateMemoSchema,
} from '@timeleaf/shared';
import type { FastifyReply } from 'fastify';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './memos.service.js';

function sendAppError(reply: FastifyReply, err: unknown) {
  if (err instanceof ConflictError) {
    return reply.status(409).send({
      data: null,
      error: { code: ErrorCodes.CONFLICT, message: err.message, details: err.conflictDetails },
    });
  }
  if (err instanceof AppError) {
    return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
  }
  throw err;
}

export const memosRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.addHook('preHandler', authenticate);

  fastify.get<{ Params: { calendarId: string } }>(
    '/api/v1/calendars/:calendarId/memos',
    async (request, reply) => {
      try {
        const memos = await service.listMemos(request.params.calendarId, request.user.sub);
        return reply.send({ data: memos, error: null });
      } catch (err) {
        return sendAppError(reply, err);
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
        const memo = await service.createMemo(
          request.params.calendarId,
          request.user.sub,
          parsed.data.body,
          parsed.data.client_request_id,
        );
        return reply.status(201).send({ data: memo, error: null });
      } catch (err) {
        return sendAppError(reply, err);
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
      const memo = await service.updateMemo(request.params.id, request.user.sub, parsed.data.body, parsed.data.version);
      return reply.send({ data: memo, error: null });
    } catch (err) {
      return sendAppError(reply, err);
    }
  });

  fastify.delete<{ Params: { id: string } }>('/api/v1/memos/:id', async (request, reply) => {
    const query = DeleteMemoQuerySchema.safeParse(request.query);
    if (!query.success) {
      return reply.status(400).send({
        data: null,
        error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: query.error.flatten() },
      });
    }
    try {
      await service.deleteMemo(request.params.id, request.user.sub, query.data.version);
      return reply.status(204).send();
    } catch (err) {
      return sendAppError(reply, err);
    }
  });
};
