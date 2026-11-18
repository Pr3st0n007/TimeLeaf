import { AppError, ErrorCodes, type EventReactionAggregate } from '@timeleaf/shared';
import type { FastifyBaseLogger } from 'fastify';
import * as repo from './event-reactions.repo.js';
import * as eventRepo from './events.repo.js';
import { listCalendarMembers } from '../calendars/calendars.repo.js';
import { broadcastToUser } from '../sync/sse.js';
import { assertEventDetails } from './events.service.js';
import { findCommentById } from './event-comments.repo.js';
import { notifyEventActivitySafely } from './event-activity-notification.js';

const MAX_USERS_PER_AGGREGATE = 20;

async function loadEventOrThrow(eventId: string) {
  const event = await eventRepo.findEventById(eventId);
  if (!event) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Event not found', 404);
  return event;
}

/**
 * Groups the raw reaction rows of an event into one aggregate entry per
 * emoji. `users` is capped at [MAX_USERS_PER_AGGREGATE] entries to keep the
 * payload bounded for very popular reactions; the full count is always
 * returned in `count`.
 */
export function aggregate(rows: repo.DbReaction[], viewerId: string): EventReactionAggregate[] {
  const grouped = new Map<string, { count: number; reactedByMe: boolean; users: string[] }>();
  for (const row of rows) {
    const entry = grouped.get(row.emoji) ?? { count: 0, reactedByMe: false, users: [] };
    entry.count += 1;
    if (row.user_id === viewerId) entry.reactedByMe = true;
    if (entry.users.length < MAX_USERS_PER_AGGREGATE) entry.users.push(row.user_id);
    grouped.set(row.emoji, entry);
  }
  return Array.from(grouped.entries())
    .map(([emoji, value]) => ({ emoji, ...value }))
    .sort((a, b) => (b.count - a.count) || a.emoji.localeCompare(b.emoji));
}

async function broadcastReactionChange(
  calendarId: string,
  eventId: string,
  _rows: repo.DbReaction[],
) {
  try {
    const members = await listCalendarMembers(calendarId);
    for (const m of members) {
      if (!m.accepted_at) continue;
      const canRead = await assertEventDetails(eventId, m.user_id).then(() => true).catch(() => false);
      if (!canRead) continue;
      broadcastToUser(m.user_id, {
        type: 'reaction.changed',
        payload: { action: 'invalidate', event_id: eventId },
      });
    }
  } catch {
    // broadcast failure must never crash the request
  }
}

export async function listReactions(eventId: string, userId: string): Promise<EventReactionAggregate[]> {
  await assertEventDetails(eventId, userId);
  const rows = await repo.listReactionsForEvent(eventId);
  return aggregate(rows, userId);
}

export async function addReaction(
  eventId: string,
  userId: string,
  emoji: string,
  logger: FastifyBaseLogger,
): Promise<EventReactionAggregate[]> {
  const event = await loadEventOrThrow(eventId);
  await assertEventDetails(eventId, userId);
  const added = await repo.addReaction(eventId, userId, emoji);
  const rows = await repo.listReactionsForEvent(eventId);
  if (added) await notifyEventActivitySafely(logger, event, userId, 'event.reaction.add');
  void broadcastReactionChange(event.calendar_id, eventId, rows);
  return aggregate(rows, userId);
}

export async function removeReaction(eventId: string, userId: string, emoji: string): Promise<EventReactionAggregate[]> {
  const event = await loadEventOrThrow(eventId);
  await assertEventDetails(eventId, userId);
  await repo.removeReaction(eventId, userId, emoji);
  const rows = await repo.listReactionsForEvent(eventId);
  void broadcastReactionChange(event.calendar_id, eventId, rows);
  return aggregate(rows, userId);
}

export const _internals = { MAX_USERS_PER_AGGREGATE };

async function assertComment(eventId: string, commentId: string, userId: string) {
  await assertEventDetails(eventId, userId);
  const comment = await findCommentById(commentId);
  if (!comment || comment.event_id !== eventId) {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Comment not found', 404);
  }
}

export async function listCommentReactions(eventId: string, commentId: string, userId: string) {
  await assertComment(eventId, commentId, userId);
  return aggregate(await repo.listCommentReactions(commentId), userId);
}

export async function changeCommentReaction(
  eventId: string,
  commentId: string,
  userId: string,
  emoji: string,
  add: boolean,
  logger: FastifyBaseLogger,
) {
  await assertComment(eventId, commentId, userId);
  const event = await loadEventOrThrow(eventId);
  let added = false;
  if (add) added = await repo.addCommentReaction(commentId, userId, emoji);
  else await repo.removeCommentReaction(commentId, userId, emoji);
  if (added) await notifyEventActivitySafely(logger, event, userId, 'comment.reaction.add');
  const rows = await repo.listCommentReactions(commentId);
  void broadcastReactionChange(event.calendar_id, eventId, rows);
  return aggregate(rows, userId);
}

export async function listReactionPeople(eventId: string, commentId: string | null, userId: string, emoji: string, cursor: string | null) {
  if (commentId) await assertComment(eventId, commentId, userId);
  else await assertEventDetails(eventId, userId);
  const rows = await repo.listReactionPeople(eventId, commentId, emoji, cursor);
  const people = rows.slice(0, 50);
  return { people, next_cursor: rows.length > 50 ? people[people.length - 1].id : null };
}
