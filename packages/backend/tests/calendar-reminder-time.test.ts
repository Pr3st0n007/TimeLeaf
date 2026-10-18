import { describe, it, expect } from '@jest/globals';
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
});