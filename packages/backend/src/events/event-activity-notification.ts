import type { FastifyBaseLogger } from 'fastify';
import type { DbEvent } from './events.repo.js';
import { notifyEventParticipants } from '../notifications/notification-activity.service.js';

export async function notifyEventActivitySafely(
  logger: FastifyBaseLogger,
  event: DbEvent,
  actorId: string,
  operation: 'comment.create' | 'event.reaction.add' | 'comment.reaction.add',
): Promise<void> {
  try {
    await notifyEventParticipants(event, actorId, 'event_activity');
  } catch (error) {
    logger.error(
      { err: error, event_id: event.id, actor_id: actorId, operation },
      'Event activity notification failed after primary mutation',
    );
  }
}
