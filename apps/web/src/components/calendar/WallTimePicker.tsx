'use client';

import { useMemo } from 'react';
import type { TimeFormat } from '@timeleaf/shared';

/**
 * A small time picker that respects the user's `time_format` preference.
 * The native <input type="time"> picker UI is browser/OS-locale controlled
 * and ignores app-level prefs, so we use plain <select>s instead.
 *
 * Value is a "HH:MM" string in 24h wall-clock (so it round-trips cleanly
 * with the rest of the dialog state).
 */
export function WallTimePicker({
  value,
  onChange,
  timeFormat,
  locale,
  minuteStep = 5,
  ariaLabel,
}: {
  value: string; // "HH:MM"
  onChange: (next: string) => void;
  timeFormat: TimeFormat;
  locale?: string;
  minuteStep?: number;
  ariaLabel?: string;
}) {
  const resolvedLocale = useMemo(() => {
    if (locale) return locale;
    if (typeof navigator !== 'undefined' && navigator.language) return navigator.language;
    return undefined;
  }, [locale]);

  // Determine effective format: 'auto' falls back to locale convention.
  const hour12 = useMemo(() => {
    if (timeFormat === 'h12') return true;
    if (timeFormat === 'h24') return false;
    // auto — derive from locale
    try {
      const fmt = new Intl.DateTimeFormat(resolvedLocale, { hour: 'numeric' });
      const opts = fmt.resolvedOptions() as Intl.ResolvedDateTimeFormatOptions & { hour12?: boolean };
      return Boolean(opts.hour12);
    } catch {
      return false;
    }
  }, [timeFormat, resolvedLocale]);

  const [hStr, mStr] = (value || '00:00').split(':');
  const h24 = Math.max(0, Math.min(23, parseInt(hStr || '0', 10) || 0));
  const m = Math.max(0, Math.min(59, parseInt(mStr || '0', 10) || 0));

  const meridiem: 'AM' | 'PM' = h24 < 12 ? 'AM' : 'PM';
  const h12Display = ((h24 % 12) || 12);

  const minuteOptions = useMemo(() => {
    const opts: number[] = [];
    for (let i = 0; i < 60; i += minuteStep) opts.push(i);
    // Ensure the current minute is selectable even if it's not on the step grid.
    if (!opts.includes(m)) {
      opts.push(m);
      opts.sort((a, b) => a - b);
    }
    return opts;
  }, [m, minuteStep]);

  const hourOptions = useMemo(() => {
    if (hour12) return Array.from({ length: 12 }, (_, i) => i + 1); // 1..12
    return Array.from({ length: 24 }, (_, i) => i); // 0..23
  }, [hour12]);

  function emit(nextH24: number, nextM: number) {
    const hh = nextH24 < 10 ? `0${nextH24}` : `${nextH24}`;
    const mm = nextM < 10 ? `0${nextM}` : `${nextM}`;
    onChange(`${hh}:${mm}`);
  }

  function onHourChange(raw: string) {
    const v = parseInt(raw, 10);
    if (Number.isNaN(v)) return;
    if (hour12) {
      // Convert (1..12, meridiem) -> 0..23
      const base = v % 12; // 12 -> 0
      const next = meridiem === 'PM' ? base + 12 : base;
      emit(next, m);
    } else {
      emit(v, m);
    }
  }

  function onMinuteChange(raw: string) {
    const v = parseInt(raw, 10);
    if (Number.isNaN(v)) return;
    emit(h24, v);
  }

  function onMeridiemChange(next: 'AM' | 'PM') {
    if (next === meridiem) return;
    const base = h24 % 12;
    const nextH = next === 'PM' ? base + 12 : base;
    emit(nextH, m);
  }

  const selectClass =
    'border border-gray-300 rounded px-1.5 py-1 text-sm bg-white focus:outline-none focus:ring-2 focus:ring-green-500';

  return (
    <div className="inline-flex items-center gap-1" aria-label={ariaLabel}>
      <select
        value={hour12 ? h12Display : h24}
        onChange={(e) => onHourChange(e.target.value)}
        className={selectClass}
        aria-label="Hour"
      >
        {hourOptions.map((h) => (
          <option key={h} value={h}>
            {hour12 ? h : h < 10 ? `0${h}` : h}
          </option>
        ))}
      </select>
      <span className="text-gray-500">:</span>
      <select
        value={m}
        onChange={(e) => onMinuteChange(e.target.value)}
        className={selectClass}
        aria-label="Minute"
      >
        {minuteOptions.map((mm) => (
          <option key={mm} value={mm}>
            {mm < 10 ? `0${mm}` : mm}
          </option>
        ))}
      </select>
      {hour12 && (
        <select
          value={meridiem}
          onChange={(e) => onMeridiemChange(e.target.value as 'AM' | 'PM')}
          className={selectClass}
          aria-label="AM or PM"
        >
          <option value="AM">AM</option>
          <option value="PM">PM</option>
        </select>
      )}
    </div>
  );
}
