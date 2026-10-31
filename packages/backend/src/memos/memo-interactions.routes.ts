import type { FastifyPluginAsync } from 'fastify';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './memo-interactions.service.js';

export const memoInteractionsRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.addHook('preHandler', authenticate);

  fastify.get<{
    Params: { id: string };
    Querystring: { cursor?: string; limit?: string };
  }>('/api/v1/memos/:id/comments', async (request) => {
    const parsedLimit = request.query.limit ? Number.parseInt(request.query.limit, 10) : service._internals.DEFAULT_LIMIT;
    const page = await service.listComments(
      request.params.id,
      request.user.sub,
      request.query.cursor ?? null,
      Number.isFinite(parsedLimit) && parsedLimit > 0 ? parsedLimit : service._internals.DEFAULT_LIMIT,
    );
    return { data: page, error: null };
  });

  fastify.post<{ Params: { id: string } }>('/api/v1/memos/:id/comments', async (request, reply) => {
    const comment = await service.createComment(request.params.id, request.user.sub, request.body);
    return reply.status(201).send({ data: comment, error: null });
  });

  fastify.patch<{ Params: { id: string; cid: string } }>(
    '/api/v1/memos/:id/comments/:cid',
    async (request) => ({
      data: await service.updateComment(request.params.id, request.params.cid, request.user.sub, request.body),
      error: null,
    }),
  );

  fastify.delete<{ Params: { id: string; cid: string } }>(
    '/api/v1/memos/:id/comments/:cid',
    async (request, reply) => {
      await service.deleteComment(request.params.id, request.params.cid, request.user.sub);
      return reply.status(204).send();
    },
  );

  fastify.get<{ Params: { id: string } }>('/api/v1/memos/:id/reactions', async (request) => ({
    data: await service.listReactions(request.params.id, request.user.sub),
    error: null,
  }));

  fastify.post<{ Params: { id: string } }>('/api/v1/memos/:id/reactions', async (request) => ({
    data: await service.addReaction(request.params.id, request.user.sub, request.body),
    error: null,
  }));

  fastify.delete<{ Params: { id: string; emoji: string } }>(
    '/api/v1/memos/:id/reactions/:emoji',
    async (request) => ({
      data: await service.removeReaction(
        request.params.id,
        request.user.sub,
        decodeURIComponent(request.params.emoji),
      ),
      error: null,
    }),
  );
};
