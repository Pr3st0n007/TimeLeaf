import { AppError, ErrorCodes } from '@timeleaf/shared';
import * as repo from './calendars.repo.js';
import { findUserByEmail } from '../auth/auth.repo.js';

export async function listCalendars(userId: string) {
  return repo.listCalendarsForUser(userId);
}

export async function getCalendar(id: string, userId: string) {
  const cal = await repo.findCalendarById(id);
  if (!cal) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Calendar not found', 404);
  const member = await repo.findMemberByCalendarAndUser(id, userId);
  if (!member || !member.accepted_at) throw new AppError(ErrorCodes.FORBIDDEN, 'Access denied', 403);
  return cal;
}

export async function createCalendar(userId: string, params: {
  name: string;
  color?: string;
  description?: string | null;
  is_default?: boolean;
}) {
  const calendar = await repo.createCalendar({
    owner_id: userId,
    name: params.name,
    color: params.color ?? '#2E6F40',
    description: params.description ?? null,
    is_default: params.is_default ?? false,
  });
  await repo.addCalendarMember({
    calendar_id: calendar.id,
    user_id: userId,
    role: 'owner',
    accepted_at: new Date(),
  });
  return calendar;
}

export async function updateCalendar(id: string, params: {
  name?: string;
  color?: string;
  description?: string | null;
}) {
  const updated = await repo.updateCalendar(id, params);
  if (!updated) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Calendar not found', 404);
  return updated;
}

export async function deleteCalendar(id: string) {
  await repo.softDeleteCalendar(id);
}

export async function inviteUser(calendarId: string, email: string) {
  const user = await findUserByEmail(email);
  if (!user) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'User not found', 404);
  const existing = await repo.findMemberByCalendarAndUser(calendarId, user.id);
  if (existing) throw new AppError(ErrorCodes.CONFLICT, 'User already invited or member', 409);
  return repo.addCalendarMember({
    calendar_id: calendarId,
    user_id: user.id,
    role: 'member',
    accepted_at: null,
  });
}

export async function respondToInvite(calendarId: string, inviteId: string, userId: string, action: 'accept' | 'decline') {
  const member = await repo.findMemberByCalendarAndUser(calendarId, userId);
  if (!member || member.id !== inviteId) {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Invite not found', 404);
  }
  return repo.updateMemberAcceptedAt(inviteId, action === 'accept');
}
