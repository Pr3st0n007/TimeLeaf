import { AppError, ErrorCodes } from '@timeleaf/shared';
import * as repo from './memos.repo.js';
import { findCalendarById, findMemberByCalendarAndUser } from '../calendars/calendars.repo.js';

export interface MemoDto {
  id: string;
  calendar_id: string;
  author_id: string;
  author_name: string;
  body: string;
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
    comments_count: memo.comments_count ?? 0,
    created_at: memo.created_at,
    updated_at: memo.updated_at,
  };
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

export async function createMemo(calendarId: string, userId: string, body: string): Promise<MemoDto> {
  await loadCalendarOrThrow(calendarId);
  await assertCalendarMember(calendarId, userId);
  const memo = await repo.insertMemo({ calendar_id: calendarId, author_id: userId, body });
  return toDto(memo);
}

async function loadMemoAndAssertAuthorOrOwner(memoId: string, userId: string) {
  const memo = await repo.findMemoById(memoId);
  if (!memo) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Memo not found', 404);
  const member = await assertCalendarMember(memo.calendar_id, userId);
  if (memo.author_id !== userId && member.role !== 'owner') {
    throw new AppError(ErrorCodes.FORBIDDEN, 'Only the author or calendar owner can modify this memo', 403);
  }
  return memo;
}

export async function updateMemo(memoId: string, userId: string, body: string): Promise<MemoDto> {
  await loadMemoAndAssertAuthorOrOwner(memoId, userId);
  const updated = await repo.updateMemo(memoId, body);
  if (!updated) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Memo not found', 404);
  return toDto(updated);
}

export async function deleteMemo(memoId: string, userId: string): Promise<void> {
  await loadMemoAndAssertAuthorOrOwner(memoId, userId);
  const deleted = await repo.softDeleteMemo(memoId);
  if (!deleted) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Memo not found', 404);
}
