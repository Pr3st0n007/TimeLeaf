import type { FastifyPluginAsync } from 'fastify';
import { ReactionAddSchema, ErrorCodes, AppError } from '@timeleaf/shared';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './event-reactions.service.js';

export const eventReactionsRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.addHook('preHandler', authenticate);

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
      const aggregate = await service.addReaction(request.params.id, request.user.sub, parsed.data.emoji);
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
