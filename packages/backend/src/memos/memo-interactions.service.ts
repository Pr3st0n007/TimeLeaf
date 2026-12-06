import {
  AppError,
  CreateEventCommentSchema,
  ErrorCodes,
  ReactionAddSchema,
  UpdateEventCommentSchema,
} from '@timeleaf/shared';
import * as memoRepo from './memos.repo.js';
import * as repo from './memo-interactions.repo.js';
import { findCalendarById, findMemberByCalendarAndUser } from '../calendars/calendars.repo.js';

const DEFAULT_LIMIT = 30;
const MAX_LIMIT = 100;

async function loadMemoForMember(memoId: string, userId: string) {
  const memo = await memoRepo.findMemoById(memoId);
  if (!memo) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Memo not found', 404);
  if (!(await findCalendarById(memo.calendar_id))) {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Calendar not found', 404);
  }
  const member = await findMemberByCalendarAndUser(memo.calendar_id, userId);
  if (!member?.accepted_at) {
    throw new AppError(ErrorCodes.FORBIDDEN, 'Not a member of this calendar', 403);
  }
  return { memo, member };
}

export async function listComments(memoId: string, userId: string, cursor: string | null, limit: number) {
  await loadMemoForMember(memoId, userId);
  const cap = Math.min(Math.max(1, Math.floor(limit)), MAX_LIMIT);
  const cursorDate = cursor ? new Date(cursor) : null;
  if (cursor && Number.isNaN(cursorDate!.getTime())) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Invalid cursor', 400);
  }
  const rows = await repo.listComments({ memoId, cursor: cursorDate, limit: cap + 1 });
  const hasMore = rows.length > cap;
  const items = hasMore ? rows.slice(0, cap) : rows;
  const nextCursor = hasMore ? items[items.length - 1].created_at.toISOString() : null;
  return { items, next_cursor: nextCursor };
}

export async function createComment(memoId: string, userId: string, input: unknown) {
  const parsed = CreateEventCommentSchema.safeParse(input);
  if (!parsed.success || !parsed.data.body.trim()) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Validation failed', 400);
  }
  await loadMemoForMember(memoId, userId);
  const { comment } = await repo.insertComment({
    memoId,
    authorId: userId,
    body: parsed.data.body.trim(),
    clientRequestId: parsed.data.client_request_id,
  });
  return comment;
}

export async function updateComment(memoId: string, commentId: string, userId: string, input: unknown) {
  const parsed = UpdateEventCommentSchema.safeParse(input);
  if (!parsed.success || !parsed.data.body.trim()) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Validation failed', 400);
  }
  await loadMemoForMember(memoId, userId);
  const existing = await repo.findCommentById(commentId);
  if (!existing || existing.memo_id !== memoId) {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Comment not found', 404);
  }
  if (existing.author_id !== userId) {
    throw new AppError(ErrorCodes.FORBIDDEN, 'Only the author can edit this comment', 403);
  }
  const updated = await repo.updateComment(commentId, parsed.data.body.trim());
  if (!updated) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Comment not found', 404);
  return updated;
}

/** Repeating the delete of an already deleted comment is an idempotent success. */
export async function deleteComment(memoId: string, commentId: string, userId: string) {
  const { memo, member } = await loadMemoForMember(memoId, userId);
  const existing = await repo.findCommentByIdIncludingDeleted(commentId);
  if (!existing || existing.memo_id !== memoId) {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Comment not found', 404);
  }
  if (existing.author_id !== userId && member.role !== 'owner') {
    if (existing.deleted_at) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Comment not found', 404);
    throw new AppError(ErrorCodes.FORBIDDEN, 'Only the author or calendar owner can delete this comment', 403);
  }
  if (existing.deleted_at) return memo.id;
  await repo.softDeleteComment(commentId);
  return memo.id;
}

export async function listReactions(memoId: string, userId: string) {
  await loadMemoForMember(memoId, userId);
  return repo.listReactions(memoId, userId);
}

export async function addReaction(memoId: string, userId: string, input: unknown) {
  const parsed = ReactionAddSchema.safeParse(input);
  if (!parsed.success) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Validation failed', 400);
  }
  await loadMemoForMember(memoId, userId);
  await repo.addReaction(memoId, userId, parsed.data.emoji);
  return repo.listReactions(memoId, userId);
}

export async function removeReaction(memoId: string, userId: string, emoji: string) {
  if (emoji.length < 1 || emoji.length > 16) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Invalid emoji', 400);
  }
  await loadMemoForMember(memoId, userId);
  await repo.removeReaction(memoId, userId, emoji);
  return repo.listReactions(memoId, userId);
}

export const _internals = { DEFAULT_LIMIT, MAX_LIMIT };
