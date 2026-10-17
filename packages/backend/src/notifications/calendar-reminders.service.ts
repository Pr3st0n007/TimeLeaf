import { AppError, ErrorCodes } from '@timeleaf/shared';
import { listCalendarsForUser } from '../calendars/calendars.repo.js';
import { getEvent } from '../events/events.service.js';
import { broadcastToUser } from '../sync/sse.js';
import { dispatchPushToUser } from './ntfy.js';
import { formatInTimeZone } from 'date-fns-tz';
import { calendarReminderOccurrences, calendarReminderTrigger } from './calendar-reminder-time.js';
import * as repo from './calendar-reminders.repo.js';
import type { CalendarReminderSettings, EventReminderPreference } from './calendar-reminders.schema.js';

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
  return settings;
}

export async function subscribe(calendarId: string, userId: string, enabled: boolean, timezone: string) {
  await assertCalendar(calendarId, userId);
  await repo.saveSubscription(calendarId, userId, enabled, timezone);
  changed(userId);
  return { enabled, timezone };
}

export async function preference(eventId: string, userId: string, value?: EventReminderPreference) {
  const event = await getEvent(eventId, userId);
  await assertCalendar(event.calendar_id, userId);
  if (value) await repo.savePreference(eventId, userId, value);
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
  for (const subscription of await repo.subscriptions()) {
    const allowed = await assertCalendar(subscription.calendar_id, subscription.user_id).catch(() => null);
    if (!allowed) continue;
    for (const event of await repo.events(subscription.calendar_id)) {
      const timing = await effective(event.id, subscription.calendar_id, subscription.user_id);
      if (!timing) continue;
      const visible = await getEvent(event.id, subscription.user_id).catch(() => null);
      if (!visible) continue;
      const from = new Date(subscription.scanned_through.getTime() - 2 * 86_400_000);
      const to = new Date(now.getTime() + (timing.days_before + 2) * 86_400_000);
      let occurrences: Date[];
      try { occurrences = calendarReminderOccurrences(event, from, to); } catch { continue; }
      for (const occurrence of occurrences) {
        const originalTrigger = calendarReminderTrigger(occurrence, event.all_day, timing);
        const upcomingAtActivation = event.all_day
          ? occurrence.toISOString().slice(0, 10) >= formatInTimeZone(subscription.activated_at, timing.timezone, 'yyyy-MM-dd')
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
        await repo.stopDelivery(notification.id);
        continue;
      }
      const timing = await effective(event.id, event.calendar_id, notification.user_id);
      if (!timing) { await repo.stopDelivery(notification.id); continue; }
      const source = (await repo.events(event.calendar_id)).find((item) => item.id === event.id);
      if (!source || calendarReminderOccurrences(source, notification.occurrence_start, notification.occurrence_start).length === 0) {
        await repo.stopDelivery(notification.id);
        continue;
      }
      changed(notification.user_id);
      const success = await dispatchPushToUser(notification.user_id, { title: 'TimeLeaf', message: event.title });
      await repo.finishDelivery(notification.id, timing.repeat_minutes, success);
    } catch {
      await repo.finishDelivery(notification.id, null, false);
    }
  }
}