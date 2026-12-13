import { AppError, ErrorCodes } from '@timeleaf/shared';
import * as repo from './calendars.repo.js';
import { findUserByUsername } from '../auth/auth.repo.js';
import { normalizeUsername } from '../auth/auth.service.js';
import { broadcastNotificationChange, createAndDispatch } from '../notifications/notifications.service.js';
import { assertGroup, assertManage } from '../people/people.service.js';
import { getDb } from '../db/index.js';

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
  client_request_id?: string;
  owner_id?: string;
  group_id?: string;
  default_visibility?: string;
  name: string;
  color?: string;
  description?: string | null;
  is_default?: boolean;
  default_event_duration_minutes?: number;
  default_event_start_hour?: number;
  default_event_assignment?: 'creator' | 'all' | 'none';
  default_task_assignment?: 'creator' | 'all' | 'none';
}) {
  if (params.group_id) await assertGroup(userId, params.group_id, true);
  else await assertManage(userId, params.owner_id ?? userId);
  const { calendar, created } = await repo.createCalendar({
    created_by: userId,
    client_request_id: params.client_request_id,
    owner_id: params.group_id ? null : params.owner_id ?? userId,
    group_id: params.group_id,
    default_visibility: params.default_visibility,
    name: params.name,
    color: params.color ?? '#2E6F40',
    description: params.description ?? null,
    is_default: params.is_default ?? false,
    default_event_duration_minutes: params.default_event_duration_minutes ?? 60,
    default_event_start_hour: params.default_event_start_hour ?? 12,
    default_event_assignment: params.default_event_assignment ?? 'all',
    default_task_assignment: params.default_task_assignment ?? 'all',
  });
  // A retried create returns the original calendar; its membership already exists.
  if (!created) {
    if (calendar.deleted_at) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Calendar not found', 404);
    return calendar;
  }
  if (!params.group_id && (!params.owner_id || params.owner_id === userId)) await repo.addCalendarMember({
    calendar_id: calendar.id,
    user_id: userId,
    role: 'owner',
    accepted_at: new Date(),
  });
  return calendar;
}

export async function updateCalendar(id: string, params: {
  default_visibility?: string;
  name?: string;
  color?: string;
  description?: string | null;
  default_event_duration_minutes?: number;
  default_event_start_hour?: number;
  default_event_assignment?: 'creator' | 'all' | 'none';
  default_task_assignment?: 'creator' | 'all' | 'none';
}) {
  const current = await repo.findCalendarById(id);
  if (!current) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Calendar not found', 404);
  if (current.personal_user_id && (
    params.default_event_assignment === 'all' || params.default_task_assignment === 'all'
  )) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Personal calendars cannot default assignments to all members', 400);
  }
  const updated = await repo.updateCalendar(id, params);
  if (!updated) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Calendar not found', 404);
  if (params.default_visibility !== undefined) await getDb()`UPDATE events SET updated_at = now() WHERE calendar_id = ${id}`;
  return updated;
}

export async function deleteCalendar(id: string, requestingUserId: string) {
  const calendar = await repo.findCalendarById(id);
  if (!calendar) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Calendar not found', 404);
  if (calendar.personal_user_id) {
    throw new AppError(ErrorCodes.CONFLICT, 'Personal calendars cannot be deleted', 409);
  }
  const requester = await repo.findMemberByCalendarAndUser(id, requestingUserId);
  if (!requester || !requester.accepted_at || requester.role !== 'owner') {
    throw new AppError(ErrorCodes.FORBIDDEN, 'Only calendar owners can delete a calendar', 403);
  }
  const members = await repo.listCalendarMembers(id);
  await repo.softDeleteCalendar(id);
  for (const member of members) broadcastNotificationChange(member.user_id);
}

export async function inviteUser(calendarId: string, username: string, role: 'owner' | 'member' | 'reader' = 'reader') {
  const calendar = await repo.findCalendarById(calendarId);
  if (calendar?.group_id) throw new AppError(ErrorCodes.FORBIDDEN, 'Manage membership through the calendar group', 403);
  if (calendar?.personal_user_id && role === 'owner') {
    throw new AppError(ErrorCodes.CONFLICT, 'Personal calendar ownership cannot be transferred', 409);
  }
  const user = await findUserByUsername(normalizeUsername(username));
  if (!user) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'User not found', 404);
  const existing = await repo.findMemberByCalendarAndUser(calendarId, user.id);
  if (existing) throw new AppError(ErrorCodes.CONFLICT, 'User already invited or member', 409);
  return repo.addCalendarMember({
    calendar_id: calendarId,
    user_id: user.id,
    role,
    accepted_at: null,
  });
}

export async function respondToInvite(calendarId: string, inviteId: string, userId: string, action: 'accept' | 'decline') {
  if (!await repo.isPendingInvitation(inviteId, calendarId, userId)) {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Invite not found', 404);
  }
  const member = await repo.updateMemberAcceptedAt(inviteId, action === 'accept');
  broadcastNotificationChange(userId);
  return member;
}

export async function listMembers(calendarId: string, requestingUserId: string) {
  const member = await repo.findMemberByCalendarAndUser(calendarId, requestingUserId);
  if (!member || !member.accepted_at) throw new AppError(ErrorCodes.FORBIDDEN, 'Access denied', 403);
  const calendar = await repo.findCalendarById(calendarId);
  if (!calendar) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Calendar not found', 404);
  const members = await repo.listCalendarMembers(calendarId);
  return { calendar: { ...calendar, role: member.role }, members };
}

export async function updateMemberRole(calendarId: string, memberId: string, role: 'owner' | 'member' | 'reader', requestingUserId: string) {
  const requester = await repo.findMemberByCalendarAndUser(calendarId, requestingUserId);
  if (!requester || !requester.accepted_at || requester.role !== 'owner') throw new AppError(ErrorCodes.FORBIDDEN, 'Only owners can update member roles', 403);
  const target = await repo.findMemberById(memberId);
  if (!target || target.calendar_id !== calendarId) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Member not found', 404);
  const calendar = await repo.findCalendarById(calendarId);
  if (calendar?.personal_user_id && (target.user_id === calendar.personal_user_id && role !== 'owner' || target.user_id !== calendar.personal_user_id && role === 'owner')) {
    throw new AppError(ErrorCodes.CONFLICT, 'Personal calendar ownership cannot be transferred', 409);
  }
  if (role === 'owner' && !target.accepted_at) {
    throw new AppError(ErrorCodes.CONFLICT, 'Accept the invitation before transferring ownership', 409);
  }
  // Prevent removing the last owner
  if (target.role === 'owner' && role !== 'owner') {
    const members = await repo.listCalendarMembers(calendarId);
    const ownerCount = members.filter((m) => m.role === 'owner' && m.accepted_at).length;
    if (ownerCount <= 1) throw new AppError(ErrorCodes.CONFLICT, 'Cannot demote the last owner', 409);
  }
  return repo.updateMemberRole(memberId, role);
}

export async function removeMember(calendarId: string, memberId: string, requestingUserId: string) {
  const requester = await repo.findMemberByCalendarAndUser(calendarId, requestingUserId);
  if (!requester || !requester.accepted_at || requester.role !== 'owner') throw new AppError(ErrorCodes.FORBIDDEN, 'Only owners can remove members', 403);
  const target = await repo.findMemberById(memberId);
  if (!target || target.calendar_id !== calendarId) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Member not found', 404);
  const calendar = await repo.findCalendarById(calendarId);
  if (calendar?.personal_user_id === target.user_id) {
    throw new AppError(ErrorCodes.CONFLICT, 'The personal calendar owner cannot be removed', 409);
  }
  if (calendar?.owner_id === target.user_id) {
    throw new AppError(ErrorCodes.CONFLICT, 'Transfer ownership before removing the owner', 409);
  }
  // Prevent owner from removing themselves if last owner
  if (target.role === 'owner') {
    const members = await repo.listCalendarMembers(calendarId);
    const ownerCount = members.filter((m) => m.role === 'owner' && m.accepted_at).length;
    if (ownerCount <= 1) throw new AppError(ErrorCodes.CONFLICT, 'Cannot remove the last owner', 409);
  }
  await repo.removeMember(memberId);
  broadcastNotificationChange(target.user_id);
  return target;
}

export async function leaveCalendar(calendarId: string, userId: string) {
  const calendar = await repo.findCalendarById(calendarId);
  if (calendar?.personal_user_id === userId) {
    throw new AppError(ErrorCodes.CONFLICT, 'The personal calendar owner cannot leave their calendar', 409);
  }
  const member = await repo.findMemberByCalendarAndUser(calendarId, userId);
  if (!member || !member.accepted_at) {
    throw new AppError(ErrorCodes.FORBIDDEN, 'Only accepted members can leave this calendar', 403);
  }

  if (member.role === 'owner' && calendar?.owner_id === userId) {
    throw new AppError(ErrorCodes.CONFLICT, 'Transfer ownership before leaving the calendar', 409);
  }

  if (member.role === 'owner') {
    const members = await repo.listCalendarMembers(calendarId);
    const ownerCount = members.filter((m) => m.role === 'owner' && m.accepted_at).length;
    if (ownerCount <= 1) {
      throw new AppError(ErrorCodes.CONFLICT, 'Transfer ownership before leaving the calendar', 409);
    }
  }

  await repo.removeMember(member.id);
  broadcastNotificationChange(userId);
  return member;
}

export async function listPendingInvites(userId: string) {
  return repo.listPendingInvitesForUser(userId);
}

export async function inviteUserWithNotification(calendarId: string, username: string, invitingUserId: string, role: 'owner' | 'member' | 'reader' = 'reader') {
  const member = await inviteUser(calendarId, username, role);
  // Create invite notification for the invited user (best-effort; also triggers ntfy push)
  try {
    await createAndDispatch({
      user_id: member.user_id,
      reference_type: 'calendar',
      reference_id: calendarId,
      type: 'calendar_invite',
      channel: 'browser',
      payload: { calendar_id: calendarId, invited_by: invitingUserId, member_id: member.id },
      trigger_at: new Date(),
    });
  } catch {
    // Notification creation failure should not fail the invite
  }
  return member;
}
