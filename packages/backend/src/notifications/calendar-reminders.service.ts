import { AppError, ErrorCodes } from '@timeleaf/shared';
import { listCalendarsForUser } from '../calendars/calendars.repo.js';
import { getEvent, projectEvents } from '../events/events.service.js';
import { broadcastToUser } from '../sync/sse.js';
import { dispatchPushToUser } from './ntfy.js';
import { formatInTimeZone } from 'date-fns-tz';
import { calendarReminderOccurrences, eventReminderTrigger } from './calendar-reminder-time.js';
import * as repo from './calendar-reminders.repo.js';
import type { CalendarReminderSettings, EventReminderPreference } from './calendar-reminders.schema.js';
import { notificationPushTags } from './notification-target.js';
import { shouldDispatchPush } from './notifications.service.js';
import * as eventReminderRepo from '../events/event-reminders.repo.js';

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
  if (event.visibility !== 'full') {
    throw new AppError(ErrorCodes.FORBIDDEN, 'Full event details required', 403);
  }
  if (value) {
    await eventReminderRepo.saveOverride(eventId, userId, value.mode === 'inherit' ? null : {
      mode: value.mode,
      reminder_offsets: value.reminder_offsets,
      time_of_day: value.time_of_day,
      repeat_minutes: value.repeat_minutes,
    });
    await resumeStoppedOccurrences(event.calendar_id, userId);
  }
  const updated = (await eventReminderRepo.projections([eventId], userId)).get(eventId);
  const override = updated?.personal_reminder_override;
  const reminderOffsets = override?.reminder_offsets ?? [];
  return {
    mode: override?.mode ?? 'inherit',
    days_before: reminderOffsets[0] !== undefined && reminderOffsets[0] % 1440 === 0
      ? reminderOffsets[0] / 1440
      : null,
    reminder_offsets: reminderOffsets,
    time_of_day: override?.time_of_day ?? updated?.effective_reminder.time_of_day ?? '09:00',
    repeat_minutes: override?.repeat_minutes ?? null,
  };
}

function changed(userId: string) {
  broadcastToUser(userId, { type: 'notification_created', payload: { type: 'reminder' } });
}

async function resumeStoppedOccurrences(calendarId: string, userId?: string) {
  const occurrences = await repo.stoppedOccurrences(calendarId, userId);
  const projectionsByUser = new Map(await Promise.all(
    [...new Set(occurrences.map((occurrence) => occurrence.user_id))].map(async (occurrenceUserId) => [
      occurrenceUserId,
      await eventReminderRepo.projections(
        occurrences.filter((occurrence) => occurrence.user_id === occurrenceUserId).map((occurrence) => occurrence.event_id),
        occurrenceUserId,
      ),
    ] as const),
  ));
  const now = new Date();
  for (const occurrence of occurrences) {
    const effective = projectionsByUser.get(occurrence.user_id)?.get(occurrence.event_id)?.effective_reminder;
    if (!effective?.subscription_enabled
      || effective.mode !== 'custom'
      || !new Set<number>(effective.reminder_offsets).has(occurrence.reminder_offset_min)) continue;
    const occurrenceIsUpcoming = occurrence.all_day
      ? formatInTimeZone(occurrence.occurrence_start, occurrence.timezone, 'yyyy-MM-dd')
        >= formatInTimeZone(now, occurrence.timezone, 'yyyy-MM-dd')
      : occurrence.occurrence_start > now;
    if (!occurrenceIsUpcoming) continue;
    const trigger = eventReminderTrigger(occurrence.occurrence_start, occurrence.all_day, occurrence.reminder_offset_min, {
      time_of_day: effective.time_of_day,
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
    const from = new Date(subscription.scanned_through.getTime() - 9 * 86_400_000);
    const current = candidateFromByCalendar.get(subscription.calendar_id);
    if (!current || from < current) candidateFromByCalendar.set(subscription.calendar_id, from);
  }
  const eventsByCalendar = new Map(await Promise.all([...candidateFromByCalendar].map(async ([calendarId, from]) => [
    calendarId,
    await repo.events(calendarId, from, candidateTo),
  ] as const)));

  for (const subscription of eligibleSubscriptions) {
    const from = new Date(subscription.scanned_through.getTime() - 9 * 86_400_000);
    const events = (eventsByCalendar.get(subscription.calendar_id) ?? []).filter((event) =>
      event.recurrence_rule !== null || (event.start_at >= from && event.start_at <= candidateTo));
    const [visibleEvents, configurations] = await Promise.all([
      projectEvents(events, subscription.user_id),
      eventReminderRepo.projections(events.map((event) => event.id), subscription.user_id),
    ]);
    const visibleIds = new Set(visibleEvents.map((event) => event.id));
    for (const event of events) {
      if (!visibleIds.has(event.id)) continue;
      const timing = configurations.get(event.id)?.effective_reminder;
      if (!timing?.subscription_enabled || timing.mode !== 'custom' || timing.reminder_offsets.length === 0) continue;
      let occurrences: Date[];
      try { occurrences = calendarReminderOccurrences(event, from, candidateTo); } catch { continue; }
      for (const occurrence of occurrences) {
        for (const offsetMinutes of timing.reminder_offsets) {
          const originalTrigger = eventReminderTrigger(occurrence, event.all_day, offsetMinutes, {
            time_of_day: timing.time_of_day,
            timezone: subscription.timezone,
          });
          const upcomingAtActivation = event.all_day
            ? formatInTimeZone(occurrence, subscription.timezone, 'yyyy-MM-dd') >= formatInTimeZone(subscription.activated_at, subscription.timezone, 'yyyy-MM-dd')
            : occurrence >= subscription.activated_at;
          const trigger = originalTrigger < subscription.activated_at && upcomingAtActivation
            ? subscription.activated_at : originalTrigger;
          if (trigger <= now && trigger >= subscription.activated_at) {
            await repo.createOccurrence(subscription.user_id, event.id, occurrence, trigger, offsetMinutes);
          }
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
      const timing = (await eventReminderRepo.projections([event.id], notification.user_id)).get(event.id)?.effective_reminder;
      if (!timing?.subscription_enabled || timing.mode !== 'custom'
        || !new Set<number>(timing.reminder_offsets).has(notification.reminder_offset_min)) {
        await repo.stopDelivery(notification.id, notification.delivery_claimed_at, true);
        continue;
      }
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