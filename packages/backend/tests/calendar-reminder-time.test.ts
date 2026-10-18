import { describe, it, expect } from '@jest/globals';
import { formatInTimeZone } from 'date-fns-tz';
import { calendarReminderTrigger, calendarReminderOccurrences } from '../src/notifications/calendar-reminder-time.js';

describe('calendar reminder timing', () => {
  it('uses the preceding calendar day at the personal local time across DST', () => {
    const timing = { days_before: 1, time_of_day: '09:00', timezone: 'Europe/Berlin' };
    expect(calendarReminderTrigger(new Date('2026-10-26T00:00:00Z'), true, timing).toISOString())
      .toBe('2026-10-25T08:00:00.000Z');
    expect(calendarReminderTrigger(new Date('2026-03-30T00:00:00Z'), true, timing).toISOString())
      .toBe('2026-03-29T07:00:00.000Z');
  });

  it('uses the reminder timezone date for all-day events created at local midnight', () => {
    const timing = { days_before: 1, time_of_day: '09:00', timezone: 'Europe/Berlin' };
    expect(calendarReminderTrigger(new Date('2026-07-14T22:00:00Z'), true, timing).toISOString())
      .toBe('2026-07-14T07:00:00.000Z');
  });

  it('uses the event time for timed appointments', () => {
    expect(calendarReminderTrigger(new Date('2026-10-26T14:30:00Z'), false, {
      days_before: 1, time_of_day: '09:00', timezone: 'Europe/Berlin',
    }).toISOString()).toBe('2026-10-25T14:30:00.000Z');
  });

  it('keeps yearly occurrences separate and excludes cancelled occurrences', () => {
    const event = {
      start_at: new Date('2020-10-26T00:00:00Z'), recurrence_rule: 'FREQ=YEARLY',
      recurrence_until: null, recurrence_exceptions: [new Date('2026-10-26T00:00:00Z')],
    };
    expect(calendarReminderOccurrences(event, new Date('2026-01-01'), new Date('2028-01-01')))
      .toEqual([new Date('2027-10-26T00:00:00Z')]);
  });

  it('preserves the local date of recurring all-day events across DST', () => {
    const event = {
      start_at: new Date('2025-10-25T22:00:00Z'),
      recurrence_rule: 'FREQ=YEARLY',
      recurrence_until: null,
      recurrence_exceptions: null,
      all_day: true,
    };
    const [occurrence] = calendarReminderOccurrences(
      event,
      new Date('2026-10-25T00:00:00Z'),
      new Date('2026-10-27T00:00:00Z'),
      'Europe/Berlin',
    );
    const timing = { days_before: 1, time_of_day: '09:00', timezone: 'Europe/Berlin' };

    expect(formatInTimeZone(occurrence, timing.timezone, 'yyyy-MM-dd')).toBe('2026-10-26');
    expect(formatInTimeZone(calendarReminderTrigger(occurrence, true, timing), timing.timezone, 'yyyy-MM-dd'))
      .toBe('2026-10-25');
  });

  it('keeps all-day recurrence UNTIL inclusive without shifting it to the next local day', () => {
    const event = {
      start_at: new Date('2025-10-24T22:00:00Z'),
      recurrence_rule: 'FREQ=DAILY;UNTIL=20261025T235959Z',
      recurrence_until: new Date('2026-10-25T23:59:59Z'),
      recurrence_exceptions: null,
      all_day: true,
    };

    expect(calendarReminderOccurrences(
      event,
      new Date('2026-10-25T00:00:00Z'),
      new Date('2026-10-27T00:00:00Z'),
      'Europe/Berlin',
    )).toEqual([new Date('2026-10-24T22:00:00.000Z')]);
  });

  it('rejects sub-daily and high-expansion recurrence rules before expansion', () => {
    const event = {
      start_at: new Date('2026-01-01T00:00:00Z'),
      recurrence_rule: 'FREQ=MINUTELY',
      recurrence_until: null,
      recurrence_exceptions: null,
    };
    const range = [new Date('2026-01-01T00:00:00Z'), new Date('2027-01-01T00:00:00Z')] as const;

    expect(() => calendarReminderOccurrences(event, ...range)).toThrow('do not support sub-daily');
    expect(() => calendarReminderOccurrences(
      { ...event, recurrence_rule: 'FREQ=DAILY;BYMINUTE=0' },
      ...range,
    )).toThrow('do not support sub-daily');
    const hourlyRule = `FREQ=DAILY;BYHOUR=${Array.from({ length: 24 }, (_, hour) => hour).join(',')}`;
    expect(() => calendarReminderOccurrences(
      { ...event, recurrence_rule: hourlyRule },
      ...range,
    )).toThrow('exceeds the occurrence limit');
  });
});