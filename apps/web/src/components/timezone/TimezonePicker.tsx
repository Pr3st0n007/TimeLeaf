'use client';

import { useEffect, useMemo, useRef, useState } from 'react';
import { TIMEZONES, getBrowserTimezone } from '@/lib/timezones';

interface TimezonePickerProps {
  value: string;
  onChange: (value: string) => void;
  error?: string;
  disabled?: boolean;
}

export function TimezonePicker({ value, onChange, error, disabled }: TimezonePickerProps) {
  const [isOpen, setIsOpen] = useState(false);
  const [query, setQuery] = useState('');
  const [browserTimezone, setBrowserTimezone] = useState<string | null>(null);
  const wrapperRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    setBrowserTimezone(getBrowserTimezone());
  }, []);

  useEffect(() => {
    if (!isOpen) {
      return;
    }

    const handleDocumentClick = (event: MouseEvent) => {
      if (wrapperRef.current && !wrapperRef.current.contains(event.target as Node)) {
        setIsOpen(false);
      }
    };

    document.addEventListener('mousedown', handleDocumentClick);
    return () => document.removeEventListener('mousedown', handleDocumentClick);
  }, [isOpen]);

  const options = useMemo(() => {
    const merged = browserTimezone ? [browserTimezone, ...TIMEZONES] : TIMEZONES;
    return Array.from(new Set(merged));
  }, [browserTimezone]);

  const filteredOptions = useMemo(() => {
    const normalizedQuery = query.trim().toLowerCase();
    if (!normalizedQuery) {
      return options;
    }

    return options.filter((timezone) => {
      const normalizedTimezone = timezone.toLowerCase();
      return normalizedTimezone.includes(normalizedQuery) || normalizedTimezone.replace(/_/g, ' ').includes(normalizedQuery);
    });
  }, [options, query]);

  const selectTimezone = (timezone: string) => {
    onChange(timezone);
    setIsOpen(false);
    setQuery('');
  };

  return (
    <div ref={wrapperRef} className="relative">
      <button
        type="button"
        disabled={disabled}
        onClick={() => {
          if (disabled) {
            return;
          }

          setIsOpen((current) => !current);
          setQuery('');
        }}
        className="mt-1 flex w-full items-center justify-between rounded-md border border-gray-300 bg-white px-3 py-2 text-left text-sm text-gray-900 shadow-sm focus:outline-none focus:ring-2 focus:ring-green-500 disabled:bg-gray-50 disabled:text-gray-500"
        aria-haspopup="listbox"
        aria-expanded={isOpen}
      >
        <span className={value ? 'truncate' : 'text-gray-400'}>{value || 'Select a timezone'}</span>
        <span className="ml-3 text-xs uppercase tracking-wide text-gray-500">Browse</span>
      </button>

      {isOpen && (
        <div className="absolute z-20 mt-2 w-full overflow-hidden rounded-lg border border-gray-200 bg-white shadow-xl">
          <div className="border-b border-gray-100 p-3">
            <input
              autoFocus
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder="Search timezones"
              className="w-full rounded-md border border-gray-300 px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-green-500"
            />
            {browserTimezone && (
              <p className="mt-2 text-xs text-gray-500">Browser timezone: {browserTimezone}</p>
            )}
          </div>

          <div className="max-h-60 overflow-auto p-2" role="listbox" aria-label="Available timezones">
            {browserTimezone && browserTimezone !== value && (
              <button
                type="button"
                onClick={() => selectTimezone(browserTimezone)}
                className="mb-1 flex w-full items-center justify-between rounded-md px-3 py-2 text-left text-sm text-green-700 hover:bg-green-50"
              >
                <span>Use browser timezone</span>
                <span className="ml-3 truncate text-gray-600">{browserTimezone}</span>
              </button>
            )}

            {filteredOptions.length > 0 ? (
              filteredOptions.slice(0, 24).map((timezone) => (
                <button
                  key={timezone}
                  type="button"
                  onClick={() => selectTimezone(timezone)}
                  className={`flex w-full items-center justify-between rounded-md px-3 py-2 text-left text-sm hover:bg-gray-100 ${
                    timezone === value ? 'bg-green-50 text-green-800' : 'text-gray-800'
                  }`}
                >
                  <span className="truncate">{timezone}</span>
                  {timezone === value && <span className="ml-3 text-xs font-medium">Selected</span>}
                </button>
              ))
            ) : (
              <p className="px-3 py-2 text-sm text-gray-500">No matching timezones.</p>
            )}
          </div>
        </div>
      )}

      {error && <p className="mt-1 text-xs text-red-500">{error}</p>}
    </div>
  );
}