'use client';
// User-friendly recurrence builder. Hides RFC 5545 syntax behind plain-English
// controls (Repeats, every N, weekday picker, monthly day vs nth-weekday,
// yearly date vs nth-weekday-of-month, end condition). Serializes to and parses
// from an RRULE string using the `rrule` library so existing values round-trip.

import { useEffect, useMemo, useRef, useState } from 'react';
import { RRule, Frequency, Weekday, type Options } from 'rrule';
import type { UserDisplayPreferences } from '@/lib/usePreferences';

type Mode = '' | 'daily' | 'weekly' | 'monthly' | 'yearly';
type MonthlyKind = 'day' | 'nth';
type YearlyKind = 'date' | 'nth';
type EndKind = 'never' | 'on' | 'after';

interface Props {
  value: string | null | undefined;
  onChange: (rrule: string | null) => void;
  startAt: string; // wall-clock "YYYY-MM-DDTHH:mm"
  prefs: UserDisplayPreferences;
}

const RRULE_WEEKDAYS = [RRule.SU, RRule.MO, RRule.TU, RRule.WE, RRule.TH, RRule.FR, RRule.SA];

function startToDate(startAt: string): Date {
  // Treat as wall-clock; we only use it for weekday / day-of-month / month.
  const d = new Date(startAt);
  return Number.isNaN(d.getTime()) ? new Date() : d;
}

function formatWeekdayShort(jsDay: number, locale?: string): string {
  // jsDay: 0=Sun..6=Sat
  const d = new Date(2024, 5, 2 + jsDay); // 2024-06-02 is a Sunday
  return new Intl.DateTimeFormat(locale, { weekday: 'short' }).format(d);
}

function formatMonthLong(month1: number, locale?: string): string {
  const d = new Date(2024, month1 - 1, 1);
  return new Intl.DateTimeFormat(locale, { month: 'long' }).format(d);
}

const ORDINALS = ['first', 'second', 'third', 'fourth', 'last'] as const;

function jsDayToRRuleWeekday(jsDay: number): Weekday {
  return RRULE_WEEKDAYS[jsDay];
}

function rruleWeekdayToJsDay(w: Weekday): number {
  // rrule uses MO=0..SU=6; map to JS 0=Sun..6=Sat.
  // rrule's Weekday object exposes `.weekday` (0..6 with MO=0).
  const rWeekday = (w as unknown as { weekday: number }).weekday;
  // MO=0 -> 1, TU=1 -> 2, ... SU=6 -> 0
  return (rWeekday + 1) % 7;
}

function orderedWeekdays(weekStart: number): number[] {
  // weekStart: 0=Sunday, 1=Monday
  return [0, 1, 2, 3, 4, 5, 6].map((i) => (i + weekStart) % 7);
}

interface Spec {
  mode: Mode;
  interval: number;
  weeklyDays: Set<number>;       // JS day indices (0=Sun..6=Sat)
  monthlyKind: MonthlyKind;
  yearlyKind: YearlyKind;
  endKind: EndKind;
  untilDate: string;             // "YYYY-MM-DD"
  count: number;
}

function defaultSpec(start: Date): Spec {
  return {
    mode: '',
    interval: 1,
    weeklyDays: new Set([start.getDay()]),
    monthlyKind: 'day',
    yearlyKind: 'date',
    endKind: 'never',
    untilDate: '',
    count: 10,
  };
}

function parseValue(value: string | null | undefined, start: Date): { spec: Spec; ok: boolean } {
  const spec = defaultSpec(start);
  if (!value) return { spec, ok: true };
  try {
    const rrule = RRule.fromString(value.startsWith('RRULE:') ? value : `RRULE:${value}`);
    const o = rrule.origOptions;
    spec.interval = o.interval && o.interval > 0 ? o.interval : 1;

    if (o.count != null) { spec.endKind = 'after'; spec.count = o.count; }
    else if (o.until) {
      spec.endKind = 'on';
      const u = o.until as Date;
      const yyyy = u.getUTCFullYear();
      const mm = String(u.getUTCMonth() + 1).padStart(2, '0');
      const dd = String(u.getUTCDate()).padStart(2, '0');
      spec.untilDate = `${yyyy}-${mm}-${dd}`;
    }

    const byweekday = (Array.isArray(o.byweekday) ? o.byweekday : o.byweekday ? [o.byweekday] : []) as Weekday[];
    const bysetpos = Array.isArray(o.bysetpos) ? o.bysetpos[0] : (o.bysetpos as number | undefined);
    const bymonthday = Array.isArray(o.bymonthday) ? o.bymonthday[0] : (o.bymonthday as number | undefined);
    const bymonth = Array.isArray(o.bymonth) ? o.bymonth[0] : (o.bymonth as number | undefined);

    switch (o.freq) {
      case Frequency.DAILY:
        spec.mode = 'daily';
        return { spec, ok: true };
      case Frequency.WEEKLY: {
        const days = byweekday.map(rruleWeekdayToJsDay);
        spec.mode = 'weekly';
        if (days.length > 0) spec.weeklyDays = new Set(days);
        return { spec, ok: true };
      }
      case Frequency.MONTHLY:
        spec.mode = 'monthly';
        if (byweekday.length > 0 && bysetpos != null) spec.monthlyKind = 'nth';
        else spec.monthlyKind = 'day';
        // bymonthday is implicit (start day) for the 'day' branch.
        void bymonthday;
        return { spec, ok: true };
      case Frequency.YEARLY:
        spec.mode = 'yearly';
        if (byweekday.length > 0 && bysetpos != null && bymonth != null) spec.yearlyKind = 'nth';
        else spec.yearlyKind = 'date';
        return { spec, ok: true };
      default:
        return { spec, ok: false };
    }
  } catch {
    return { spec, ok: false };
  }
}

function buildRRule(spec: Spec, start: Date): string | null {
  if (!spec.mode) return null;

  const opts: Partial<Options> = {};
  const dayOfMonth = start.getDate();
  const startMonth = start.getMonth() + 1;
  const startWeekday = jsDayToRRuleWeekday(start.getDay());

  switch (spec.mode) {
    case 'daily':
      opts.freq = Frequency.DAILY;
      break;
    case 'weekly': {
      opts.freq = Frequency.WEEKLY;
      const days = [...spec.weeklyDays];
      if (days.length === 0) days.push(start.getDay());
      // RFC 5545 canonical order MO..SU
      const sorted = days
        .map((d) => ({ d, sort: (d + 6) % 7 }))
        .sort((a, b) => a.sort - b.sort)
        .map((x) => jsDayToRRuleWeekday(x.d));
      opts.byweekday = sorted;
      break;
    }
    case 'monthly':
      opts.freq = Frequency.MONTHLY;
      if (spec.monthlyKind === 'nth') {
        const week = Math.ceil(dayOfMonth / 7);
        const pos = week >= 5 ? -1 : week;
        opts.byweekday = [startWeekday];
        opts.bysetpos = pos;
      }
      // 'day' branch: rrule infers from dtstart day-of-month, no need to set bymonthday.
      break;
    case 'yearly':
      opts.freq = Frequency.YEARLY;
      if (spec.yearlyKind === 'nth') {
        const week = Math.ceil(dayOfMonth / 7);
        const pos = week >= 5 ? -1 : week;
        opts.byweekday = [startWeekday];
        opts.bysetpos = pos;
        opts.bymonth = startMonth;
      }
      // 'date' branch: rrule infers from dtstart.
      break;
  }

  if (spec.interval > 1) opts.interval = spec.interval;

  if (spec.endKind === 'on' && spec.untilDate) {
    // Use UTC end-of-day so the day itself is inclusive.
    const [y, m, d] = spec.untilDate.split('-').map(Number);
    opts.until = new Date(Date.UTC(y, m - 1, d, 23, 59, 59));
  } else if (spec.endKind === 'after' && spec.count > 0) {
    opts.count = spec.count;
  }

  const rrule = new RRule(opts);
  // Strip "RRULE:" prefix to match storage format used elsewhere.
  return rrule.toString().replace(/^RRULE:/, '');
}

function summarize(spec: Spec, start: Date, locale: string | undefined): string {
  if (!spec.mode) return 'Does not repeat';
  const every = spec.interval > 1 ? `every ${spec.interval} ` : '';
  let core = '';
  switch (spec.mode) {
    case 'daily':
      core = `${spec.interval > 1 ? `Every ${spec.interval} days` : 'Daily'}`;
      break;
    case 'weekly': {
      const days = [...spec.weeklyDays].sort();
      const names = days.map((d) => formatWeekdayShort(d, locale)).join(', ');
      core = spec.interval > 1
        ? `Every ${spec.interval} weeks on ${names}`
        : `Weekly on ${names || formatWeekdayShort(start.getDay(), locale)}`;
      break;
    }
    case 'monthly': {
      if (spec.monthlyKind === 'day') {
        core = `${every}month on day ${start.getDate()}`;
      } else {
        const week = Math.ceil(start.getDate() / 7);
        const ord = week >= 5 ? 'last' : ORDINALS[week - 1];
        core = `${every}month on the ${ord} ${formatWeekdayShort(start.getDay(), locale)}`;
      }
      core = core.charAt(0).toUpperCase() + core.slice(1);
      break;
    }
    case 'yearly': {
      const monthName = formatMonthLong(start.getMonth() + 1, locale);
      if (spec.yearlyKind === 'date') {
        core = `${every}year on ${monthName} ${start.getDate()}`;
      } else {
        const week = Math.ceil(start.getDate() / 7);
        const ord = week >= 5 ? 'last' : ORDINALS[week - 1];
        core = `${every}year on the ${ord} ${formatWeekdayShort(start.getDay(), locale)} of ${monthName}`;
      }
      core = core.charAt(0).toUpperCase() + core.slice(1);
      break;
    }
  }

  let suffix = '';
  if (spec.endKind === 'on' && spec.untilDate) {
    const [y, m, d] = spec.untilDate.split('-').map(Number);
    const dt = new Date(Date.UTC(y, m - 1, d));
    suffix = `, until ${new Intl.DateTimeFormat(locale, { dateStyle: 'medium', timeZone: 'UTC' }).format(dt)}`;
  } else if (spec.endKind === 'after' && spec.count > 0) {
    suffix = `, ${spec.count} time${spec.count === 1 ? '' : 's'}`;
  }
  return core + suffix;
}

/**
 * Produce a human-readable description of an RRULE string anchored at the
 * given start. Returns `null` when the rule is empty/unparseable so callers
 * can fall back to "Does not repeat" or hide the line entirely.
 */
export function summarizeRRule(
  rule: string | null | undefined,
  startAt: string,
  locale: string | undefined,
): string | null {
  if (!rule) return null;
  const start = startToDate(startAt);
  const parsed = parseValue(rule, start);
  if (!parsed.ok || !parsed.spec.mode) return null;
  return summarize(parsed.spec, start, locale);
}

export function RecurrenceEditor({ value, onChange, startAt, prefs }: Props) {
  const start = useMemo(() => startToDate(startAt), [startAt]);
  // Parse the initial value once on mount; subsequent prop changes are ignored
  // so user edits aren't clobbered.
  const initial = useMemo(() => parseValue(value, start), []);
  const [spec, setSpec] = useState<Spec>(initial.spec);
  const [parseFailed] = useState(!initial.ok);
  // Track whether the user has explicitly customized weekly days so we don't
  // overwrite their selection when start date changes.
  const weeklyTouchedRef = useRef(false);

  // Keep weekly default in sync with start weekday until the user changes it.
  useEffect(() => {
    if (spec.mode === 'weekly' && !weeklyTouchedRef.current) {
      setSpec((s) => ({ ...s, weeklyDays: new Set([start.getDay()]) }));
    }
  }, [start, spec.mode]);

  // Emit serialized RRULE on any spec change.
  const lastEmittedRef = useRef<string | null | undefined>(value ?? null);
  useEffect(() => {
    const next = buildRRule(spec, start);
    if (next !== lastEmittedRef.current) {
      lastEmittedRef.current = next;
      onChange(next);
    }
  }, [spec, start, onChange]);

  const update = <K extends keyof Spec>(key: K, val: Spec[K]) => {
    setSpec((s) => ({ ...s, [key]: val }));
  };

  const toggleWeekday = (d: number) => {
    weeklyTouchedRef.current = true;
    setSpec((s) => {
      const next = new Set(s.weeklyDays);
      if (next.has(d)) next.delete(d); else next.add(d);
      if (next.size === 0) next.add(d); // never allow empty
      return { ...s, weeklyDays: next };
    });
  };

  const unitLabel = (() => {
    switch (spec.mode) {
      case 'daily': return spec.interval === 1 ? 'day' : 'days';
      case 'weekly': return spec.interval === 1 ? 'week' : 'weeks';
      case 'monthly': return spec.interval === 1 ? 'month' : 'months';
      case 'yearly': return spec.interval === 1 ? 'year' : 'years';
      default: return '';
    }
  })();

  const showInterval = spec.mode === 'daily' || spec.mode === 'weekly' || spec.mode === 'monthly' || spec.mode === 'yearly';
  const dayOfMonth = start.getDate();
  const week = Math.ceil(dayOfMonth / 7);
  const ordinalLabel = week >= 5 ? 'last' : ORDINALS[week - 1];
  const startWeekdayName = formatWeekdayShort(start.getDay(), prefs.locale);
  const monthName = formatMonthLong(start.getMonth() + 1, prefs.locale);
  const orderedDays = orderedWeekdays(prefs.weekStart);

  return (
    <div className="space-y-2">
      <label className="block text-xs font-medium text-gray-600">Recurrence</label>
      <select
        value={spec.mode}
        onChange={(e) => update('mode', e.target.value as Mode)}
        className="w-full border border-gray-300 rounded px-3 py-2 text-sm"
      >
        <option value="">Does not repeat</option>
        <option value="daily">Daily</option>
        <option value="weekly">Weekly</option>
        <option value="monthly">Monthly</option>
        <option value="yearly">Yearly</option>
      </select>

      {parseFailed && (
        <p className="text-xs text-amber-700 bg-amber-50 border border-amber-200 rounded px-2 py-1">
          The existing recurrence rule could not be read. Saving will replace it.
        </p>
      )}

      {spec.mode && (
        <div className="space-y-2 rounded border border-gray-200 bg-gray-50 p-2">
          {showInterval && (
            <div className="flex items-center gap-2 text-sm">
              <span className="text-gray-700">Repeat every</span>
              <input
                type="number"
                min={1}
                max={999}
                value={spec.interval}
                onChange={(e) => update('interval', Math.max(1, parseInt(e.target.value, 10) || 1))}
                className="w-16 border border-gray-300 rounded px-2 py-1 text-sm"
              />
              <span className="text-gray-700">{unitLabel}</span>
            </div>
          )}

          {spec.mode === 'weekly' && (
            <div className="flex flex-wrap gap-1">
              {orderedDays.map((d) => {
                const active = spec.weeklyDays.has(d);
                return (
                  <button
                    key={d}
                    type="button"
                    onClick={() => toggleWeekday(d)}
                    aria-pressed={active}
                    className={
                      'rounded border px-2 py-1 text-xs ' +
                      (active
                        ? 'bg-green-600 text-white border-green-600'
                        : 'bg-white text-gray-700 border-gray-300 hover:bg-gray-100')
                    }
                  >
                    {formatWeekdayShort(d, prefs.locale)}
                  </button>
                );
              })}
            </div>
          )}

          {spec.mode === 'monthly' && (
            <div className="space-y-1 text-sm">
              <label className="flex items-center gap-2">
                <input
                  type="radio"
                  name="monthly-kind"
                  checked={spec.monthlyKind === 'day'}
                  onChange={() => update('monthlyKind', 'day')}
                />
                <span>On day {dayOfMonth}</span>
              </label>
              <label className="flex items-center gap-2">
                <input
                  type="radio"
                  name="monthly-kind"
                  checked={spec.monthlyKind === 'nth'}
                  onChange={() => update('monthlyKind', 'nth')}
                />
                <span>On the {ordinalLabel} {startWeekdayName}</span>
              </label>
            </div>
          )}

          {spec.mode === 'yearly' && (
            <div className="space-y-1 text-sm">
              <label className="flex items-center gap-2">
                <input
                  type="radio"
                  name="yearly-kind"
                  checked={spec.yearlyKind === 'date'}
                  onChange={() => update('yearlyKind', 'date')}
                />
                <span>On {monthName} {dayOfMonth}</span>
              </label>
              <label className="flex items-center gap-2">
                <input
                  type="radio"
                  name="yearly-kind"
                  checked={spec.yearlyKind === 'nth'}
                  onChange={() => update('yearlyKind', 'nth')}
                />
                <span>On the {ordinalLabel} {startWeekdayName} of {monthName}</span>
              </label>
            </div>
          )}

          <div className="space-y-1 text-sm pt-1 border-t border-gray-200">
            <span className="block text-xs font-medium text-gray-600">Ends</span>
            <label className="flex items-center gap-2">
              <input
                type="radio"
                name="end-kind"
                checked={spec.endKind === 'never'}
                onChange={() => update('endKind', 'never')}
              />
              <span>Never</span>
            </label>
            <label className="flex items-center gap-2">
              <input
                type="radio"
                name="end-kind"
                checked={spec.endKind === 'on'}
                onChange={() => update('endKind', 'on')}
              />
              <span>On</span>
              <input
                type="date"
                value={spec.untilDate}
                onChange={(e) => setSpec((s) => ({ ...s, endKind: 'on', untilDate: e.target.value }))}
                className="border border-gray-300 rounded px-2 py-1 text-sm"
              />
            </label>
            <label className="flex items-center gap-2">
              <input
                type="radio"
                name="end-kind"
                checked={spec.endKind === 'after'}
                onChange={() => update('endKind', 'after')}
              />
              <span>After</span>
              <input
                type="number"
                min={1}
                max={999}
                value={spec.count}
                onChange={(e) =>
                  setSpec((s) => ({
                    ...s,
                    endKind: 'after',
                    count: Math.max(1, parseInt(e.target.value, 10) || 1),
                  }))
                }
                className="w-16 border border-gray-300 rounded px-2 py-1 text-sm"
              />
              <span>occurrences</span>
            </label>
          </div>

          <p className="text-xs text-gray-500 italic pt-1">{summarize(spec, start, prefs.locale)}</p>
        </div>
      )}
    </div>
  );
}
