import { formatInTimeZone, fromZonedTime } from 'date-fns-tz';
import { RRule } from 'rrule';

const MAX_CALENDAR_REMINDER_OCCURRENCES = 5_000;

export interface CalendarReminderTiming {
  days_before: number;
  time_of_day: string;
  timezone: string;
}

export function calendarReminderTrigger(occurrence: Date, allDay: boolean, timing: CalendarReminderTiming): Date {
  if (!allDay) return new Date(occurrence.getTime() - timing.days_before * 86_400_000);
  const [year, month, day] = formatInTimeZone(occurrence, timing.timezone, 'yyyy-MM-dd').split('-').map(Number);
  const date = new Date(Date.UTC(year, month - 1, day - timing.days_before));
  return fromZonedTime(`${date.toISOString().slice(0, 10)}T${timing.time_of_day}:00`, timing.timezone);
}

export function calendarReminderOccurrences(event: {
  start_at: Date;
  recurrence_rule: string | null;
  recurrence_until: Date | null;
  recurrence_exceptions: Date[] | null;
  all_day?: boolean;
}, from: Date, to: Date, timezone?: string): Date[] {
  if (!event.recurrence_rule) return event.start_at >= from && event.start_at <= to ? [event.start_at] : [];
  const wallDate = event.all_day && timezone
    ? (date: Date) => new Date(`${formatInTimeZone(date, timezone, 'yyyy-MM-dd')}T00:00:00.000Z`)
    : (date: Date) => date;
  const wallUntilDate = (date: Date) => {
    if (
      event.all_day &&
      timezone &&
      date.getUTCHours() === 23 &&
      date.getUTCMinutes() === 59 &&
      date.getUTCSeconds() === 59
    ) {
      return new Date(`${date.toISOString().slice(0, 10)}T00:00:00.000Z`);
    }
    return wallDate(date);
  };
  const options = RRule.parseString(event.recurrence_rule);
  if (options.freq === undefined || options.freq > RRule.DAILY || options.byminute != null || options.bysecond != null) {
    throw new RangeError('Calendar reminders do not support sub-daily recurrence rules');
  }
  const start = wallDate(event.start_at);
  const rangeStart = wallDate(from);
  const rangeEnd = wallDate(to);
  if (options.until) options.until = wallUntilDate(options.until);
  const rule = new RRule({ ...options, dtstart: start });
  const until = event.recurrence_until ? wallUntilDate(event.recurrence_until) : null;
  const end = until && until < rangeEnd ? until : rangeEnd;
  if (end < rangeStart) return [];
  let exceededLimit = false;
  const occurrences = rule.between(rangeStart, end, true, (_date, index) => {
    if (index >= MAX_CALENDAR_REMINDER_OCCURRENCES) {
      exceededLimit = true;
      return false;
    }
    return true;
  });
  if (exceededLimit) throw new RangeError('Calendar reminder recurrence exceeds the occurrence limit');
  if (event.all_day && timezone) {
    const exceptions = new Set((event.recurrence_exceptions ?? [])
      .map((date) => formatInTimeZone(date, timezone, 'yyyy-MM-dd')));
    return occurrences
      .filter((date) => !exceptions.has(date.toISOString().slice(0, 10)))
      .map((date) => fromZonedTime(`${date.toISOString().slice(0, 10)}T00:00:00`, timezone));
  }
  const exceptions = new Set((event.recurrence_exceptions ?? []).map((date) => new Date(date).getTime()));
  return occurrences.filter((date) => !exceptions.has(date.getTime()));
}