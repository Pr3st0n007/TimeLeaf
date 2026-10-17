import type { FastifyPluginAsync } from 'fastify';
import { UpdateUserSchema, ErrorCodes } from '@timeleaf/shared';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './users.service.js';
import { AppError } from '@timeleaf/shared';

export const usersRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.addHook('preHandler', authenticate);

  // GET /api/v1/users/me
  fastify.get('/api/v1/users/me', async (request, reply) => {
    const user = await service.getMe(request.user.sub);
    return reply.send({ data: user, error: null });
  });

  // PATCH /api/v1/users/me
  fastify.patch('/api/v1/users/me', async (request, reply) => {
    const parsed = UpdateUserSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(422).send({
        data: null,
        error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() },
      });
    }
    try {
      const user = await service.updateMe(request.user.sub, parsed.data);
      return reply.send({ data: user, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  // GET /api/v1/users/search?query=...
  fastify.get<{ Querystring: { query?: string } }>('/api/v1/users/search', async (request, reply) => {
    try {
      const users = await service.searchUsers(request.user.sub, request.query.query ?? '');
      return reply.send({ data: { items: users }, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });
};
