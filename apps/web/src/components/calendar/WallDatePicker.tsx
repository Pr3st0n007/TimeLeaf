'use client';

import { useRef } from 'react';
import type { DateFormat } from '@timeleaf/shared';
import { formatDate } from '@/lib/formatting';

/**
 * Date picker that shows the selected date using the user's `date_format`
 * preference. The native `<input type="date">` UI is browser/OS-locale
 * controlled and ignores app-level prefs, so we render a styled button with
 * the formatted value and overlay an invisible native date input that
 * delivers the actual picker UI.
 *
 * Value is a "YYYY-MM-DD" wall-clock date string.
 */
export function WallDatePicker({
  value,
  onChange,
  dateFormat,
  locale,
  min,
  max,
  ariaLabel,
  required,
  disabled,
}: {
  value: string; // "YYYY-MM-DD"
  onChange: (next: string) => void;
  dateFormat: DateFormat;
  locale?: string;
  min?: string;
  max?: string;
  ariaLabel?: string;
  required?: boolean;
  disabled?: boolean;
}) {
  const inputRef = useRef<HTMLInputElement>(null);

  const display = value
    ? formatDate(value, { tz: 'UTC', dateFormat, timeFormat: 'h24', locale })
    : 'Select date';

  function openPicker() {
    if (disabled) return;
    const el = inputRef.current;
    if (!el) return;
    try {
      // Modern browsers (Chromium, Firefox 101+, Safari 16+).
      (el as HTMLInputElement & { showPicker?: () => void }).showPicker?.();
    } catch {
      // Some browsers throw if not user-initiated; the overlay input click
      // below already produces the same result.
    }
  }

  function handleKeyDown(e: React.KeyboardEvent<HTMLButtonElement>) {
    if (e.key === 'Enter' || e.key === ' ') {
      e.preventDefault();
      openPicker();
    }
  }

  return (
    <span className="relative inline-block">
      <button
        type="button"
        onClick={openPicker}
        onKeyDown={handleKeyDown}
        disabled={disabled}
        aria-label={ariaLabel}
        className={
          'border border-gray-300 rounded px-2 py-1 text-sm bg-white text-left ' +
          'focus:outline-none focus:ring-2 focus:ring-green-500 ' +
          'disabled:opacity-50 disabled:cursor-not-allowed ' +
          (value ? 'text-gray-900' : 'text-gray-400')
        }
      >
        {display}
      </button>
      <input
        ref={inputRef}
        type="date"
        value={value}
        onChange={(e) => onChange(e.target.value)}
        min={min}
        max={max}
        required={required}
        disabled={disabled}
        aria-hidden="true"
        tabIndex={-1}
        className="absolute inset-0 opacity-0 pointer-events-none"
      />
    </span>
  );
}
