import Fastify from 'fastify';
import cookie from '@fastify/cookie';
import multipart from '@fastify/multipart';
import rateLimit from '@fastify/rate-limit';
import { configureCors } from './plugins/cors.js';
import { healthPlugin } from './plugins/health.js';
import { authRoutes } from './auth/auth.routes.js';
import { calendarsRoutes } from './calendars/calendars.routes.js';
import { eventsRoutes } from './events/events.routes.js';
import { eventCommentsRoutes } from './events/event-comments.routes.js';
import { eventReactionsRoutes } from './events/event-reactions.routes.js';
import { attachmentsRoutes } from './attachments/attachments.routes.js';
import { memosRoutes } from './memos/memos.routes.js';
import { tasksRoutes } from './tasks/tasks.routes.js';
import { notificationsRoutes } from './notifications/notifications.routes.js';
import { pushDevicesRoutes } from './notifications/push-devices.routes.js';
import { syncRoutes } from './sync/sync.routes.js';
import { usersRoutes } from './users/users.routes.js';
import { setupRoutes } from './setup/setup.routes.js';
import { adminRoutes } from './admin/admin.routes.js';
import { config } from './config.js';

export async function buildApp() {
  const fastify = Fastify({
    logger: {
      level: config.NODE_ENV === 'test' ? 'silent' : 'info',
    },
  });

  await fastify.register(cookie);
  await fastify.register(multipart, {
    limits: {
      fileSize: config.ATTACHMENTS_MAX_FILE_SIZE,
      files: 1,
    },
  });
  await configureCors(fastify);
  // Global rate limit — tighter in production, relaxed in development/test to avoid
  // blocking iterative local and integration-test flows.
  await fastify.register(rateLimit, {
    max: config.NODE_ENV === 'production' ? 100 : 1000,
    timeWindow: '1 minute',
    keyGenerator: (req) => req.ip,
  });
  await fastify.register(healthPlugin);
  await fastify.register(setupRoutes);
  await fastify.register(authRoutes);
  await fastify.register(adminRoutes);
  await fastify.register(calendarsRoutes);
  await fastify.register(eventsRoutes);
  await fastify.register(eventCommentsRoutes);
  await fastify.register(eventReactionsRoutes);
  await fastify.register(attachmentsRoutes);
  await fastify.register(memosRoutes);
  await fastify.register(tasksRoutes);
  await fastify.register(notificationsRoutes);
  await fastify.register(pushDevicesRoutes);
  await fastify.register(syncRoutes);
  await fastify.register(usersRoutes);

  fastify.setErrorHandler((error, _request, reply) => {
    fastify.log.error(error);
    reply.status(500).send({
      data: null,
      error: { code: 'INTERNAL_ERROR', message: 'An unexpected error occurred' },
    });
  });

  return fastify;
}
