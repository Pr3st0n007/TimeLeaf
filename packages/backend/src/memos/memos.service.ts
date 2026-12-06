import { AppError, ConflictError, ErrorCodes } from '@timeleaf/shared';
import * as repo from './memos.repo.js';
import { findCalendarById, findMemberByCalendarAndUser } from '../calendars/calendars.repo.js';

export interface MemoDto {
  id: string;
  calendar_id: string;
  author_id: string;
  author_name: string;
  body: string;
  version: number;
  comments_count: number;
  created_at: Date;
  updated_at: Date;
}

function toDto(memo: repo.DbMemoWithAuthor): MemoDto {
  return {
    id: memo.id,
    calendar_id: memo.calendar_id,
    author_id: memo.author_id,
    author_name: memo.author_name,
    body: memo.body,
    version: memo.version,
    comments_count: memo.comments_count ?? 0,
    created_at: memo.created_at,
    updated_at: memo.updated_at,
  };
}

function serverState(memo: repo.DbMemoWithAuthor): Record<string, unknown> {
  return memo.deleted_at
    ? { ...toDto(memo), deleted: true, deleted_at: memo.deleted_at }
    : { ...toDto(memo), deleted: false };
}

async function loadCalendarOrThrow(calendarId: string) {
  const calendar = await findCalendarById(calendarId);
  if (!calendar) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Calendar not found', 404);
  return calendar;
}

async function assertCalendarMember(calendarId: string, userId: string) {
  const member = await findMemberByCalendarAndUser(calendarId, userId);
  if (!member || !member.accepted_at) {
    throw new AppError(ErrorCodes.FORBIDDEN, 'Not a member of this calendar', 403);
  }
  return member;
}

export async function listMemos(calendarId: string, userId: string): Promise<MemoDto[]> {
  await loadCalendarOrThrow(calendarId);
  await assertCalendarMember(calendarId, userId);
  const memos = await repo.listMemosByCalendar(calendarId);
  return memos.map(toDto);
}

export async function createMemo(
  calendarId: string,
  userId: string,
  body: string,
  clientRequestId?: string,
): Promise<MemoDto> {
  await loadCalendarOrThrow(calendarId);
  await assertCalendarMember(calendarId, userId);
  const { memo, created } = await repo.insertMemo({
    calendar_id: calendarId,
    author_id: userId,
    body,
    client_request_id: clientRequestId,
  });
  if (!created && memo.calendar_id !== calendarId) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'client_request_id was already used for another calendar', 400);
  }
  if (!created && memo.deleted_at) {
    throw new ConflictError('Memo was deleted', {
      your_changes: { body, client_request_id: clientRequestId },
      current_server_state: serverState(memo),
      reason: 'target_deleted',
    });
  }
  return toDto(memo);
}

function canModify(memo: repo.DbMemo, userId: string, role: string) {
  return memo.author_id === userId || role === 'owner';
}

/**
 * Loads a memo (including soft-deleted rows) and enforces author-or-owner
 * access. Soft-deleted memos are reported as not found to anyone who could not
 * have modified them, so replays do not leak their existence.
 */
async function loadModifiableMemo(memoId: string, userId: string) {
  const memo = await repo.findMemoByIdIncludingDeleted(memoId);
  if (!memo) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Memo not found', 404);
  const member = await findMemberByCalendarAndUser(memo.calendar_id, userId);
  if (memo.deleted_at && (!member?.accepted_at || !canModify(memo, userId, member.role))) {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Memo not found', 404);
  }
  if (!member?.accepted_at) {
    throw new AppError(ErrorCodes.FORBIDDEN, 'Not a member of this calendar', 403);
  }
  if (!canModify(memo, userId, member.role)) {
    throw new AppError(ErrorCodes.FORBIDDEN, 'Only the author or calendar owner can modify this memo', 403);
  }
  return memo;
}

/**
 * Memo text is never merged. The write is a single version-checked UPDATE;
 * a rejected write is then classified against the current row:
 * - same resulting text: success with the current memo (not a conflict);
 * - deleted on the server: 409 `target_deleted` (legacy callers without a
 *   version keep the previous 404);
 * - different text: 409 `field_conflict` on `body`.
 */
export async function updateMemo(
  memoId: string,
  userId: string,
  body: string,
  version?: number,
): Promise<MemoDto> {
  const existing = await loadModifiableMemo(memoId, userId);
  if (existing.deleted_at && version === undefined) {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Memo not found', 404);
  }
  if (!existing.deleted_at) {
    const updated = await repo.updateMemo(memoId, body, version);
    if (updated) return toDto(updated);
  }

  const current = await repo.findMemoByIdIncludingDeleted(memoId);
  if (!current) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Memo not found', 404);
  const yourChanges = { body, ...(version === undefined ? {} : { version }) };
  if (current.deleted_at) {
    if (version === undefined) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Memo not found', 404);
    throw new ConflictError('Memo was deleted', {
      your_changes: yourChanges,
      current_server_state: serverState(current),
      reason: 'target_deleted',
    });
  }
  if (current.body === body) return toDto(current);
  throw new ConflictError('Memo text changed concurrently', {
    your_changes: yourChanges,
    current_server_state: serverState(current),
    reason: 'field_conflict',
    conflicting_fields: ['body'],
  });
}

/**
 * Deleting is idempotent: an already deleted memo is a success regardless of
 * the supplied version (deleted/deleted is the same outcome). A versioned
 * delete of a memo whose text changed in the meantime is a conflict.
 */
export async function deleteMemo(memoId: string, userId: string, version?: number): Promise<void> {
  const existing = await loadModifiableMemo(memoId, userId);
  if (existing.deleted_at) return;
  if (await repo.softDeleteMemo(memoId, version)) return;

  const current = await repo.findMemoByIdIncludingDeleted(memoId);
  if (!current || current.deleted_at) return;
  throw new ConflictError('Memo text changed concurrently', {
    your_changes: { delete: true, ...(version === undefined ? {} : { version }) },
    current_server_state: serverState(current),
    reason: 'field_conflict',
    conflicting_fields: ['body'],
  });
}
