import { AppError, ErrorCodes } from '@timeleaf/shared';
import * as repo from './notifications.repo.js';
import { sendPushNotification } from './ntfy.js';

export async function listNotifications(userId: string) {
  return repo.listNotifications(userId);
}

export async function markRead(id: string, userId: string) {
  const notification = await repo.markNotificationRead(id, userId);
  if (!notification) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Notification not found', 404);
  return notification;
}

export async function createAndDispatch(params: Parameters<typeof repo.createNotification>[0]): Promise<Awaited<ReturnType<typeof repo.createNotification>>> {
  const notification = await repo.createNotification(params);

  // Best-effort push notification via ntfy
  let title = 'TimeLeaf';
  let message = 'You have a new notification';
  if (notification.type === 'invite') {
    title = 'Calendar Invite';
    message = 'You have been invited to a shared calendar';
  } else if (notification.type === 'reminder') {
    title = 'Reminder';
    message = 'You have an upcoming event';
  } else if (notification.type === 'update') {
    title = 'Calendar Update';
    message = 'A shared calendar has been updated';
  }

  await sendPushNotification(notification.user_id, { title, message, priority: 3 });

  return notification;
}

