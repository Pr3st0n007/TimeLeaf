// Wall-clock ↔ UTC helpers using Intl.DateTimeFormat (no external deps).
// Treats inputs in the form "YYYY-MM-DDTHH:mm" as a wall-clock instant in `tz`,
// and returns ISO 8601 (UTC) — and vice versa.

export const TIMEZONES = [
  'UTC',
  'America/New_York',
  'America/Chicago',
  'America/Denver',
  'America/Los_Angeles',
  'America/Toronto',
  'Europe/London',
  'Europe/Berlin',
  'Europe/Paris',
  'Europe/Amsterdam',
  'Europe/Madrid',
  'Europe/Rome',
  'Europe/Warsaw',
  'Europe/Stockholm',
  'Europe/Zurich',
  'Asia/Tokyo',
  'Asia/Seoul',
  'Asia/Shanghai',
  'Asia/Kolkata',
  'Asia/Dubai',
  'Australia/Sydney',
  'Australia/Melbourne',
  'Pacific/Auckland',
];

export function getBrowserTimezone(): string {
  try {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC';
  } catch {
    return 'UTC';
  }
}

interface DateParts {
  year: number;
  month: number;
  day: number;
  hour: number;
  minute: number;
  second: number;
}

export function getZonedParts(date: Date, tz: string): DateParts {
  const dtf = new Intl.DateTimeFormat('en-US', {
    timeZone: tz,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hour12: false,
  });
  const parts = dtf.formatToParts(date);
  const map: Record<string, string> = {};
  for (const p of parts) {
    if (p.type !== 'literal') map[p.type] = p.value;
  }
  return {
    year: parseInt(map.year, 10),
    month: parseInt(map.month, 10),
    day: parseInt(map.day, 10),
    hour: parseInt(map.hour === '24' ? '0' : map.hour, 10),
    minute: parseInt(map.minute, 10),
    second: parseInt(map.second, 10),
  };
}

// Convert a wall-clock string ("YYYY-MM-DDTHH:mm" or "YYYY-MM-DDTHH:mm:ss")
// in the given timezone to a UTC ISO string.
export function wallClockToUtc(local: string, tz: string): string {
  const m = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2}))?$/.exec(local);
  if (!m) throw new Error(`Invalid local datetime: ${local}`);
  const [, y, mo, d, h, mi, s] = m;
  const target: DateParts = {
    year: +y, month: +mo, day: +d, hour: +h, minute: +mi, second: s ? +s : 0,
  };
  // Initial guess: treat the wall-clock as if it were UTC.
  let utcMs = Date.UTC(target.year, target.month - 1, target.day, target.hour, target.minute, target.second);
  // Refine twice — handles DST boundaries.
  for (let i = 0; i < 3; i++) {
    const parts = getZonedParts(new Date(utcMs), tz);
    const diffMs =
      (Date.UTC(target.year, target.month - 1, target.day, target.hour, target.minute, target.second) -
        Date.UTC(parts.year, parts.month - 1, parts.day, parts.hour, parts.minute, parts.second));
    if (diffMs === 0) break;
    utcMs += diffMs;
  }
  return new Date(utcMs).toISOString();
}

function pad2(n: number): string {
  return n < 10 ? `0${n}` : `${n}`;
}

// Convert a UTC ISO string to a wall-clock string ("YYYY-MM-DDTHH:mm") in `tz`.
export function utcToWallClock(iso: string, tz: string): string {
  const date = new Date(iso);
  const p = getZonedParts(date, tz);
  return `${p.year}-${pad2(p.month)}-${pad2(p.day)}T${pad2(p.hour)}:${pad2(p.minute)}`;
}

// Convert UTC ISO to a "YYYY-MM-DD" date string in `tz`.
export function utcToWallDate(iso: string, tz: string): string {
  const date = new Date(iso);
  const p = getZonedParts(date, tz);
  return `${p.year}-${pad2(p.month)}-${pad2(p.day)}`;
}

// Build an ISO UTC string from a "YYYY-MM-DD" plus hour/minute interpreted in `tz`.
export function wallDateToUtc(date: string, hour: number, minute: number, tz: string): string {
  const h = Number.isFinite(hour) ? hour : 12;
  const m = Number.isFinite(minute) ? minute : 0;
  const local = `${date}T${pad2(h)}:${pad2(m)}`;
  return wallClockToUtc(local, tz || 'UTC');
}

export function shiftWallDate(date: string, days: number): string {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(date);
  if (!match) throw new Error(`Invalid date: ${date}`);
  const shifted = new Date(0);
  shifted.setUTCFullYear(Number(match[1]), Number(match[2]) - 1, Number(match[3]) + days);
  return `${shifted.getUTCFullYear()}-${pad2(shifted.getUTCMonth() + 1)}-${pad2(shifted.getUTCDate())}`;
}

export function calendarDateSpan(start: string, end: string, tz: string) {
  const startDate = utcToWallDate(start, tz);
  const lastInstant = new Date(Math.max(new Date(start).getTime(), new Date(end).getTime() - 1)).toISOString();
  const lastDate = utcToWallDate(lastInstant, tz);
  return { startDate, endDateExclusive: shiftWallDate(lastDate, 1), multiDay: lastDate > startDate };
}

// --- Display-timezone resolution & view override (LocalStorage) ---

const VIEW_TZ_STORAGE_KEY = 'tl.viewTz';

interface UserTzPreference {
  timezone?: string | null;
  use_browser_timezone?: boolean | null;
}

// Resolve the effective display timezone:
//   1. Explicit view-override (e.g. calendar TZ switcher), if provided
//   2. user.use_browser_timezone === true → browser tz
//   3. user.timezone, falling back to browser tz, falling back to 'UTC'
export function getEffectiveDisplayTz(
  user: UserTzPreference | null | undefined,
  viewOverride?: string | null,
): string {
  if (viewOverride) return viewOverride;
  if (user?.use_browser_timezone) return getBrowserTimezone();
  return user?.timezone || getBrowserTimezone() || 'UTC';
}

export function getViewTimezoneOverride(): string | null {
  if (typeof window === 'undefined') return null;
  try {
    return window.localStorage.getItem(VIEW_TZ_STORAGE_KEY);
  } catch {
    return null;
  }
}

export function setViewTimezoneOverride(tz: string | null): void {
  if (typeof window === 'undefined') return;
  try {
    if (tz) {
      window.localStorage.setItem(VIEW_TZ_STORAGE_KEY, tz);
    } else {
      window.localStorage.removeItem(VIEW_TZ_STORAGE_KEY);
    }
  } catch {
    // ignore quota / disabled storage
  }
}
