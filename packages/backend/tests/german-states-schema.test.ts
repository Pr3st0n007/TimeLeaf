import { describe, expect, it } from '@jest/globals';
import {
  getGermanPublicHolidays,
  toCanonicalGermanStatesPatch,
  UpdateUserSchema,
  UserSchema,
} from '@timeleaf/shared';

describe('canonical german_states schema', () => {
  it('defaults german_states to [] and public_holidays_enabled to true for profiles without them', () => {
    const profile = UserSchema.parse({
      id: '00000000-0000-4000-8000-000000000001',
      username: 'holder',
      email: null,
      display_name: 'Holder',
      avatar_url: null,
      default_event_calendar_id: '00000000-0000-4000-8000-000000000002',
      default_task_calendar_id: '00000000-0000-4000-8000-000000000003',
      default_memo_calendar_id: '00000000-0000-4000-8000-000000000004',
      created_at: '2026-01-01T00:00:00.000Z',
      updated_at: '2026-01-01T00:00:00.000Z',
    });

    expect(profile.german_states).toEqual([]);
    expect(profile.german_state).toBeNull();
    expect(profile.public_holidays_enabled).toBe(true);
  });

  it('sorts and deduplicates german_states in PATCH payloads', () => {
    expect(UpdateUserSchema.parse({ german_states: ['NW', 'BE', 'NW'] }).german_states).toEqual(['BE', 'NW']);
  });

  it('derives the canonical set from a legacy profile response', () => {
    const profile = UserSchema.parse({
      id: '00000000-0000-4000-8000-000000000001',
      username: 'legacy',
      email: null,
      display_name: 'Legacy',
      avatar_url: null,
      german_state: 'BY',
      default_event_calendar_id: '00000000-0000-4000-8000-000000000002',
      default_task_calendar_id: '00000000-0000-4000-8000-000000000003',
      default_memo_calendar_id: '00000000-0000-4000-8000-000000000004',
      created_at: '2026-01-01T00:00:00.000Z',
      updated_at: '2026-01-01T00:00:00.000Z',
    });

    expect(profile.german_states).toEqual(['BY']);
    expect(profile.german_state).toBe('BY');
  });

  it('accepts an empty german_states array (nationwide only)', () => {
    expect(UpdateUserSchema.parse({ german_states: [] }).german_states).toEqual([]);
  });

  it('rejects unknown state codes in german_states', () => {
    expect(UpdateUserSchema.safeParse({ german_states: ['XX'] }).success).toBe(false);
    expect(UpdateUserSchema.safeParse({ german_states: ['be'] }).success).toBe(false);
  });

  it('rejects more than 64 entries before normalisation', () => {
    const tooMany = Array.from({ length: 65 }, () => 'BE');
    expect(UpdateUserSchema.safeParse({ german_states: tooMany }).success).toBe(false);
  });

  it('keeps the legacy singular german_state contract (including empty string as clear)', () => {
    expect(UpdateUserSchema.parse({ german_state: 'BE' }).german_state).toBe('BE');
    expect(UpdateUserSchema.parse({ german_state: '' }).german_state).toBeNull();
    expect(UpdateUserSchema.parse({ german_state: null }).german_state).toBeNull();
  });
});

describe('toCanonicalGermanStatesPatch precedence', () => {
  it('translates a legacy singular state into a one-element canonical set', () => {
    expect(toCanonicalGermanStatesPatch({ german_state: 'BY' })).toEqual({ german_states: ['BY'] });
  });

  it('clears the canonical set when the legacy field is null or empty', () => {
    expect(toCanonicalGermanStatesPatch({ german_state: null })).toEqual({ german_states: [] });
    expect(toCanonicalGermanStatesPatch({ german_state: undefined, german_states: [] })).toEqual({ german_states: [] });
  });

  it('lets german_states win when both fields are sent', () => {
    expect(toCanonicalGermanStatesPatch({ german_states: ['HE', 'BE'], german_state: 'BY' }))
      .toEqual({ german_states: ['BE', 'HE'] });
  });

  it('returns no change when neither field is sent', () => {
    expect(toCanonicalGermanStatesPatch({})).toEqual({});
  });
});

describe('multi-state German public holiday union', () => {
  const names = (year: number, states: Parameters<typeof getGermanPublicHolidays>[1]) =>
    getGermanPublicHolidays(year, states).map(({ name }) => name);

  it('treats an empty selection as nationwide only, not as all states', () => {
    expect(getGermanPublicHolidays(2026, [])).toEqual(getGermanPublicHolidays(2026, null));
    expect(names(2026, [])).not.toContain('Heilige Drei Könige');
  });

  it('returns the union of two states, including each state-specific holiday', () => {
    const holidays = names(2026, ['BY', 'BE']);
    expect(holidays).toEqual(expect.arrayContaining([
      'Heilige Drei Könige',
      'Internationaler Frauentag',
      'Allerheiligen',
    ]));
    expect(holidays).toEqual(expect.arrayContaining(['Neujahr', 'Tag der Deutschen Einheit']));
  });

  it('deduplicates a holiday shared by selected states (same date and name appears once)', () => {
    const holidays = getGermanPublicHolidays(2026, ['BW', 'BY']);
    const epiphany = holidays.filter(({ name }) => name === 'Heilige Drei Könige');
    const corpus = holidays.filter(({ name }) => name === 'Fronleichnam');
    expect(epiphany).toHaveLength(1);
    expect(corpus).toHaveLength(1);
    const neujahr = holidays.filter(({ name }) => name === 'Neujahr');
    expect(neujahr).toHaveLength(1);
  });

  it('dedupes repeated input states and keeps the single-state output unchanged', () => {
    expect(getGermanPublicHolidays(2026, ['BE', 'BE'])).toEqual(getGermanPublicHolidays(2026, 'BE'));
  });

  it('returns a date-sorted result for a union', () => {
    const holidays = getGermanPublicHolidays(2026, ['SL', 'TH']);
    const dates = holidays.map(({ date }) => date);
    expect([...dates].sort()).toEqual(dates);
  });
});
