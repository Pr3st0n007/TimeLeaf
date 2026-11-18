import { describe, expect, it } from '@jest/globals';
import { getGermanPublicHolidays, UpdateUserSchema, UserSchema } from '@timeleaf/shared';

describe('German statutory public holidays', () => {
  it('returns nationwide holidays without adding state-specific dates when no state is set', () => {
    const holidays = getGermanPublicHolidays(2026);

    expect(holidays.map(({ name }) => name)).toEqual([
      'Neujahr', 'Karfreitag', 'Ostermontag', 'Tag der Arbeit', 'Christi Himmelfahrt',
      'Pfingstmontag', 'Tag der Deutschen Einheit', '1. Weihnachtstag', '2. Weihnachtstag',
    ]);
    expect(holidays.find(({ name }) => name === 'Karfreitag')?.date).toBe('2026-04-03');
  });

  it('adds only the selected state holidays and omits municipality-specific holidays', () => {
    const bavaria = getGermanPublicHolidays(2026, 'BY');
    const saxony = getGermanPublicHolidays(2026, 'SN');
    const berlinBeforeWomenHoliday = getGermanPublicHolidays(2018, 'BE');
    const berlinAfterWomenHoliday = getGermanPublicHolidays(2019, 'BE');

    expect(bavaria.map(({ name }) => name)).toEqual(expect.arrayContaining([
      'Heilige Drei Könige', 'Fronleichnam', 'Allerheiligen',
    ]));
    expect(bavaria.some(({ name }) => name === 'Mariä Himmelfahrt')).toBe(false);
    expect(saxony.map(({ name }) => name)).toEqual(expect.arrayContaining(['Reformationstag', 'Buß- und Bettag']));
    expect(berlinBeforeWomenHoliday.some(({ name }) => name === 'Internationaler Frauentag')).toBe(false);
    expect(berlinAfterWomenHoliday.some(({ name }) => name === 'Internationaler Frauentag')).toBe(true);
  });

  it('includes Brandenburg statutory Sundays and rules for years beyond the present', () => {
    const brandenburg = getGermanPublicHolidays(2126, 'BB');
    const saxonyBußUndBettag = getGermanPublicHolidays(2022, 'SN');
    const nationwideBußUndBettag = getGermanPublicHolidays(1994);
    const thuringiaBeforeChildrensDay = getGermanPublicHolidays(2018, 'TH');
    const thuringiaAfterChildrensDay = getGermanPublicHolidays(2019, 'TH');
    const oneOffReformationDay = getGermanPublicHolidays(2017);
    const berlinLiberationDay = getGermanPublicHolidays(2020, 'BE');
    const berlinEightiethAnniversary = getGermanPublicHolidays(2025, 'BE');

    expect(brandenburg.map(({ name }) => name)).toEqual(expect.arrayContaining(['Ostersonntag', 'Pfingstsonntag']));
    expect(brandenburg.find(({ name }) => name === 'Christi Himmelfahrt')?.date).toMatch(/^2126-/);
    expect(saxonyBußUndBettag.find(({ name }) => name === 'Buß- und Bettag')?.date).toBe('2022-11-16');
    expect(nationwideBußUndBettag.find(({ name }) => name === 'Buß- und Bettag')?.date).toBe('1994-11-16');
    expect(thuringiaBeforeChildrensDay.some(({ name }) => name === 'Weltkindertag')).toBe(false);
    expect(thuringiaAfterChildrensDay.find(({ name }) => name === 'Weltkindertag')?.date).toBe('2019-09-20');
    expect(oneOffReformationDay.find(({ name }) => name === 'Reformationstag')?.date).toBe('2017-10-31');
    expect(berlinLiberationDay.find(({ name }) => name === 'Tag der Befreiung')?.date).toBe('2020-05-08');
    expect(berlinEightiethAnniversary.find(({ name }) => name === 'Tag der Befreiung')?.date).toBe('2025-05-08');
    const berlinUprisingAnniversary = getGermanPublicHolidays(2028, 'BE');
    expect(berlinUprisingAnniversary.find(({ name }) => name === '75. Jahrestag des Aufstandes vom 17. Juni 1953')?.date)
      .toBe('2028-06-17');
    expect(getGermanPublicHolidays(2028, 'BY').some(({ date }) => date === '2028-06-17')).toBe(false);
  });

  it('defaults new user holiday settings and validates account preference updates', () => {
    const profile = UserSchema.parse({
      id: '00000000-0000-4000-8000-000000000001',
      username: 'holiday-defaults',
      email: null,
      display_name: 'Holiday Defaults',
      avatar_url: null,
      default_event_calendar_id: '00000000-0000-4000-8000-000000000002',
      default_task_calendar_id: '00000000-0000-4000-8000-000000000003',
      default_memo_calendar_id: '00000000-0000-4000-8000-000000000004',
      created_at: '2026-01-01T00:00:00.000Z',
      updated_at: '2026-01-01T00:00:00.000Z',
    });
    expect(profile.public_holidays_enabled).toBe(true);
    expect(profile.german_state).toBeNull();
    expect(profile.german_states).toEqual([]);
    expect(UpdateUserSchema.parse({ german_state: 'BE', public_holidays_enabled: false })).toEqual({
      german_state: 'BE',
      public_holidays_enabled: false,
    });
    expect(UpdateUserSchema.parse({ german_state: '' }).german_state).toBeNull();
    expect(UpdateUserSchema.safeParse({ german_state: 'XX' }).success).toBe(false);
  });
});
