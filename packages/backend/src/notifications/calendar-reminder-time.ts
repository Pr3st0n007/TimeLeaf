import { fromZonedTime } from 'date-fns-tz';
import { RRule } from 'rrule';

export interface CalendarReminderTiming {
  days_before: number;
  time_of_day: string;
  timezone: string;
}

export function calendarReminderTrigger(occurrence: Date, allDay: boolean, timing: CalendarReminderTiming): Date {
  if (!allDay) return new Date(occurrence.getTime() - timing.days_before * 86_400_000);
  const date = new Date(occurrence);
  date.setUTCDate(date.getUTCDate() - timing.days_before);
  return fromZonedTime(`${date.toISOString().slice(0, 10)}T${timing.time_of_day}:00`, timing.timezone);
}

export function calendarReminderOccurrences(event: {
  start_at: Date;
  recurrence_rule: string | null;
  recurrence_until: Date | null;
  recurrence_exceptions: Date[];
}, from: Date, to: Date): Date[] {
  if (!event.recurrence_rule) return event.start_at >= from && event.start_at <= to ? [event.start_at] : [];
  const rule = new RRule({ ...RRule.parseString(event.recurrence_rule), dtstart: event.start_at });
  const end = event.recurrence_until && event.recurrence_until < to ? event.recurrence_until : to;
  if (end < from) return [];
  const exceptions = new Set(event.recurrence_exceptions.map((date) => new Date(date).getTime()));
  return rule.between(from, end, true).filter((date) => !exceptions.has(date.getTime()));
}