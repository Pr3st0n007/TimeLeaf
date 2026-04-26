import type { FastifyPluginAsync } from 'fastify';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './notifications.service.js';
import { AppError, ErrorCodes } from '@timeleaf/shared';
import * as repo from './notifications.repo.js';

export const notificationsRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.addHook('preHandler', authenticate);

  fastify.get('/api/v1/notifications', async (request, reply) => {
    const notifications = await service.listNotifications(request.user.sub);
    return reply.send({ data: notifications, error: null });
  });

  fastify.patch<{ Params: { id: string } }>('/api/v1/notifications/:id/read', async (request, reply) => {
    try {
      const notification = await service.markRead(request.params.id, request.user.sub);
      return reply.send({ data: notification, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.post('/api/v1/notifications/read-all', async (request, reply) => {
    await repo.markAllNotificationsRead(request.user.sub);
    return reply.send({ data: { success: true }, error: null });
  });

  fastify.get('/api/v1/notifications/unread-count', async (request, reply) => {
    const count = await repo.countUnreadNotifications(request.user.sub);
    return reply.send({ data: { count }, error: null });
  });
};
