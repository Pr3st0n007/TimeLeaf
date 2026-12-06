import type { FastifyPluginAsync, FastifyReply, FastifyRequest } from 'fastify';
import { authenticate, authenticateSse } from '../middleware/authenticate.js';
import { addConnection, removeConnection } from './sse.js';
import { getDb } from '../db/index.js';
import { ErrorCodes, OfflineCollaborationSnapshotRequestSchema } from '@timeleaf/shared';
import { config } from '../config.js';
import { getOfflineCollaborationSnapshot, projectEvents } from '../events/events.service.js';
import type { DbEvent } from '../events/events.repo.js';
import { projectNotifications } from '../notifications/notifications.service.js';
import type { DbNotification } from '../notifications/notifications.repo.js';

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
  fastify.post('/api/v1/sync/offline-cache', { preHandler: [authenticate] }, async (request) => {
    const body = OfflineCollaborationSnapshotRequestSchema.parse(request.body);
    return {
      data: await getOfflineCollaborationSnapshot(
        request.user.sub,
        body.event_ids,
        body.include_metadata,
      ),
      error: null,
    };
  });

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

  fastify.get<{ Querystring: { updated_after?: string; event_snapshot?: string } }>('/api/v1/sync/changes', { preHandler: [authenticate] }, async (request, reply) => {
    const { updated_after } = request.query;
    if (!updated_after) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'updated_after is required' } });
    }
    const sql = getDb();
    const userId = request.user.sub;
    const since = new Date(updated_after);
    if (Number.isNaN(since.getTime())) return reply.code(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Invalid updated_after' } });
    const eventSnapshot = request.query.event_snapshot === 'true';
    const eventSince = eventSnapshot ? new Date(0) : since;

    const [calendars, events, tasks, notifications] = await Promise.all([
      sql`
        SELECT c.* FROM calendars c
        LEFT JOIN calendar_members cm ON cm.calendar_id = c.id AND cm.user_id = ${userId} AND cm.accepted_at IS NOT NULL
        LEFT JOIN group_members gm ON gm.group_id = c.group_id AND gm.person_id = ${userId} AND gm.accepted_at IS NOT NULL
        LEFT JOIN person_managers pm ON pm.person_id = c.owner_id AND pm.manager_id = ${userId}
        WHERE c.updated_at > ${since}
          AND (cm.id IS NOT NULL OR gm.id IS NOT NULL OR pm.person_id IS NOT NULL OR c.owner_id = ${userId})
          AND NOT EXISTS (SELECT 1 FROM calendar_access_revocations car WHERE car.calendar_id = c.id AND car.user_id = ${userId})
      `,
      sql<DbEvent[]>`
        SELECT e.* FROM events e
        JOIN calendars c ON c.id = e.calendar_id
        WHERE e.updated_at > ${eventSince} AND (
          e.created_by = ${userId} OR c.owner_id = ${userId}
          OR EXISTS (SELECT 1 FROM calendar_members cm WHERE cm.calendar_id = c.id AND cm.user_id = ${userId} AND cm.accepted_at IS NOT NULL)
          OR EXISTS (SELECT 1 FROM group_members gm WHERE gm.group_id = c.group_id AND gm.person_id = ${userId} AND gm.accepted_at IS NOT NULL)
          OR EXISTS (SELECT 1 FROM event_attendees ea WHERE ea.event_id = COALESCE(e.parent_event_id, e.id) AND ea.user_id = ${userId})
          OR EXISTS (SELECT 1 FROM person_shares ps WHERE ps.recipient_id = ${userId})
          OR EXISTS (SELECT 1 FROM person_managers pm WHERE pm.manager_id = ${userId})
        ) AND NOT EXISTS (
          SELECT 1 FROM calendar_access_revocations car WHERE car.calendar_id = c.id AND car.user_id = ${userId}
        )
      `,
      sql`
        SELECT
          t.*,
          COALESCE((
            SELECT array_agg(ta.person_id ORDER BY ta.created_at, ta.person_id)
            FROM task_assignees ta WHERE ta.task_id = t.id
          ), ARRAY[]::uuid[]) AS assignee_ids
        FROM tasks t
        JOIN calendars c ON c.id = t.calendar_id AND c.deleted_at IS NULL
        LEFT JOIN calendar_members cm ON cm.calendar_id = t.calendar_id AND cm.user_id = ${userId}
        LEFT JOIN group_members gm ON gm.group_id = c.group_id AND gm.person_id = ${userId} AND gm.accepted_at IS NOT NULL
        WHERE t.updated_at > ${since} AND (cm.accepted_at IS NOT NULL OR gm.accepted_at IS NOT NULL)
      `,
      sql<DbNotification[]>`SELECT * FROM notifications WHERE user_id = ${userId} AND updated_at > ${since}`,
    ]);

    return reply.send({ data: { calendars, events: await projectEvents(events, userId), event_snapshot: eventSnapshot, tasks, notifications: await projectNotifications(notifications, userId) }, error: null });
  });
};
