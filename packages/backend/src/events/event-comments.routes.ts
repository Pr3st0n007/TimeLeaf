import type { FastifyPluginAsync } from 'fastify';
import {
  CreateEventCommentSchema,
  UpdateEventCommentSchema,
  ErrorCodes,
  AppError,
} from '@timeleaf/shared';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './event-comments.service.js';

const DEFAULT_LIMIT = 30;

export const eventCommentsRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.addHook('preHandler', authenticate);

  fastify.get<{
    Params: { id: string };
    Querystring: { cursor?: string; limit?: string };
  }>('/api/v1/events/:id/comments', async (request, reply) => {
    const cursor = request.query.cursor ?? null;
    const parsedLimit = request.query.limit ? Number.parseInt(request.query.limit, 10) : DEFAULT_LIMIT;
    const limit = Number.isFinite(parsedLimit) && parsedLimit > 0 ? parsedLimit : DEFAULT_LIMIT;
    try {
      const page = await service.listEventComments(request.params.id, request.user.sub, cursor, limit);
      return reply.send({ data: page, error: null });
    } catch (err) {
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      }
      throw err;
    }
  });

  fastify.post<{ Params: { id: string } }>('/api/v1/events/:id/comments', async (request, reply) => {
    const parsed = CreateEventCommentSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({
        data: null,
        error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() },
      });
    }
    try {
      const comment = await service.createEventComment(
        request.params.id,
        request.user.sub,
        parsed.data.body,
        parsed.data.client_request_id,
        request.log,
      );
      return reply.status(201).send({ data: comment, error: null });
    } catch (err) {
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      }
      throw err;
    }
  });

  fastify.patch<{ Params: { id: string; cid: string } }>(
    '/api/v1/events/:id/comments/:cid',
    async (request, reply) => {
      const parsed = UpdateEventCommentSchema.safeParse(request.body);
      if (!parsed.success) {
        return reply.status(400).send({
          data: null,
          error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() },
        });
      }
      try {
        const comment = await service.updateEventComment(
          request.params.id,
          request.params.cid,
          request.user.sub,
          parsed.data.body,
        );
        return reply.send({ data: comment, error: null });
      } catch (err) {
        if (err instanceof AppError) {
          return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
        }
        throw err;
      }
    },
  );

  fastify.delete<{ Params: { id: string; cid: string } }>(
    '/api/v1/events/:id/comments/:cid',
    async (request, reply) => {
      try {
        await service.deleteEventComment(request.params.id, request.params.cid, request.user.sub);
        return reply.send({ data: { message: 'Comment deleted' }, error: null });
      } catch (err) {
        if (err instanceof AppError) {
          return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
        }
        throw err;
      }
    },
  );
};
