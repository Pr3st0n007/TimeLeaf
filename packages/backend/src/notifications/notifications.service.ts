import { AppError, ErrorCodes } from '@timeleaf/shared';
import * as repo from './notifications.repo.js';

export async function listNotifications(userId: string) {
  return repo.listNotifications(userId);
}

export async function markRead(id: string, userId: string) {
  const notification = await repo.markNotificationRead(id, userId);
  if (!notification) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Notification not found', 404);
  return notification;
}
