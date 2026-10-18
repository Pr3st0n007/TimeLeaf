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
import { memoInteractionsRoutes } from './memos/memo-interactions.routes.js';
import { tasksRoutes } from './tasks/tasks.routes.js';
import { notificationsRoutes } from './notifications/notifications.routes.js';
import { calendarRemindersRoutes } from './notifications/calendar-reminders.routes.js';
import { pushDevicesRoutes } from './notifications/push-devices.routes.js';
import { syncRoutes } from './sync/sync.routes.js';
import { usersRoutes } from './users/users.routes.js';
import { setupRoutes } from './setup/setup.routes.js';
import { adminRoutes } from './admin/admin.routes.js';
import { config } from './config.js';
import { peopleRoutes } from './people/people.routes.js';
import { AppError } from '@timeleaf/shared';
import { ZodError } from 'zod';

export async function buildApp() {
  const fastify = Fastify({
    logger: {
      level: config.NODE_ENV === 'test' ? 'silent' : 'info',
      serializers: {
        // SSE clients pass the access token as ?token=; never write it to logs.
        req(request) {
          return {
            method: request.method,
            url: request.url.replace(/([?&]token=)[^&]*/gi, '$1[REDACTED]'),
            hostname: request.hostname,
            remoteAddress: request.ip,
          };
        },
      },
    },
  });

  fastify.setErrorHandler((error, _request, reply) => {
    if (error instanceof AppError) {
      return reply.status(error.statusCode).send({ data: null, error: { code: error.code, message: error.message } });
    }
    if (error instanceof ZodError || (error instanceof Error && error.name === 'ZodError')) {
      return reply.status(400).send({ data: null, error: { code: 'VALIDATION_ERROR', message: 'Validation failed' } });
    }
    fastify.log.error(error);
    return reply.status(500).send({ data: null, error: { code: 'INTERNAL_ERROR', message: 'An unexpected error occurred' } });
  });

  await fastify.register(cookie);
  await fastify.register(multipart, {
    limits: {
      fileSize: config.ATTACHMENTS_MAX_FILE_SIZE,
      files: 1,
    },
  });
  await configureCors(fastify);
  await fastify.register(rateLimit, {
    global: false,
  });
  await fastify.register(healthPlugin);
  await fastify.register(setupRoutes);
  await fastify.register(authRoutes);
  await fastify.register(adminRoutes);
  await fastify.register(calendarsRoutes);
  await fastify.register(peopleRoutes);
  await fastify.register(eventsRoutes);
  await fastify.register(eventCommentsRoutes);
  await fastify.register(eventReactionsRoutes);
  await fastify.register(attachmentsRoutes);
  await fastify.register(memosRoutes);
  await fastify.register(memoInteractionsRoutes);
  await fastify.register(tasksRoutes);
  await fastify.register(notificationsRoutes);
  await fastify.register(calendarRemindersRoutes);
  await fastify.register(pushDevicesRoutes);
  await fastify.register(syncRoutes);
  await fastify.register(usersRoutes);

  return fastify;
}
