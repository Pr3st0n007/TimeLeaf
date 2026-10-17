import argon2 from 'argon2';
import { AppError, ErrorCodes } from '@timeleaf/shared';
import type { Language } from '@timeleaf/shared';
import type { AuthTokens } from '../auth/auth.service.js';
import * as setupRepo from './setup.repo.js';
import * as authRepo from '../auth/auth.repo.js';
import { issueLoginTokensForUser, normalizeEmail, normalizeUsername } from '../auth/auth.service.js';
import { personalCalendarName } from '../calendars/personal-calendar.js';

const ARGON2_OPTIONS = {
  type: argon2.argon2id,
  memoryCost: 65536,
  timeCost: 3,
};

export async function getSetupStatus() {
  const state = await setupRepo.getSystemState();
  return {
    needs_setup: !state.setup_completed,
    allow_self_registration: state.allow_self_registration,
  };
}

export async function assertSelfRegistrationAllowed(): Promise<void> {
  const state = await setupRepo.getSystemState();
  if (!state.setup_completed) {
    throw new AppError(ErrorCodes.FORBIDDEN, 'Initial setup is required before registration', 403);
  }
  if (!state.allow_self_registration) {
    throw new AppError(ErrorCodes.FORBIDDEN, 'Self-registration is disabled by an administrator', 403);
  }
}

export async function bootstrap(params: {
  username: string;
  email?: string;
  password: string;
  display_name: string;
  timezone: string;
  language: Language;
  calendar_color: string;
  allow_self_registration: boolean;
  userAgent: string | null;
  ipAddr: string | null;
}): Promise<{ user: Omit<authRepo.DbUser, 'password_hash'>; tokens: AuthTokens }> {
  const username = normalizeUsername(params.username);
  const existing = await authRepo.findUserByUsername(username);
  if (existing) {
    throw new AppError(ErrorCodes.CONFLICT, 'Username already registered', 409);
  }

  const email = params.email ? normalizeEmail(params.email) : null;

  const password_hash = await argon2.hash(params.password, ARGON2_OPTIONS);

  let user: authRepo.DbUser;
  try {
    const created = await setupRepo.bootstrapInitialSetup({
      username,
      email,
      password_hash,
      display_name: params.display_name,
      timezone: params.timezone,
      language: params.language,
      calendar_name: personalCalendarName(params.display_name, params.language),
      calendar_color: params.calendar_color,
      allow_self_registration: params.allow_self_registration,
    });
    user = created.user;
  } catch (error) {
    if (error instanceof Error && error.message === 'SETUP_ALREADY_COMPLETED') {
      throw new AppError(ErrorCodes.CONFLICT, 'Initial setup is already completed', 409);
    }
    throw error;
  }

  const tokens = await issueLoginTokensForUser(user.id, user.username, params.userAgent, params.ipAddr);
  const { password_hash: _, ...safeUser } = user;
  return { user: safeUser, tokens };
}
