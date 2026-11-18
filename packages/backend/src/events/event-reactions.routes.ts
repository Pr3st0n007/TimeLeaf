import type { FastifyPluginAsync } from 'fastify';
import { ReactionAddSchema, ErrorCodes, AppError } from '@timeleaf/shared';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './event-reactions.service.js';
import { z } from 'zod';

export const eventReactionsRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.addHook('preHandler', authenticate);

  const paramsSchema = z.object({ id: z.string().uuid(), commentId: z.string().uuid().optional(), emoji: z.string().min(1).max(16).optional() });
  for (const path of ['/api/v1/events/:id/reactions/:emoji/people', '/api/v1/events/:id/comments/:commentId/reactions/:emoji/people']) {
    fastify.get(path, async (request, reply) => {
      const params = paramsSchema.extend({ emoji: z.string().min(1).max(16) }).parse(request.params);
      const query = z.object({ cursor: z.string().uuid().optional() }).parse(request.query);
      const data = await service.listReactionPeople(params.id, params.commentId ?? null, request.user.sub, params.emoji, query.cursor ?? null);
      return reply.send({ data, error: null });
    });
  }
  fastify.get('/api/v1/events/:id/comments/:commentId/reactions', async (request, reply) => {
    const params = paramsSchema.required({ commentId: true }).parse(request.params);
    const data = await service.listCommentReactions(params.id, params.commentId, request.user.sub);
    return reply.send({ data, error: null });
  });
  fastify.post('/api/v1/events/:id/comments/:commentId/reactions', async (request, reply) => {
    const params = paramsSchema.required({ commentId: true }).parse(request.params);
    const body = ReactionAddSchema.parse(request.body);
    const data = await service.changeCommentReaction(
      params.id,
      params.commentId,
      request.user.sub,
      body.emoji,
      true,
      request.log,
    );
    return reply.status(201).send({ data, error: null });
  });
  fastify.delete('/api/v1/events/:id/comments/:commentId/reactions/:emoji', async (request, reply) => {
    const params = paramsSchema.required({ commentId: true, emoji: true }).parse(request.params);
    const data = await service.changeCommentReaction(
      params.id,
      params.commentId,
      request.user.sub,
      params.emoji,
      false,
      request.log,
    );
    return reply.send({ data, error: null });
  });

  fastify.get<{ Params: { id: string } }>('/api/v1/events/:id/reactions', async (request, reply) => {
    try {
      const aggregate = await service.listReactions(request.params.id, request.user.sub);
      return reply.send({ data: aggregate, error: null });
    } catch (err) {
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      }
      throw err;
    }
  });

  fastify.post<{ Params: { id: string } }>('/api/v1/events/:id/reactions', async (request, reply) => {
    const parsed = ReactionAddSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({
        data: null,
        error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() },
      });
    }
    try {
      const aggregate = await service.addReaction(
        request.params.id,
        request.user.sub,
        parsed.data.emoji,
        request.log,
      );
      return reply.status(201).send({ data: aggregate, error: null });
    } catch (err) {
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      }
      throw err;
    }
  });

  fastify.delete<{ Params: { id: string; emoji: string } }>(
    '/api/v1/events/:id/reactions/:emoji',
    async (request, reply) => {
      const emoji = decodeURIComponent(request.params.emoji);
      if (emoji.length < 1 || emoji.length > 16) {
        return reply.status(400).send({
          data: null,
          error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Invalid emoji' },
        });
      }
      try {
        const aggregate = await service.removeReaction(request.params.id, request.user.sub, emoji);
        return reply.send({ data: aggregate, error: null });
      } catch (err) {
        if (err instanceof AppError) {
          return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
        }
        throw err;
      }
    },
  );
};
