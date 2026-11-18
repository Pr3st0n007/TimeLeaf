import type { GermanState } from './schemas/user.schema.js';

export interface GermanPublicHoliday {
  date: string;
  name: string;
}

const EPIPHANY_STATES: GermanState[] = ['BW', 'BY', 'ST'];
const CORPUS_CHRISTI_STATES: GermanState[] = ['BW', 'BY', 'HE', 'NW', 'RP', 'SL'];
const ALL_SAINTS_STATES: GermanState[] = ['BW', 'BY', 'NW', 'RP', 'SL'];
const REFORMATION_STATES: GermanState[] = ['BB', 'MV', 'SN', 'ST', 'TH'];
const REFORMATION_STATES_FROM_2018: GermanState[] = ['HB', 'HH', 'NI', 'SH'];

function gregorianEasterSunday(year: number): [number, number] {
  const a = year % 19;
  const b = Math.floor(year / 100);
  const c = year % 100;
  const d = Math.floor(b / 4);
  const e = b % 4;
  const f = Math.floor((b + 8) / 25);
  const g = Math.floor((b - f + 1) / 3);
  const h = (19 * a + b - d - g + 15) % 30;
  const i = Math.floor(c / 4);
  const k = c % 4;
  const l = (32 + 2 * e + 2 * i - h - k) % 7;
  const m = Math.floor((a + 11 * h + 22 * l) / 451);
  const month = Math.floor((h + l - 7 * m + 114) / 31);
  const day = ((h + l - 7 * m + 114) % 31) + 1;
  return [month, day];
}

function dateWithOffset(year: number, month: number, day: number, offset = 0): string {
  const date = new Date(0);
  date.setUTCHours(0, 0, 0, 0);
  date.setUTCFullYear(year, month - 1, day + offset);
  const iso = date.toISOString();
  return iso.slice(0, 10);
}

function repentanceAndPrayerDay(year: number): string {
  const november23 = new Date(0);
  november23.setUTCHours(0, 0, 0, 0);
  november23.setUTCFullYear(year, 10, 23);
  const daysSinceWednesday = (november23.getUTCDay() - 3 + 7) % 7 || 7;
  return dateWithOffset(year, 11, 23, -daysSinceWednesday);
}

function getHolidaysForState(year: number, state: GermanState | null): GermanPublicHoliday[] {
  const [easterMonth, easterDay] = gregorianEasterSunday(year);
  const easterSunday = dateWithOffset(year, easterMonth, easterDay);
  const holidays: GermanPublicHoliday[] = [
    { date: dateWithOffset(year, 1, 1), name: 'Neujahr' },
    { date: dateWithOffset(year, easterMonth, easterDay, -2), name: 'Karfreitag' },
    { date: dateWithOffset(year, easterMonth, easterDay, 1), name: 'Ostermontag' },
    { date: dateWithOffset(year, 5, 1), name: 'Tag der Arbeit' },
    { date: dateWithOffset(year, easterMonth, easterDay, 39), name: 'Christi Himmelfahrt' },
    { date: dateWithOffset(year, easterMonth, easterDay, 50), name: 'Pfingstmontag' },
    ...(year >= 1990 ? [{ date: dateWithOffset(year, 10, 3), name: 'Tag der Deutschen Einheit' }] : []),
    ...(year === 2017 ? [{ date: dateWithOffset(year, 10, 31), name: 'Reformationstag' }] : []),
    { date: dateWithOffset(year, 12, 25), name: '1. Weihnachtstag' },
    { date: dateWithOffset(year, 12, 26), name: '2. Weihnachtstag' },
  ];

  if (state === 'BB') {
    holidays.push(
      { date: easterSunday, name: 'Ostersonntag' },
      { date: dateWithOffset(year, easterMonth, easterDay, 49), name: 'Pfingstsonntag' },
    );
  }

  if (year < 1995 || state === 'SN') {
    holidays.push({ date: repentanceAndPrayerDay(year), name: 'Buß- und Bettag' });
  }

  if (state === null) return holidays.sort((a, b) => a.date.localeCompare(b.date));

  if (EPIPHANY_STATES.includes(state)) holidays.push({ date: dateWithOffset(year, 1, 6), name: 'Heilige Drei Könige' });
  if ((state === 'BE' && year >= 2019) || (state === 'MV' && year >= 2023)) {
    holidays.push({ date: dateWithOffset(year, 3, 8), name: 'Internationaler Frauentag' });
  }
  if (state === 'BE' && (year === 2020 || year === 2025)) {
    holidays.push({ date: dateWithOffset(year, 5, 8), name: 'Tag der Befreiung' });
  }
  if (state === 'BE' && year === 2028) {
    holidays.push({ date: dateWithOffset(year, 6, 17), name: '75. Jahrestag des Aufstandes vom 17. Juni 1953' });
  }
  if (state === 'TH' && year >= 2019) holidays.push({ date: dateWithOffset(year, 9, 20), name: 'Weltkindertag' });
  if (CORPUS_CHRISTI_STATES.includes(state)) {
    holidays.push({ date: dateWithOffset(year, easterMonth, easterDay, 60), name: 'Fronleichnam' });
  }
  if (state === 'SL') holidays.push({ date: dateWithOffset(year, 8, 15), name: 'Mariä Himmelfahrt' });
  if (REFORMATION_STATES.includes(state) || (year >= 2018 && REFORMATION_STATES_FROM_2018.includes(state))) {
    holidays.push({ date: dateWithOffset(year, 10, 31), name: 'Reformationstag' });
  }
  if (ALL_SAINTS_STATES.includes(state)) holidays.push({ date: dateWithOffset(year, 11, 1), name: 'Allerheiligen' });

  return holidays.sort((a, b) => a.date.localeCompare(b.date));
}

/**
 * Public holidays for a year.
 *
 * - `null`, `[]` → nationwide statutory holidays only (an empty selection never means "all states").
 * - one state → nationwide + that state's holidays.
 * - several states → union of nationwide + each selected state's holidays. A holiday that applies in
 *   several selected states (same date and name) is returned once.
 */
export function getGermanPublicHolidays(
  year: number,
  states: GermanState | readonly GermanState[] | null = null,
): GermanPublicHoliday[] {
  if (!Number.isInteger(year) || year < 1 || year > 9999) {
    throw new RangeError('year must be an integer between 1 and 9999');
  }

  const selected = [...new Set(states === null ? [] : Array.isArray(states) ? states : [states])] as GermanState[];
  if (selected.length <= 1) return getHolidaysForState(year, selected[0] ?? null);

  const unique = new Map<string, GermanPublicHoliday>();
  for (const state of selected) {
    for (const holiday of getHolidaysForState(year, state)) {
      unique.set(`${holiday.date}\u0000${holiday.name}`, holiday);
    }
  }
  return [...unique.values()].sort((a, b) => a.date.localeCompare(b.date) || a.name.localeCompare(b.name));
}
