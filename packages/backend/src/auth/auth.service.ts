import crypto from 'crypto';
import argon2 from 'argon2';
import jwt from 'jsonwebtoken';
import { config } from '../config.js';
import { AppError, ErrorCodes } from '@timeleaf/shared';
import type { Language } from '@timeleaf/shared';
import * as repo from './auth.repo.js';
import { personalCalendarName } from '../calendars/personal-calendar.js';

const ARGON2_OPTIONS = {
  type: argon2.argon2id,
  memoryCost: 65536,
  timeCost: 3,
};

// Reuse of a just-rotated token within this window is treated as a benign
// concurrent refresh (e.g. two browser tabs), not as token theft.
const ROTATION_GRACE_MS = 30_000;

function hashToken(token: string): string {
  return crypto.createHash('sha256').update(token).digest('hex');
}

export function normalizeEmail(email: string): string {
  return email.trim().toLowerCase();
}

export function normalizeUsername(username: string): string {
  return username.trim().toLowerCase();
}

function generateAccessToken(userId: string, username: string): string {
  return jwt.sign({ sub: userId, username }, config.JWT_PRIVATE_KEY, {
    algorithm: 'RS256',
    expiresIn: config.JWT_ACCESS_EXPIRY,
  });
}

export interface AuthTokens {
  access_token: string;
  refresh_token: string;
  expires_in: number;
}

export async function hashPassword(password: string): Promise<string> {
  return argon2.hash(password, ARGON2_OPTIONS);
}

export async function register(params: {
  username: string;
  email?: string;
  password: string;
  display_name: string;
  timezone?: string;
  language?: Language;
  userAgent?: string | null;
  ipAddr?: string | null;
}): Promise<{ user: Omit<repo.DbUser, 'password_hash'>; tokens: AuthTokens }> {
  const user = await createUserAccount({
    username: params.username,
    email: params.email,
    password: params.password,
    display_name: params.display_name,
    timezone: params.timezone,
    language: params.language,
    is_admin: false,
  });
  const tokens = await issueTokens(user.id, user.username, params.userAgent ?? null, params.ipAddr ?? null);
  const { password_hash: _, ...safeUser } = user;
  return { user: safeUser, tokens };
}

export async function createUserAccount(params: {
  username: string;
  email?: string;
  password: string;
  display_name: string;
  timezone?: string;
  language?: Language;
  is_admin?: boolean;
}): Promise<repo.DbUser> {
  const normalizedUsername = normalizeUsername(params.username);
  const existing = await repo.findUserByUsername(normalizedUsername);
  if (existing) {
    throw new AppError(ErrorCodes.CONFLICT, 'Username already registered', 409);
  }

  const normalizedEmail = params.email ? normalizeEmail(params.email) : null;
  const password_hash = await hashPassword(params.password);
  return repo.createUser({
    username: normalizedUsername,
    email: normalizedEmail,
    password_hash,
    display_name: params.display_name,
    timezone: params.timezone ?? 'UTC',
    language: params.language ?? 'en',
    is_admin: params.is_admin ?? false,
    personal_calendar_name: personalCalendarName(params.display_name, params.language ?? 'en'),
  });
}

export async function createUserByAdmin(params: {
  username: string;
  email?: string;
  password: string;
  display_name: string;
  timezone?: string;
  language?: Language;
  is_admin?: boolean;
}): Promise<Omit<repo.DbUser, 'password_hash'>> {
  const user = await createUserAccount(params);
  const { password_hash: _, ...safeUser } = user;
  return safeUser;
}

export async function login(
  username: string,
  password: string,
  userAgent: string | null,
  ipAddr: string | null,
): Promise<{ user: Omit<repo.DbUser, 'password_hash'>; tokens: AuthTokens }> {
  const user = await repo.findUserByLoginIdentifier(normalizeUsername(username));
  if (!user) {
    throw new AppError(ErrorCodes.UNAUTHORIZED, 'Invalid credentials', 401);
  }
  const valid = await argon2.verify(user.password_hash, password);
  if (!valid) {
    throw new AppError(ErrorCodes.UNAUTHORIZED, 'Invalid credentials', 401);
  }
  const tokens = await issueTokens(user.id, user.username, userAgent, ipAddr);
  const { password_hash: _, ...safeUser } = user;
  return { user: safeUser, tokens };
}

export async function refresh(
  rawToken: string,
  userAgent: string | null,
  ipAddr: string | null,
): Promise<AuthTokens> {
  const hash = hashToken(rawToken);
  const stored = await repo.findRefreshToken(hash);

  if (!stored) {
    throw new AppError(ErrorCodes.UNAUTHORIZED, 'Invalid refresh token', 401);
  }

  if (stored.revoked_at !== null) {
    const revokedAgoMs = Date.now() - new Date(stored.revoked_at).getTime();
    const isBenignConcurrentRotation =
      stored.replaced_by_token_id !== null && revokedAgoMs < ROTATION_GRACE_MS;
    if (!isBenignConcurrentRotation) {
      // Replay attack detected - revoke entire family
      await repo.revokeAllTokensForUser(stored.user_id);
      throw new AppError(ErrorCodes.UNAUTHORIZED, 'Refresh token reuse detected', 401);
    }
  }

  if (new Date(stored.expires_at) < new Date()) {
    throw new AppError(ErrorCodes.UNAUTHORIZED, 'Refresh token expired', 401);
  }

  const user = await repo.findUserById(stored.user_id);
  if (!user) {
    throw new AppError(ErrorCodes.UNAUTHORIZED, 'User not found', 401);
  }

  const tokens = await issueTokens(user.id, user.username, userAgent, ipAddr);
  if (stored.revoked_at === null) {
    const newHash = hashToken(tokens.refresh_token);
    const newToken = await repo.findRefreshToken(newHash);
    await repo.revokeRefreshToken(stored.id, newToken?.id);
  }

  return tokens;
}

export async function logout(rawToken: string): Promise<void> {
  const hash = hashToken(rawToken);
  const stored = await repo.findRefreshToken(hash);
  if (stored && !stored.revoked_at) {
    await repo.revokeRefreshToken(stored.id);
  }
}

async function issueTokens(
  userId: string,
  username: string,
  userAgent: string | null,
  ipAddr: string | null,
): Promise<AuthTokens> {
  const access_token = generateAccessToken(userId, username);
  const rawRefresh = crypto.randomUUID() + crypto.randomUUID();
  const tokenHash = hashToken(rawRefresh);
  const expiresAt = new Date(Date.now() + config.JWT_REFRESH_EXPIRY * 1000);
  await repo.createRefreshToken({
    user_id: userId,
    token_hash: tokenHash,
    expires_at: expiresAt,
    user_agent: userAgent,
    ip_addr: ipAddr,
  });
  return {
    access_token,
    refresh_token: rawRefresh,
    expires_in: config.JWT_ACCESS_EXPIRY,
  };
}

export async function issueLoginTokensForUser(
  userId: string,
  username: string,
  userAgent: string | null,
  ipAddr: string | null,
): Promise<AuthTokens> {
  return issueTokens(userId, username, userAgent, ipAddr);
}
