import { fromZonedTime } from 'date-fns-tz';
import { RRule } from 'rrule';

const MAX_CALENDAR_REMINDER_OCCURRENCES = 5_000;

export interface CalendarReminderTiming {
  days_before: number;
  time_of_day: string;
  timezone: string;
}

export function calendarReminderTrigger(occurrence: Date, allDay: boolean, timing: CalendarReminderTiming): Date {
  if (!allDay) return new Date(occurrence.getTime() - timing.days_before * 86_400_000);
  const [year, month, day] = occurrence.toISOString().slice(0, 10).split('-').map(Number);
  const date = new Date(Date.UTC(year, month - 1, day - timing.days_before));
  return fromZonedTime(`${date.toISOString().slice(0, 10)}T${timing.time_of_day}:00`, timing.timezone);
}

export function calendarReminderOccurrences(event: {
  start_at: Date;
  recurrence_rule: string | null;
  recurrence_until: Date | null;
  recurrence_exceptions: Date[] | null;
  all_day?: boolean;
}, from: Date, to: Date): Date[] {
  if (!event.recurrence_rule) return event.start_at >= from && event.start_at <= to ? [event.start_at] : [];
  const options = RRule.parseString(event.recurrence_rule);
  if (options.freq === undefined || options.freq > RRule.DAILY || options.byminute != null || options.bysecond != null) {
    throw new RangeError('Calendar reminders do not support sub-daily recurrence rules');
  }
  const rule = new RRule({ ...options, dtstart: event.start_at });
  const until = event.recurrence_until;
  const end = until && until < to ? until : to;
  if (end < from) return [];
  let exceededLimit = false;
  const occurrences = rule.between(from, end, true, (_date, index) => {
    if (index >= MAX_CALENDAR_REMINDER_OCCURRENCES) {
      exceededLimit = true;
      return false;
    }
    return true;
  });
  if (exceededLimit) throw new RangeError('Calendar reminder recurrence exceeds the occurrence limit');
  const exceptions = new Set((event.recurrence_exceptions ?? []).map((date) => new Date(date).getTime()));
  return occurrences.filter((date) => !exceptions.has(date.getTime()));
}