import type { FastifyPluginAsync, FastifyReply, FastifyRequest } from 'fastify';
import { authenticate, authenticateSse } from '../middleware/authenticate.js';
import { addConnection, removeConnection } from './sse.js';
import { getDb } from '../db/index.js';
import { ErrorCodes } from '@timeleaf/shared';
import { config } from '../config.js';

function applySseCorsHeaders(request: FastifyRequest, reply: FastifyReply): void {
  const originHeader = request.headers.origin;
  if (!originHeader) {
    return;
  }

  const allowedOrigins = config.CORS_ORIGINS.split(',').map((origin) => origin.trim());
  const isAllowed = config.NODE_ENV === 'development' || allowedOrigins.includes(originHeader);
  if (!isAllowed) {
    return;
  }

  // For SSE responses, set headers directly on the stream response path.
  reply.raw.setHeader('Access-Control-Allow-Origin', originHeader);
  reply.raw.setHeader('Access-Control-Allow-Credentials', 'true');
  reply.raw.setHeader('Vary', 'Origin');
}

export const syncRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.get('/api/v1/sync/stream', { preHandler: [authenticateSse] }, async (request, reply) => {
    applySseCorsHeaders(request, reply);
    reply.raw.setHeader('Content-Type', 'text/event-stream');
    // no-transform keeps proxies (incl. Next.js compression) from gzip-buffering the stream
    reply.raw.setHeader('Cache-Control', 'no-cache, no-transform');
    reply.raw.setHeader('Connection', 'keep-alive');
    reply.raw.setHeader('X-Accel-Buffering', 'no');
    reply.raw.flushHeaders();
    reply.raw.write('data: {"type":"connected"}\n\n');

    const userId = request.user.sub;
    addConnection(userId, reply);

    const keepAlive = setInterval(() => {
      reply.raw.write(': keepalive\n\n');
    }, 30000);

    request.raw.on('close', () => {
      clearInterval(keepAlive);
      removeConnection(userId, reply);
    });

    await new Promise<void>((resolve) => {
      request.raw.on('close', resolve);
    });
  });

  fastify.get<{ Querystring: { updated_after?: string } }>('/api/v1/sync/changes', { preHandler: [authenticate] }, async (request, reply) => {
    const { updated_after } = request.query;
    if (!updated_after) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'updated_after is required' } });
    }
    const sql = getDb();
    const userId = request.user.sub;
    const since = new Date(updated_after);

    const [calendars, events, tasks, notifications] = await Promise.all([
      sql`
        SELECT c.* FROM calendars c
        JOIN calendar_members cm ON cm.calendar_id = c.id AND cm.user_id = ${userId}
        WHERE c.updated_at > ${since} AND cm.accepted_at IS NOT NULL
      `,
      sql`
        SELECT e.* FROM events e
        JOIN calendar_members cm ON cm.calendar_id = e.calendar_id AND cm.user_id = ${userId}
        WHERE e.updated_at > ${since} AND cm.accepted_at IS NOT NULL
      `,
      sql`
        SELECT t.* FROM tasks t
        LEFT JOIN calendar_members cm ON cm.calendar_id = t.calendar_id AND cm.user_id = ${userId}
        WHERE t.updated_at > ${since} AND (t.created_by = ${userId} OR t.assigned_to = ${userId} OR cm.accepted_at IS NOT NULL)
      `,
      sql`SELECT * FROM notifications WHERE user_id = ${userId} AND updated_at > ${since}`,
    ]);

    return reply.send({ data: { calendars, events, tasks, notifications }, error: null });
  });
};
