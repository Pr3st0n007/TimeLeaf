'use client';
import { useEffect, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { usePreferences } from '@/lib/usePreferences';
import { formatDate } from '@/lib/formatting';
import { colorForDisplay } from '@/lib/colors';
import type { Event } from '@timeleaf/shared';

const SEARCH_DEBOUNCE_MS = 300;
const SEARCH_LIMIT = 20;

interface CalendarInfo {
  id: string;
  name: string;
  color: string;
}

interface Props {
  calendars: CalendarInfo[];
  displayTz: string;
  /** Called when the user picks a result. */
  onSelect: (event: Event) => void;
}

export function EventSearch({ calendars, displayTz, onSelect }: Props) {
  const prefs = usePreferences();
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState('');
  const [debounced, setDebounced] = useState('');
  const containerRef = useRef<HTMLDivElement>(null);
  const inputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    const timer = setTimeout(() => setDebounced(query.trim()), SEARCH_DEBOUNCE_MS);
    return () => clearTimeout(timer);
  }, [query]);

  // Close on outside click.
  useEffect(() => {
    if (!open) return;
    function handleClick(e: MouseEvent) {
      if (containerRef.current && !containerRef.current.contains(e.target as Node)) {
        setOpen(false);
      }
    }
    document.addEventListener('mousedown', handleClick);
    return () => document.removeEventListener('mousedown', handleClick);
  }, [open]);

  const { data: results, isFetching, isError } = useQuery({
    queryKey: ['event-search', debounced],
    queryFn: async () => {
      const params = new URLSearchParams({ query: debounced, limit: String(SEARCH_LIMIT) });
      const res = await getApiClient().get<Event[]>(`/api/v1/events/search?${params.toString()}`);
      if (res.error) throw new Error(res.error.message);
      return res.data ?? [];
    },
    enabled: open && debounced.length > 0,
  });

  const calendarMap = Object.fromEntries(calendars.map((calendar) => [calendar.id, calendar]));
  const fmtOpts = { tz: displayTz, dateFormat: prefs.dateFormat, timeFormat: prefs.timeFormat, locale: prefs.locale };

  function handlePick(event: Event) {
    setOpen(false);
    setQuery('');
    setDebounced('');
    onSelect(event);
  }

  return (
    <div ref={containerRef} className="relative">
      {!open ? (
        <button
          type="button"
          onClick={() => {
            setOpen(true);
            // Focus after the input renders.
            setTimeout(() => inputRef.current?.focus(), 0);
          }}
          aria-label="Search events"
          className="rounded p-1.5 text-gray-500 hover:bg-gray-100 hover:text-gray-700"
        >
          🔍
        </button>
      ) : (
        <div className="flex items-center gap-1">
          <input
            ref={inputRef}
            type="search"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === 'Escape') {
                setOpen(false);
                setQuery('');
              }
            }}
            placeholder="Search events…"
            aria-label="Search events"
            className="w-48 rounded border border-gray-300 px-3 py-1.5 text-sm focus:outline-none focus:ring-2 focus:ring-green-500 sm:w-64"
          />
          <button
            type="button"
            onClick={() => {
              setOpen(false);
              setQuery('');
            }}
            aria-label="Close search"
            className="rounded p-1 text-gray-400 hover:text-gray-600"
          >
            ×
          </button>
        </div>
      )}

      {open && debounced.length > 0 && (
        <div
          className="absolute right-0 top-full z-50 mt-1 max-h-80 w-72 overflow-y-auto rounded-lg border border-gray-200 bg-white shadow-xl sm:w-80"
          role="listbox"
          aria-label="Search results"
        >
          {isFetching && (results?.length ?? 0) === 0 && (
            <p className="px-4 py-3 text-center text-xs text-gray-400">Searching…</p>
          )}
          {isError && (
            <p className="px-4 py-3 text-center text-xs text-red-600">Search failed. Try again.</p>
          )}
          {!isFetching && !isError && (results?.length ?? 0) === 0 && (
            <p className="px-4 py-3 text-center text-xs text-gray-400">No events found.</p>
          )}
          {(results ?? []).map((event) => {
            const calendar = calendarMap[event.calendar_id];
            const calendarColor = colorForDisplay(calendar?.color);
            const labelColor = event.visibility === 'full' ? event.label_color : null;
            const hasEventLabelColor = labelColor != null;
            const eventColor = colorForDisplay(labelColor, calendarColor);
            return (
              <button
                key={`${event.id}_${event.start_at}`}
                type="button"
                role="option"
                aria-selected="false"
                aria-label={`${event.title}${calendar?.name ? `, ${calendar.name}` : ''}, ${formatDate(event.start_at, fmtOpts)}`}
                onClick={() => handlePick(event)}
                className="flex w-full items-center gap-2 border-b border-gray-50 px-3 py-2 text-left hover:bg-gray-50"
              >
                <span className="flex shrink-0 items-center gap-1" aria-hidden="true">
                  <span
                    className="calendar-color-marker h-3 w-1 rounded-sm"
                    style={{ backgroundColor: calendarColor }}
                  />
                  {hasEventLabelColor && (
                    <span
                      className="event-label-color-marker h-2.5 w-2.5 rounded-full"
                      style={{ backgroundColor: eventColor }}
                    />
                  )}
                </span>
                <span className="min-w-0 flex-1">
                  <span className="block truncate text-sm text-gray-800">
                    {event.pinned && <span aria-hidden="true">📌 </span>}
                    {event.title}
                  </span>
                  <span className="block text-xs text-gray-500">
                    {formatDate(event.start_at, fmtOpts)}
                  </span>
                </span>
              </button>
            );
          })}
        </div>
      )}
    </div>
  );
}
