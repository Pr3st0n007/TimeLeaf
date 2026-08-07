import { AppError, ErrorCodes } from '@timeleaf/shared';
import * as setupRepo from '../setup/setup.repo.js';
import * as authService from '../auth/auth.service.js';
import * as authRepo from '../auth/auth.repo.js';
import * as usersRepo from '../users/users.repo.js';

export async function getRegistrationSettings() {
  const state = await setupRepo.getSystemState();
  if (!state.setup_completed) {
    throw new AppError(ErrorCodes.CONFLICT, 'Initial setup is not completed yet', 409);
  }

  return {
    allow_self_registration: state.allow_self_registration,
  };
}

export async function updateRegistrationSettings(actorUserId: string, allowSelfRegistration: boolean) {
  await setupRepo.updateAllowSelfRegistration(actorUserId, allowSelfRegistration);
  return {
    allow_self_registration: allowSelfRegistration,
  };
}

export async function createUser(params: {
  username: string;
  email?: string;
  password: string;
  display_name: string;
  timezone?: string;
  is_admin?: boolean;
}) {
  return authService.createUserByAdmin(params);
}

export async function listUsers() {
  const users = await usersRepo.listUsersForAdmin(200);
  return users.map((user) => ({
    id: user.id,
    username: user.username,
    email: user.email,
    display_name: user.display_name,
    is_admin: user.is_admin,
    created_at: user.created_at,
    updated_at: user.updated_at,
  }));
}

export async function resetUserPassword(userId: string, password: string) {
  const user = await authRepo.findUserById(userId);
  if (!user) {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'User not found', 404);
  }

  const passwordHash = await authService.hashPassword(password);
  const updated = await authRepo.updateUserPasswordHash(userId, passwordHash);
  if (!updated) {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'User not found', 404);
  }

  // Force re-authentication on all existing sessions after password reset.
  await authRepo.revokeAllTokensForUser(userId);

  return { message: 'Password reset successfully' };
}

export async function deleteUser(userId: string) {
  const status = await usersRepo.deleteUserWithOwnedData(userId);
  if (status === 'not_found') {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'User not found', 404);
  }
  if (status === 'last_admin') {
    throw new AppError(ErrorCodes.CONFLICT, 'Cannot delete the last admin user', 409);
  }
  return { message: 'User deleted successfully' };
}
