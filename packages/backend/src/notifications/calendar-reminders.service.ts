import { AppError, ErrorCodes } from '@timeleaf/shared';
import { listCalendarsForUser } from '../calendars/calendars.repo.js';
import { getEvent, projectEvents } from '../events/events.service.js';
import { broadcastToUser } from '../sync/sse.js';
import { dispatchPushToUser } from './ntfy.js';
import { formatInTimeZone } from 'date-fns-tz';
import { calendarReminderOccurrences, calendarReminderTrigger } from './calendar-reminder-time.js';
import * as repo from './calendar-reminders.repo.js';
import type { CalendarReminderSettings, EventReminderPreference } from './calendar-reminders.schema.js';
import { notificationPushTags } from './notification-target.js';
import { shouldDispatchPush } from './notifications.service.js';

async function assertCalendar(calendarId: string, userId: string, owner = false) {
  const calendar = (await listCalendarsForUser(userId)).find((item) => item.id === calendarId);
  if (!calendar || (owner && calendar.role !== 'owner')) throw new AppError(ErrorCodes.FORBIDDEN, 'Access denied', 403);
  return calendar;
}

export async function settings(calendarId: string, userId: string) {
  await assertCalendar(calendarId, userId);
  return { defaults: await repo.getSettings(calendarId), subscription: await repo.getSubscription(calendarId, userId) };
}

export async function saveSettings(calendarId: string, userId: string, settings: CalendarReminderSettings) {
  await assertCalendar(calendarId, userId, true);
  await repo.saveSettings(calendarId, settings);
  await resumeStoppedOccurrences(calendarId);
  return settings;
}

export async function subscribe(calendarId: string, userId: string, enabled: boolean, timezone: string) {
  await assertCalendar(calendarId, userId);
  await repo.saveSubscription(calendarId, userId, enabled, timezone);
  if (enabled) await resumeStoppedOccurrences(calendarId, userId);
  changed(userId);
  return { enabled, timezone };
}

export async function preference(eventId: string, userId: string, value?: EventReminderPreference) {
  const event = await getEvent(eventId, userId);
  await assertCalendar(event.calendar_id, userId);
  if (value) {
    await repo.savePreference(eventId, userId, value);
    await resumeStoppedOccurrences(event.calendar_id, userId);
  }
  return repo.getPreference(eventId, userId);
}

async function effective(eventId: string, calendarId: string, userId: string) {
  const subscription = await repo.getSubscription(calendarId, userId);
  if (!subscription.enabled) return null;
  const override = await repo.getPreference(eventId, userId);
  if (override.mode === 'off') return null;
  const settings = override.mode === 'custom' ? override : await repo.getSettings(calendarId);
  return settings.days_before === null ? null : { ...settings, days_before: settings.days_before, timezone: subscription.timezone };
}

function changed(userId: string) {
  broadcastToUser(userId, { type: 'notification_created', payload: { type: 'reminder' } });
}

async function resumeStoppedOccurrences(calendarId: string, userId?: string) {
  const occurrences = await repo.stoppedOccurrences(calendarId, userId);
  for (const occurrence of occurrences) {
    const trigger = calendarReminderTrigger(occurrence.occurrence_start, occurrence.all_day, {
      days_before: occurrence.days_before,
      time_of_day: occurrence.time_of_day,
      timezone: occurrence.timezone,
    });
    await repo.resumeOccurrence(occurrence.id, trigger);
  }
}

export async function act(id: string, userId: string, until: Date | null) {
  const occurrence = await repo.findOccurrence(id, userId);
  if (!occurrence) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Reminder not found', 404);
  const event = await getEvent(occurrence.reference_id, userId);
  await assertCalendar(event.calendar_id, userId);
  await repo.actOnOccurrence(id, userId, until);
  changed(userId);
  return { success: true };
}

export async function dispatchCalendarReminders() {
  const now = new Date();
  const subscriptions = await repo.subscriptions();
  const calendarsByUser = new Map<string, Set<string>>();
  const eligibleSubscriptions = [];
  for (const subscription of subscriptions) {
    if (!calendarsByUser.has(subscription.user_id)) {
      const calendars = await listCalendarsForUser(subscription.user_id);
      calendarsByUser.set(subscription.user_id, new Set(calendars.map((calendar) => calendar.id)));
    }
    if (calendarsByUser.get(subscription.user_id)?.has(subscription.calendar_id)) {
      eligibleSubscriptions.push(subscription);
    }
  }
  for (const subscription of eligibleSubscriptions) {
    await resumeStoppedOccurrences(subscription.calendar_id, subscription.user_id);
  }

  const candidateTo = new Date(now.getTime() + 367 * 86_400_000);
  const candidateFromByCalendar = new Map<string, Date>();
  for (const subscription of eligibleSubscriptions) {
    const from = new Date(subscription.scanned_through.getTime() - 2 * 86_400_000);
    const current = candidateFromByCalendar.get(subscription.calendar_id);
    if (!current || from < current) candidateFromByCalendar.set(subscription.calendar_id, from);
  }
  const eventsByCalendar = new Map(await Promise.all([...candidateFromByCalendar].map(async ([calendarId, from]) => [
    calendarId,
    await repo.events(calendarId, from, candidateTo),
  ] as const)));

  for (const subscription of eligibleSubscriptions) {
    const from = new Date(subscription.scanned_through.getTime() - 2 * 86_400_000);
    const events = (eventsByCalendar.get(subscription.calendar_id) ?? []).filter((event) =>
      event.recurrence_rule !== null || (event.start_at >= from && event.start_at <= candidateTo));
    const [visibleEvents, configurations] = await Promise.all([
      projectEvents(events, subscription.user_id),
      repo.dispatchConfigurations(subscription.calendar_id, subscription.user_id, events.map((event) => event.id)),
    ]);
    const visibleIds = new Set(visibleEvents.map((event) => event.id));
    for (const event of events) {
      if (!visibleIds.has(event.id)) continue;
      const timing = configurations.get(event.id);
      if (!timing) continue;
      const to = new Date(now.getTime() + (timing.days_before + 2) * 86_400_000);
      let occurrences: Date[];
      try { occurrences = calendarReminderOccurrences(event, from, to); } catch { continue; }
      for (const occurrence of occurrences) {
        const originalTrigger = calendarReminderTrigger(occurrence, event.all_day, timing);
        const upcomingAtActivation = event.all_day
          ? formatInTimeZone(occurrence, timing.timezone, 'yyyy-MM-dd') >= formatInTimeZone(subscription.activated_at, timing.timezone, 'yyyy-MM-dd')
          : occurrence >= subscription.activated_at;
        const trigger = originalTrigger < subscription.activated_at && upcomingAtActivation
          ? subscription.activated_at : originalTrigger;
        if (trigger <= now && trigger >= subscription.activated_at) {
          await repo.createOccurrence(subscription.user_id, event.id, occurrence, trigger);
        }
      }
    }
    await repo.advanceScan(subscription.calendar_id, subscription.user_id, now);
  }

  for (const notification of await repo.claimDue()) {
    try {
      const event = await getEvent(notification.reference_id, notification.user_id).catch(() => null);
      if (!event || event.status === 'cancelled' || !await assertCalendar(event.calendar_id, notification.user_id).catch(() => null)) {
        await repo.stopDelivery(notification.id, notification.delivery_claimed_at);
        continue;
      }
      const timing = await effective(event.id, event.calendar_id, notification.user_id);
      if (!timing) { await repo.stopDelivery(notification.id, notification.delivery_claimed_at, true); continue; }
      if (calendarReminderOccurrences(event, notification.occurrence_start, notification.occurrence_start).length === 0) {
        await repo.stopDelivery(notification.id, notification.delivery_claimed_at);
        continue;
      }
      await repo.deliverClaimed(notification.id, notification.delivery_claimed_at, timing.repeat_minutes, async () => {
        changed(notification.user_id);
        if (!await shouldDispatchPush(notification.user_id, 'reminder')) return true;
        return dispatchPushToUser(notification.user_id, {
          title: 'TimeLeaf',
          message: 'You have an upcoming reminder',
          tags: notificationPushTags({
            id: notification.id,
            user_id: notification.user_id,
            reference_type: 'event',
            reference_id: notification.reference_id,
            type: 'reminder',
            occurrence_start: notification.occurrence_start,
          }),
        });
      });
    } catch {
      await repo.finishDelivery(notification.id, null, false, notification.delivery_claimed_at);
    }
  }
}