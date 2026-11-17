import type { FastifyPluginAsync } from 'fastify';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './notifications.service.js';
import { AppError } from '@timeleaf/shared';
import * as repo from './notifications.repo.js';
import { NotificationPageQuerySchema, NotificationPreferencesSchema } from '@timeleaf/shared';

export const notificationsRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.addHook('preHandler', authenticate);

  fastify.get('/api/v1/notifications', async (request, reply) => {
    const query = NotificationPageQuerySchema.parse(request.query);
    try {
      const page = await service.listNotificationPage(request.user.sub, query.cursor, query.limit);
      return reply.send({ data: page, error: null });
    } catch (err) {
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      }
      throw err;
    }
  });

  fastify.get('/api/v1/notifications/preferences', async (request, reply) => {
    const preferences = await service.pushPreferences(request.user.sub);
    return reply.send({ data: preferences, error: null });
  });

  fastify.put('/api/v1/notifications/preferences', async (request, reply) => {
    const parsed = NotificationPreferencesSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({
        data: null,
        error: { code: 'VALIDATION_ERROR', message: 'Validation failed', details: parsed.error.flatten() },
      });
    }
    const preferences = await service.savePushPreferences(request.user.sub, parsed.data.push);
    return reply.send({ data: preferences, error: null });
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
