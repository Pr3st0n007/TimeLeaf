// Central date/time formatting helper.
// Every date/time rendered to the user should go through these functions so that
// the user's preferences (date_format, time_format, timezone) are honored.

import type { DateFormat, TimeFormat } from '@timeleaf/shared';
import { getZonedParts } from './timezones';

export interface FormatOptions {
  tz: string;
  dateFormat: DateFormat;
  timeFormat: TimeFormat;
  locale?: string;
}

const MONTH_LONG = [
  'January', 'February', 'March', 'April', 'May', 'June',
  'July', 'August', 'September', 'October', 'November', 'December',
];

function pad2(n: number): string {
  return n < 10 ? `0${n}` : `${n}`;
}

function toDate(input: string | Date): Date {
  if (input instanceof Date) return input;
  // Accept "YYYY-MM-DD" as wall-clock midnight UTC (date-only). For any other
  // string, defer to the Date parser.
  if (/^\d{4}-\d{2}-\d{2}$/.test(input)) {
    return new Date(`${input}T00:00:00.000Z`);
  }
  return new Date(input);
}

function isDateOnly(input: string | Date): boolean {
  return typeof input === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(input);
}

function getResolvedLocale(locale?: string): string | undefined {
  if (locale) return locale;
  if (typeof navigator !== 'undefined' && navigator.language) return navigator.language;
  return undefined;
}

/**
 * Format the date portion of an instant (or date-only string) according to the
 * user's `date_format` preference.
 *
 * Date-only strings ("YYYY-MM-DD") are rendered as wall-clock dates without any
 * timezone shift.
 */
export function formatDate(input: string | Date, opts: FormatOptions): string {
  if (input == null || input === '') return '';
  const date = toDate(input);
  if (Number.isNaN(date.getTime())) return typeof input === 'string' ? input : '';

  // For date-only inputs, parts are taken in UTC to avoid TZ shift.
  const tz = isDateOnly(input) ? 'UTC' : opts.tz || 'UTC';

  if (opts.dateFormat === 'auto') {
    return new Intl.DateTimeFormat(getResolvedLocale(opts.locale), {
      timeZone: tz,
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
    }).format(date);
  }

  if (opts.dateFormat === 'long') {
    const p = getZonedParts(date, tz);
    return `${MONTH_LONG[p.month - 1]} ${p.day}, ${p.year}`;
  }

  const p = getZonedParts(date, tz);
  switch (opts.dateFormat) {
    case 'iso':       return `${p.year}-${pad2(p.month)}-${pad2(p.day)}`;
    case 'eu_dot':    return `${pad2(p.day)}.${pad2(p.month)}.${p.year}`;
    case 'eu_slash':  return `${pad2(p.day)}/${pad2(p.month)}/${p.year}`;
    case 'us_slash':  return `${pad2(p.month)}/${pad2(p.day)}/${p.year}`;
    default:          return `${p.year}-${pad2(p.month)}-${pad2(p.day)}`;
  }
}

/**
 * Format the time portion of an instant according to the user's `time_format`
 * preference, in the given timezone.
 */
export function formatTime(input: string | Date, opts: FormatOptions): string {
  if (input == null || input === '') return '';
  const date = toDate(input);
  if (Number.isNaN(date.getTime())) return '';
  const tz = opts.tz || 'UTC';
  const hour12 = opts.timeFormat === 'h12' ? true : opts.timeFormat === 'h24' ? false : undefined;
  return new Intl.DateTimeFormat(getResolvedLocale(opts.locale), {
    timeZone: tz,
    hour: '2-digit',
    minute: '2-digit',
    hour12,
  }).format(date);
}

/** Format `<date> <time>` together. Date-only inputs render only the date. */
export function formatDateTime(input: string | Date, opts: FormatOptions): string {
  if (input == null || input === '') return '';
  if (isDateOnly(input)) return formatDate(input, opts);
  return `${formatDate(input, opts)} ${formatTime(input, opts)}`;
}

/** Long weekday name in the user's locale and timezone. */
export function formatWeekday(input: string | Date, opts: FormatOptions): string {
  if (input == null || input === '') return '';
  const date = toDate(input);
  if (Number.isNaN(date.getTime())) return '';
  const tz = isDateOnly(input) ? 'UTC' : opts.tz || 'UTC';
  return new Intl.DateTimeFormat(getResolvedLocale(opts.locale), {
    timeZone: tz,
    weekday: 'long',
  }).format(date);
}

/**
 * Build FullCalendar format objects from the user's `time_format` and
 * `date_format` preferences. Returned objects can be spread into `<FullCalendar>`
 * props.
 */
export function getFullCalendarFormats(timeFormat: TimeFormat, dateFormat: DateFormat = 'auto') {
  const hour12 = timeFormat === 'h12' ? true : timeFormat === 'h24' ? false : undefined;
  // FullCalendar supports Intl-style format options.
  const eventTimeFormat = {
    hour: 'numeric' as const,
    minute: '2-digit' as const,
    meridiem: (hour12 === true ? 'short' : hour12 === false ? false : undefined) as
      | 'short' | 'narrow' | 'lowercase' | boolean | undefined,
    hour12,
  };
  const slotLabelFormat = {
    hour: 'numeric' as const,
    minute: '2-digit' as const,
    omitZeroMinute: false,
    meridiem: (hour12 === true ? 'short' : hour12 === false ? false : undefined) as
      | 'short' | 'narrow' | 'lowercase' | boolean | undefined,
    hour12,
  };
  // dayHeaderFormat: short weekday + numeric day; in week/day views.
  // For US-style, prefer `M/D`. For ISO/EU, prefer `D.M`. Auto/long fall back
  // to FullCalendar's locale-driven default.
  let dayHeaderFormat: Record<string, unknown> | undefined;
  switch (dateFormat) {
    case 'iso':
    case 'eu_dot':
      dayHeaderFormat = { weekday: 'short', day: '2-digit', month: '2-digit', omitCommas: true };
      break;
    case 'eu_slash':
      dayHeaderFormat = { weekday: 'short', day: '2-digit', month: '2-digit', omitCommas: true };
      break;
    case 'us_slash':
      dayHeaderFormat = { weekday: 'short', month: 'numeric', day: 'numeric', omitCommas: true };
      break;
    case 'long':
      dayHeaderFormat = { weekday: 'long', month: 'long', day: 'numeric', omitCommas: true };
      break;
    default:
      dayHeaderFormat = undefined;
  }
  // titleFormat for week/day views: a single date — use the user's chosen format.
  // Month view default (year + month) is already locale-aware.
  const titleFormat = dateFormat === 'long'
    ? { year: 'numeric' as const, month: 'long' as const, day: 'numeric' as const }
    : undefined;
  return { eventTimeFormat, slotLabelFormat, dayHeaderFormat, titleFormat };
}

/**
 * Format a wall-clock string ("YYYY-MM-DDTHH:MM") or date-only string
 * ("YYYY-MM-DD") according to the user's preferences without applying any
 * timezone conversion. Use this for previews of input fields whose value is
 * already in the user's wall-clock.
 */
export function formatWallClock(input: string, opts: FormatOptions): string {
  if (!input) return '';
  const dateMatch = input.match(/^(\d{4})-(\d{2})-(\d{2})(?:T(\d{2}):(\d{2}))?/);
  if (!dateMatch) return input;
  const [, y, mo, d, h, mi] = dateMatch;
  const fakeIso = `${y}-${mo}-${d}T${h ?? '00'}:${mi ?? '00'}:00.000Z`;
  const date = new Date(fakeIso);
  const datePart = formatDate(`${y}-${mo}-${d}`, opts);
  if (h == null) return datePart;
  const hour12 = opts.timeFormat === 'h12' ? true : opts.timeFormat === 'h24' ? false : undefined;
  const timePart = new Intl.DateTimeFormat(getResolvedLocale(opts.locale), {
    timeZone: 'UTC',
    hour: '2-digit',
    minute: '2-digit',
    hour12,
  }).format(date);
  return `${datePart} ${timePart}`;
}
