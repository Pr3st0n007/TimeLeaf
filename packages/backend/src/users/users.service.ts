import { AppError, ErrorCodes } from '@timeleaf/shared';
import type { DateFormat, Language, TimeFormat, WeekStart } from '@timeleaf/shared';
import * as repo from './users.repo.js';
import { listPeople } from '../people/people.repo.js';

export async function getMe(userId: string) {
  const user = await repo.findUserById(userId);
  if (!user) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'User not found', 404);
  return user;
}

export async function updateMe(
  userId: string,
  params: {
    display_name?: string;
    avatar_url?: string | null;
    timezone?: string;
    use_browser_timezone?: boolean;
    language?: Language;
    date_format?: DateFormat;
    time_format?: TimeFormat;
    week_start?: WeekStart;
  },
) {
  const updated = await repo.updateUser(userId, params);
  if (!updated) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'User not found', 404);
  return updated;
}

export async function searchUsers(userId: string, query: string) {
  if (!query || query.trim().length < 2) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Query must be at least 2 characters', 422);
  }
  const visibleIds = (await listPeople(userId)).map((person) => person.id);
  const users = await repo.searchUsers(query.trim(), visibleIds, 10);
  return users.map((user) => ({ id: user.id, username: user.username, display_name: user.display_name,
    email: user.id === userId ? user.email : null, avatar_url: user.avatar_url }));
}
