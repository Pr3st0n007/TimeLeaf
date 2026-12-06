import { AppError, ErrorCodes } from '@timeleaf/shared';
import type { FastifyBaseLogger } from 'fastify';
import * as repo from './event-comments.repo.js';
import * as eventRepo from './events.repo.js';
import { findMemberByCalendarAndUser, listCalendarMembers } from '../calendars/calendars.repo.js';
import { broadcastToUser } from '../sync/sse.js';
import { assertEventDetails } from './events.service.js';
import { notifyEventActivitySafely } from './event-activity-notification.js';

const DEFAULT_LIMIT = 30;
const MAX_LIMIT = 100;

async function loadEventOrThrow(eventId: string) {
  const event = await eventRepo.findEventById(eventId);
  if (!event) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Event not found', 404);
  return event;
}

async function broadcastCommentEvent(
  calendarId: string,
  type: 'comment.upserted' | 'comment.deleted',
  payload: unknown,
) {
  try {
    const eventId = (payload as { event_id?: string }).event_id;
    if (!eventId) return;
    const members = await listCalendarMembers(calendarId);
    for (const m of members) {
      if (m.accepted_at) {
        const canRead = await assertEventDetails(eventId, m.user_id).then(() => true).catch(() => false);
        if (canRead) broadcastToUser(m.user_id, { type, payload: { action: 'invalidate', event_id: eventId } });
      }
    }
  } catch {
    // broadcast failure must never crash the request
  }
}

export async function listEventComments(
  eventId: string,
  userId: string,
  cursor: string | null,
  limit: number,
) {
  await assertEventDetails(eventId, userId);
  const cap = Math.min(Math.max(1, Math.floor(limit)), MAX_LIMIT);
  const cursorDate = cursor ? new Date(cursor) : null;
  if (cursor && Number.isNaN(cursorDate!.getTime())) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Invalid cursor', 400);
  }
  // Fetch one extra row to detect whether more pages remain.
  const rows = await repo.listComments({ eventId, cursor: cursorDate, limit: cap + 1 });
  const hasMore = rows.length > cap;
  const items = hasMore ? rows.slice(0, cap) : rows;
  const nextCursor = hasMore ? items[items.length - 1].created_at.toISOString() : null;
  return { items, next_cursor: nextCursor };
}

export async function createEventComment(
  eventId: string,
  userId: string,
  body: string,
  clientRequestId: string | undefined,
  logger: FastifyBaseLogger,
) {
  const event = await loadEventOrThrow(eventId);
  await assertEventDetails(eventId, userId);
  const { comment, created } = await repo.insertComment({
    event_id: eventId,
    author_id: userId,
    client_request_id: clientRequestId,
    body,
  });
  if (created) await notifyEventActivitySafely(logger, event, userId, 'comment.create');
  void broadcastCommentEvent(event.calendar_id, 'comment.upserted', {
    action: created ? 'created' : 'replayed',
    event_id: eventId,
    comment,
  });
  return comment;
}

export async function updateEventComment(
  eventId: string,
  commentId: string,
  userId: string,
  body: string,
) {
  const event = await loadEventOrThrow(eventId);
  await assertEventDetails(eventId, userId);
  const existing = await repo.findCommentById(commentId);
  if (!existing || existing.event_id !== eventId) {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Comment not found', 404);
  }
  if (existing.author_id !== userId) {
    throw new AppError(ErrorCodes.FORBIDDEN, 'Only the author can edit this comment', 403);
  }
  const updated = await repo.updateComment(commentId, body);
  if (!updated) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Comment not found', 404);
  void broadcastCommentEvent(event.calendar_id, 'comment.upserted', {
    action: 'updated',
    event_id: eventId,
    comment: updated,
  });
  return updated;
}

export async function deleteEventComment(
  eventId: string,
  commentId: string,
  userId: string,
) {
  const event = await loadEventOrThrow(eventId);
  await assertEventDetails(eventId, userId);
  const existing = await repo.findCommentByIdIncludingDeleted(commentId);
  if (!existing || existing.event_id !== eventId) {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Comment not found', 404);
  }
  const isAuthor = existing.author_id === userId;
  const isOwner = !isAuthor && (await findMemberByCalendarAndUser(event.calendar_id, userId))?.role === 'owner';
  if (!isAuthor && !isOwner) {
    if (existing.deleted_at) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Comment not found', 404);
    throw new AppError(ErrorCodes.FORBIDDEN, 'Only the author or calendar owner can delete this comment', 403);
  }
  // Repeating a delete (e.g. an offline replay) is an idempotent success.
  if (existing.deleted_at) return true;
  const deleted = await repo.softDeleteComment(commentId);
  if (!deleted) return true;
  void broadcastCommentEvent(event.calendar_id, 'comment.deleted', {
    event_id: eventId,
    comment_id: commentId,
  });
  return deleted;
}

export const _internals = { DEFAULT_LIMIT, MAX_LIMIT };
