import type { FastifyPluginAsync } from 'fastify';
import { UpdateUserSchema, ErrorCodes } from '@timeleaf/shared';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './users.service.js';
import { AppError } from '@timeleaf/shared';

function sendAppError(reply: import('fastify').FastifyReply, err: unknown) {
  if (err instanceof AppError) {
    return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
  }
  throw err;
}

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
      return sendAppError(reply, err);
    }
  });

  // PUT /api/v1/users/me/avatar
  fastify.put('/api/v1/users/me/avatar', async (request, reply) => {
    if (!request.isMultipart()) {
      return reply.status(400).send({
        data: null,
        error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Request must be multipart/form-data' },
      });
    }

    try {
      const file = await request.file({ limits: { fileSize: service.MAX_AVATAR_BYTES, files: 1 } });
      if (!file) {
        return reply.status(400).send({
          data: null,
          error: { code: ErrorCodes.VALIDATION_ERROR, message: 'No avatar image provided' },
        });
      }
      const avatarUrl = await service.uploadAvatar(request.user.sub, file.mimetype, file.file);
      return reply.send({ data: { avatar_url: avatarUrl }, error: null });
    } catch (err) {
      const code = (err as { code?: string }).code;
      if (code === 'FST_REQ_FILE_TOO_LARGE') {
        return reply.status(413).send({
          data: null,
          error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Avatar exceeds the maximum allowed size' },
        });
      }
      return sendAppError(reply, err);
    }
  });

  // GET /api/v1/users/:userId/avatar
  fastify.get<{ Params: { userId: string } }>('/api/v1/users/:userId/avatar', async (request, reply) => {
    try {
      const avatar = await service.getAvatar(request.user.sub, request.params.userId);
      return reply
        .header('Content-Type', 'image/jpeg')
        .header('Content-Length', String(avatar.length))
        .header('X-Content-Type-Options', 'nosniff')
        .header('Cache-Control', 'private, no-store')
        .send(avatar);
    } catch (err) {
      return sendAppError(reply, err);
    }
  });

  // GET /api/v1/users/search?query=...
  fastify.get<{ Querystring: { query?: string } }>('/api/v1/users/search', async (request, reply) => {
    try {
      const users = await service.searchUsers(request.user.sub, request.query.query ?? '');
      return reply.send({ data: { items: users }, error: null });
    } catch (err) {
      return sendAppError(reply, err);
    }
  });
};
