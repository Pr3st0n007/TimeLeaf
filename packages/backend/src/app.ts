import Fastify from 'fastify';
import cookie from '@fastify/cookie';
import rateLimit from '@fastify/rate-limit';
import { corsPlugin } from './plugins/cors.js';
import { healthPlugin } from './plugins/health.js';
import { authRoutes } from './auth/auth.routes.js';
import { calendarsRoutes } from './calendars/calendars.routes.js';
import { eventsRoutes } from './events/events.routes.js';
import { tasksRoutes } from './tasks/tasks.routes.js';
import { notificationsRoutes } from './notifications/notifications.routes.js';
import { syncRoutes } from './sync/sync.routes.js';
import { config } from './config.js';

export async function buildApp() {
  const fastify = Fastify({
    logger: {
      level: config.NODE_ENV === 'test' ? 'silent' : 'info',
    },
  });

  await fastify.register(cookie);
  await fastify.register(corsPlugin);
  await fastify.register(rateLimit, {
    max: 100,
    timeWindow: '1 minute',
    keyGenerator: (req) => req.ip,
  });
  await fastify.register(healthPlugin);
  await fastify.register(authRoutes);
  await fastify.register(calendarsRoutes);
  await fastify.register(eventsRoutes);
  await fastify.register(tasksRoutes);
  await fastify.register(notificationsRoutes);
  await fastify.register(syncRoutes);

  fastify.setErrorHandler((error, _request, reply) => {
    fastify.log.error(error);
    reply.status(500).send({
      data: null,
      error: { code: 'INTERNAL_ERROR', message: 'An unexpected error occurred' },
    });
  });

  return fastify;
}
