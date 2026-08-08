import type { FastifyReply } from 'fastify';

const connections = new Map<string, Set<FastifyReply>>();

export function addConnection(userId: string, reply: FastifyReply): void {
  if (!connections.has(userId)) {
    connections.set(userId, new Set());
  }
  connections.get(userId)!.add(reply);
}

export function removeConnection(userId: string, reply: FastifyReply): void {
  const userConns = connections.get(userId);
  if (userConns) {
    userConns.delete(reply);
    if (userConns.size === 0) {
      connections.delete(userId);
    }
  }
}

export type SseEventType =
  | 'calendar_event_updated'
  | 'task_updated'
  | 'notification_created'
  | 'comment.upserted'
  | 'comment.deleted'
  | 'reaction.changed'
  | 'calendar_updated'
  | 'calendar_deleted'
  | 'membership_changed';

export interface SseMessage {
  type: SseEventType;
  payload: unknown;
}

export function broadcastToUser(userId: string, message: SseMessage): void {
  const userConns = connections.get(userId);
  if (!userConns) return;
  const data = `data: ${JSON.stringify(message)}\n\n`;
  for (const reply of userConns) {
    try {
      reply.raw.write(data);
    } catch {
      userConns.delete(reply);
    }
  }
}

export function broadcastToAll(message: SseMessage): void {
  for (const [userId] of connections) {
    broadcastToUser(userId, message);
  }
}
