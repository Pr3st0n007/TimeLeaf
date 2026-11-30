import { RRule } from "rrule";
import * as repo from "./notifications.repo.js";
import { dispatchPushToUser } from "./ntfy.js";
import { getEvent } from '../events/events.service.js';
import { dispatchCalendarReminders } from './calendar-reminders.service.js';
import { notificationPushTags } from './notification-target.js';
import { getTask } from '../tasks/tasks.service.js';
import { broadcastNotificationChange, shouldDispatchPush } from './notifications.service.js';

const DISPATCH_INTERVAL_MS = 30_000;
const EVENT_REMINDER_LOOKBACK_MS = 7 * 24 * 60 * 60 * 1000;
let dispatchInProgress = false;

function reminderMessage(): { title: string; message: string } {
  return {
    title: "TimeLeaf",
    message: "You have an upcoming reminder",
  };
}

function dueOccurrences(
  reminder: repo.DbDueEventReminder,
  now: Date,
): Date[] {
  const offsetMs = reminder.offset_min * 60_000;
  if (!reminder.recurrence_rule) {
    return reminder.start_at.getTime() - offsetMs <= now.getTime() ? [reminder.start_at] : [];
  }

  try {
    const options = RRule.parseString(reminder.recurrence_rule);
    const rule = new RRule({ ...options, dtstart: reminder.start_at });
    const earliest = new Date(now.getTime() - EVENT_REMINDER_LOOKBACK_MS);
    const latest = new Date(now.getTime() + offsetMs);
    const boundedLatest = reminder.recurrence_until && reminder.recurrence_until < latest
      ? reminder.recurrence_until
      : latest;
    if (boundedLatest < earliest) return [];
    const exceptions = new Set(
      (reminder.recurrence_exceptions ?? []).map((value) => new Date(value).getTime()),
    );
    return rule.between(earliest, boundedLatest, true).filter((occurrence) => {
      return !exceptions.has(occurrence.getTime())
        && occurrence.getTime() - offsetMs <= now.getTime();
    });
  } catch {
    return [];
  }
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

    const now = new Date();
    const reminders = await repo.listEventRemindersForDispatch();
    for (const reminder of reminders) {
      const visibleEvent = await getEvent(reminder.event_id, reminder.user_id).catch(() => null);
      if (!visibleEvent) continue;
      reminder.title = visibleEvent.title;
      for (const occurrence of dueOccurrences(reminder, now)) {
        const triggerAt = new Date(occurrence.getTime() - reminder.offset_min * 60_000);
        const delivery = await repo.claimEventReminderDelivery({
          reminder,
          occurrence_start: occurrence,
          trigger_at: triggerAt,
        });
        if (!delivery) continue;
        broadcastNotificationChange(reminder.user_id);
        try {
          if (!await shouldDispatchPush(reminder.user_id, 'reminder')) {
            await repo.markEventReminderDeliverySent(delivery.id);
            continue;
          }
          if (!await dispatchPushToUser(reminder.user_id, {
            ...reminderMessage(),
            tags: notificationPushTags({
              id: delivery.notification_id ?? undefined,
              user_id: reminder.user_id,
              reference_type: 'event',
              reference_id: reminder.event_id,
              type: 'reminder',
              payload: { offset_min: reminder.offset_min },
              occurrence_start: occurrence,
              trigger_at: triggerAt,
            }),
          })) {
            throw new Error("Push delivery was not accepted by any registered device");
          }
          await repo.markEventReminderDeliverySent(delivery.id);
        } catch {
          await repo.releaseEventReminderDelivery(delivery.id);
        }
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
