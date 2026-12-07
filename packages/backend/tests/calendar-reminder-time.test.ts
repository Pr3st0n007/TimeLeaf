import { describe, it, expect } from '@jest/globals';
import { formatInTimeZone } from 'date-fns-tz';
import { calendarReminderTrigger, calendarReminderOccurrences, eventReminderTrigger } from '../src/notifications/calendar-reminder-time.js';

describe('calendar reminder timing', () => {
  it('uses elapsed minutes below one day and preserves timed-event wall-clock time for day offsets', () => {
    const occurrence = new Date('2026-03-30T07:00:00Z');
    const timing = { time_of_day: '09:00', timezone: 'Europe/Berlin' };

    expect(eventReminderTrigger(occurrence, false, 720, timing).toISOString())
      .toBe('2026-03-29T19:00:00.000Z');
    expect(eventReminderTrigger(occurrence, false, 1440, timing).toISOString())
      .toBe('2026-03-29T07:00:00.000Z');
    expect(formatInTimeZone(eventReminderTrigger(occurrence, false, 10080, timing), timing.timezone, 'yyyy-MM-dd HH:mm'))
      .toBe('2026-03-23 09:00');
  });

  it('uses the configured local time for all-day day offsets', () => {
    const trigger = eventReminderTrigger(new Date('2026-04-10T00:00:00Z'), true, 1440, {
      time_of_day: '09:00',
      timezone: 'Europe/Berlin',
    });

    expect(formatInTimeZone(trigger, 'Europe/Berlin', 'yyyy-MM-dd HH:mm')).toBe('2026-04-09 09:00');
  });

  it('uses the preceding calendar day at the personal local time across DST', () => {
    const timing = { days_before: 1, time_of_day: '09:00', timezone: 'Europe/Berlin' };
    expect(calendarReminderTrigger(new Date('2026-10-26T00:00:00Z'), true, timing).toISOString())
      .toBe('2026-10-25T08:00:00.000Z');
    expect(calendarReminderTrigger(new Date('2026-03-30T00:00:00Z'), true, timing).toISOString())
      .toBe('2026-03-29T07:00:00.000Z');
  });

  it('uses the fixed all-day date even west of UTC', () => {
    const timing = { days_before: 1, time_of_day: '09:00', timezone: 'America/Los_Angeles' };
    expect(calendarReminderTrigger(new Date('2026-07-15T00:00:00Z'), true, timing).toISOString())
      .toBe('2026-07-14T16:00:00.000Z');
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
      start_at: new Date('2025-10-26T00:00:00Z'),
      recurrence_rule: 'FREQ=YEARLY',
      recurrence_until: null,
      recurrence_exceptions: null,
      all_day: true,
    };
    const [occurrence] = calendarReminderOccurrences(
      event,
      new Date('2026-10-25T00:00:00Z'),
      new Date('2026-10-27T00:00:00Z'),
    );
    const timing = { days_before: 1, time_of_day: '09:00', timezone: 'Europe/Berlin' };

    expect(occurrence.toISOString()).toBe('2026-10-26T00:00:00.000Z');
    expect(formatInTimeZone(calendarReminderTrigger(occurrence, true, timing), timing.timezone, 'yyyy-MM-dd'))
      .toBe('2026-10-25');
  });

  it('keeps all-day recurrence UNTIL inclusive without shifting it to the next local day', () => {
    const event = {
      start_at: new Date('2025-10-25T00:00:00Z'),
      recurrence_rule: 'FREQ=DAILY;UNTIL=20261025T235959Z',
      recurrence_until: new Date('2026-10-25T23:59:59Z'),
      recurrence_exceptions: null,
      all_day: true,
    };

    expect(calendarReminderOccurrences(
      event,
      new Date('2026-10-25T00:00:00Z'),
      new Date('2026-10-27T00:00:00Z'),
    )).toEqual([new Date('2026-10-25T00:00:00.000Z')]);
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