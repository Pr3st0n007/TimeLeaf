import type { FastifyPluginAsync } from 'fastify';
import { authenticate } from '../middleware/authenticate.js';
import { addConnection, removeConnection } from './sse.js';
import { getDb } from '../db/index.js';
import { ErrorCodes } from '@timeleaf/shared';

export const syncRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.get('/api/v1/sync/stream', { preHandler: [authenticate] }, async (request, reply) => {
    reply.raw.setHeader('Content-Type', 'text/event-stream');
    reply.raw.setHeader('Cache-Control', 'no-cache');
    reply.raw.setHeader('Connection', 'keep-alive');
    reply.raw.setHeader('X-Accel-Buffering', 'no');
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

    const [events, tasks, notifications] = await Promise.all([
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

    return reply.send({ data: { events, tasks, notifications }, error: null });
  });
};
