import argon2 from 'argon2';
import { AppError, ErrorCodes, type Visibility } from '@timeleaf/shared';
import * as repo from './people.repo.js';
import { findUserByUsername } from '../auth/auth.repo.js';
import { broadcastToUser } from '../sync/sse.js';
import { broadcastNotificationChange } from '../notifications/notifications.service.js';

function broadcastMembershipStateChanged(userId: string) {
  broadcastToUser(userId, { type: 'membership_changed', payload: {} });
  broadcastNotificationChange(userId);
}

export const listPeople = repo.listPeople;
export const listGroups = repo.listGroups;
export const createGroup = repo.createGroup;
export const createPerson = repo.createPerson;

export async function renamePerson(actorId: string, personId: string, displayName: string) {
  const result = await repo.mutateManagedPerson(actorId, personId, displayName);
  if (result === 'forbidden') throw new AppError(ErrorCodes.FORBIDDEN, 'Person management required', 403);
  if (result === 'login_backed') throw new AppError(ErrorCodes.CONFLICT, 'Login-backed profiles cannot be renamed or deleted here', 409);
  if (result === 'last_admin') throw new AppError(ErrorCodes.CONFLICT, 'Cannot remove the last group admin', 409);
  broadcastMembershipStateChanged(actorId);
  return result;
}

export async function deletePerson(actorId: string, personId: string) {
  const result = await repo.mutateManagedPerson(actorId, personId, null);
  if (result === 'forbidden') throw new AppError(ErrorCodes.FORBIDDEN, 'Person management required', 403);
  if (result === 'login_backed') throw new AppError(ErrorCodes.CONFLICT, 'Login-backed profiles cannot be renamed or deleted here', 409);
  if (result === 'last_admin') throw new AppError(ErrorCodes.CONFLICT, 'Cannot remove the last group admin', 409);
  for (const userId of result.recipients) broadcastMembershipStateChanged(userId);
  return { deleted: true };
}

export async function renameGroup(actorId: string, groupId: string, name: string) {
  const result = await repo.mutateGroup(actorId, groupId, name);
  if (!result) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Group not found', 404);
  for (const userId of result.recipients) broadcastMembershipStateChanged(userId);
  return result.group;
}

export async function deleteGroup(actorId: string, groupId: string) {
  const result = await repo.mutateGroup(actorId, groupId, null);
  if (!result) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Group not found', 404);
  for (const userId of result.recipients) broadcastMembershipStateChanged(userId);
  return { deleted: true };
}

export async function assertManage(actorId: string, personId: string) {
  if (!await repo.canManage(actorId, personId)) throw new AppError(ErrorCodes.FORBIDDEN, 'Person management required', 403);
}

export async function assertGroup(actorId: string, groupId: string, admin = false) {
  const member = await repo.groupMembership(actorId, groupId);
  if (!member?.accepted_at || (admin && member.role !== 'admin')) {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Group not found', 404);
  }
  return member;
}

export async function groupMembers(actorId: string, groupId: string) {
  await assertGroup(actorId, groupId);
  return repo.groupMembers(groupId);
}

export async function assertVisiblePerson(actorId: string, personId: string) {
  const people = await repo.listPeople(actorId);
  if (!people.some((person) => person.id === personId)) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Person not found', 404);
}

export async function addGroupMember(actorId: string, groupId: string, params: { person_id?: string; username?: string; role: string; calendar_role: 'editor' | 'reader' }) {
  await assertGroup(actorId, groupId, true);
  let personId = params.person_id;
  if (params.username) personId = (await findUserByUsername(params.username.toLowerCase()))?.id;
  if (!personId) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Person not found', 404);
  if (params.person_id) await assertVisiblePerson(actorId, personId);
  const result = await repo.addGroupMember(groupId, personId, params.role, await repo.canManage(actorId, personId), params.calendar_role);
  if (!result) throw new AppError(ErrorCodes.CONFLICT, 'Person already invited or member', 409);
  return result;
}

export async function respondGroup(actorId: string, groupId: string, accept: boolean) {
  const result = await repo.respondGroup(actorId, groupId, accept);
  if (!result) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Invitation not found', 404);
  return result;
}

export async function listShares(actorId: string, personId: string) {
  await assertManage(actorId, personId);
  return repo.listShares(personId);
}

export async function setShare(actorId: string, personId: string, recipientId: string, visibility: Visibility) {
  await assertManage(actorId, personId);
  await assertVisiblePerson(actorId, recipientId);
  if (personId === recipientId) throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Cannot share with self', 400);
  const result = await repo.setShare(personId, recipientId, visibility);
  await repo.touchPersonEvents(personId);
  broadcastToUser(recipientId, { type: 'calendar_event_updated', payload: { action: 'invalidate' } });
  return result;
}

export async function addManager(actorId: string, personId: string, managerId: string) {
  await assertManage(actorId, personId);
  await assertVisiblePerson(actorId, managerId);
  if (personId === managerId) throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Cannot manage self explicitly', 400);
  const result = await repo.setManager(personId, managerId, actorId);
  if (result === 'forbidden') throw new AppError(ErrorCodes.FORBIDDEN, 'Person management required', 403);
  if (result === 'invalid_manager') throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Manager must have a login', 400);
  if (result === 'released') {
    throw new AppError(ErrorCodes.CONFLICT, 'The original creator was permanently released', 409);
  }
  for (const userId of result.recipients) broadcastMembershipStateChanged(userId);
  return { person_id: personId, manager_id: managerId };
}

export async function listManagers(actorId: string, personId: string) {
  const result = await repo.listManagers(actorId, personId);
  if (!result) throw new AppError(ErrorCodes.FORBIDDEN, 'Person management required', 403);
  return result;
}

export async function removeManager(actorId: string, personId: string, managerId: string) {
  const result = await repo.removeManager(actorId, personId, managerId);
  if (result === 'forbidden') throw new AppError(ErrorCodes.FORBIDDEN, 'Person management required', 403);
  if (result === 'not_found') throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Manager grant not found', 404);
  if (result === 'creator') throw new AppError(ErrorCodes.CONFLICT, 'Use profile release to remove the original creator', 409);
  if (result === 'last_manager') throw new AppError(ErrorCodes.CONFLICT, 'Cannot remove the last manager of a profile without a login', 409);
  for (const userId of result.recipients) broadcastMembershipStateChanged(userId);
  return { deleted: true };
}

export async function activatePerson(actorId: string, personId: string, username: string, password: string) {
  await assertManage(actorId, personId);
  const normalized = username.toLowerCase();
  if (await findUserByUsername(normalized)) throw new AppError(ErrorCodes.CONFLICT, 'Username already exists', 409);
  const hash = await argon2.hash(password, { type: argon2.argon2id, memoryCost: 65536, timeCost: 3 });
  try {
    const result = await repo.activatePerson(personId, normalized, hash);
    if (!result) throw new AppError(ErrorCodes.CONFLICT, 'Profile already has a login', 409);
    return result;
  } catch (error) {
    if ((error as { code?: string }).code === '23505') throw new AppError(ErrorCodes.CONFLICT, 'Username already exists', 409);
    throw error;
  }
}

export async function releasePerson(actorId: string, personId: string) {
  const result = await repo.releasePerson(actorId, personId);
  if (result === 'not_found') throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Profile not found', 404);
  if (result === 'forbidden') throw new AppError(ErrorCodes.FORBIDDEN, 'Only the profile creator can release it', 403);
  if (result === 'no_login') throw new AppError(ErrorCodes.CONFLICT, 'Profile must have a login before release', 409);
  if (result === 'already_released') throw new AppError(ErrorCodes.CONFLICT, 'Profile has already been released', 409);
  return { released: true };
}

export async function changeGroupMember(actorId: string, groupId: string, memberId: string, role: 'admin' | 'member' | null, calendarRole?: 'editor' | 'reader') {
  const members = await groupMembers(actorId, groupId);
  const result = await repo.changeGroupMember(groupId, memberId, role, actorId, calendarRole);
  if (result === 'last_admin') throw new AppError(ErrorCodes.CONFLICT, 'Cannot remove the last group admin', 409);
  if (result === 'not_found') throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Member not found', 404);
  for (const member of members) broadcastMembershipStateChanged(member.person_id);
  return { message: 'Membership updated' };
}