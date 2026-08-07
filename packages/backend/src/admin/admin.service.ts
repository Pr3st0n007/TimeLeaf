import { AppError, ErrorCodes } from '@timeleaf/shared';
import * as setupRepo from '../setup/setup.repo.js';
import * as authService from '../auth/auth.service.js';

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
  email: string;
  password: string;
  display_name: string;
  timezone?: string;
  is_admin?: boolean;
}) {
  return authService.createUserByAdmin(params);
}
