import * as repo from "./notifications.repo.js";
import { dispatchPushToUser } from "./ntfy.js";
import { getEvent } from '../events/events.service.js';
import { dispatchCalendarReminders } from './calendar-reminders.service.js';
import { notificationPushTags } from './notification-target.js';
import { getTask } from '../tasks/tasks.service.js';
import { broadcastNotificationChange, shouldDispatchPush } from './notifications.service.js';

const DISPATCH_INTERVAL_MS = 30_000;
let dispatchInProgress = false;

function reminderMessage(): { title: string; message: string } {
  return {
    title: "TimeLeaf",
    message: "You have an upcoming reminder",
  };
}

export async function dispatchDueNotifications(): Promise<void> {
  if (dispatchInProgress) return;
  dispatchInProgress = true;
  try {
    await dispatchCalendarReminders();
    const dueNotifications = await repo.listDueNotifications();
    for (const candidate of dueNotifications) {
      const notification = await repo.claimNotificationDelivery(candidate.id);
      if (!notification) continue;
      broadcastNotificationChange(notification.user_id, notification);
      try {
        const visibleEvent = notification.reference_type === 'event'
          ? await getEvent(notification.reference_id, notification.user_id).catch(() => null)
          : null;
        const visibleTask = notification.reference_type === 'task'
          ? await getTask(notification.reference_id, notification.user_id).catch(() => null)
          : null;
        if (notification.reference_type === 'event' && !visibleEvent) {
          await repo.markNotificationSent(notification.id);
          continue;
        }
        if (notification.reference_type === 'task' && !visibleTask) {
          await repo.markNotificationSent(notification.id);
          continue;
        }
        if (!await shouldDispatchPush(notification.user_id, notification.type)) {
          await repo.markNotificationSent(notification.id);
          continue;
        }
        if (!await dispatchPushToUser(notification.user_id, {
          ...reminderMessage(),
          tags: notificationPushTags(notification),
        })) {
          throw new Error("Push delivery was not accepted by any registered device");
        }
        await repo.markNotificationSent(notification.id);
      } catch {
        await repo.releaseNotificationDelivery(notification.id);
      }
    }

  } finally {
    dispatchInProgress = false;
  }
}

export function startNotificationDispatcher(): () => void {
  const runSafely = () => {
    void dispatchDueNotifications().catch(() => undefined);
  };
  const timer = setInterval(runSafely, DISPATCH_INTERVAL_MS);
  runSafely();
  return () => clearInterval(timer);
}
