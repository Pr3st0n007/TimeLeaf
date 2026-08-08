'use client';
import { useEffect, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { useI18n } from '@/lib/useI18n';

interface Calendar {
  id: string;
  name: string;
  color: string;
}

export interface TaskFiltersState {
  status?: string;
  priority?: string;
  calendar_id?: string;
  due?: 'today' | 'week' | 'overdue';
  search?: string;
}

interface Props {
  filters: TaskFiltersState;
  onChange: (filters: TaskFiltersState) => void;
}

const STATUS_OPTIONS = [
  { labelKey: 'taskFilter.all', value: '' },
  { labelKey: 'taskFilter.open', value: 'open' },
  { labelKey: 'taskFilter.inProgress', value: 'in_progress' },
  { labelKey: 'taskFilter.done', value: 'done' },
  { labelKey: 'taskFilter.cancelled', value: 'cancelled' },
];

const DUE_OPTIONS: { labelKey: string; value: TaskFiltersState['due'] }[] = [
  { labelKey: 'taskFilter.today', value: 'today' },
  { labelKey: 'taskFilter.thisWeek', value: 'week' },
  { labelKey: 'taskFilter.overdue', value: 'overdue' },
];

export function TaskFilters({ filters, onChange }: Props) {
  const { tr } = useI18n();
  const [searchDraft, setSearchDraft] = useState(filters.search ?? '');
  const debounceRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const latestFiltersRef = useRef(filters);
  const latestOnChangeRef = useRef(onChange);

  useEffect(() => {
    latestFiltersRef.current = filters;
    latestOnChangeRef.current = onChange;
  }, [filters, onChange]);

  const { data: calRes } = useQuery({
    queryKey: ['calendars'],
    queryFn: () => getApiClient().get<Calendar[]>('/api/v1/calendars'),
  });
  const calendars = calRes?.data ?? [];

  // Debounce only the search draft while merging against the latest filters.
  // This prevents a pending callback from restoring an earlier status, priority,
  // calendar, or due selection after the user changes it.
  useEffect(() => {
    if (debounceRef.current) clearTimeout(debounceRef.current);
    debounceRef.current = setTimeout(() => {
      latestOnChangeRef.current({
        ...latestFiltersRef.current,
        search: searchDraft || undefined,
      });
    }, 300);
    return () => {
      if (debounceRef.current) clearTimeout(debounceRef.current);
    };
  }, [searchDraft]);


  function setStatus(value: string) {
    onChange({ ...filters, status: value || undefined });
  }

  function setDue(value: TaskFiltersState['due']) {
    onChange({ ...filters, due: filters.due === value ? undefined : value });
  }

  return (
    <div className="mb-4 space-y-3 bg-white rounded-lg shadow p-4">
      {/* Search */}
      <div>
        <input
          type="search"
          value={searchDraft}
          onChange={(e) => setSearchDraft(e.target.value)}
          placeholder={tr('taskFilter.searchPlaceholder')}
          className="w-full border border-gray-300 rounded px-3 py-2 text-sm"
        />
      </div>

      <div className="flex flex-wrap gap-3 items-center">
        {/* Status chips */}
        <div className="flex gap-1 flex-wrap">
          {STATUS_OPTIONS.map((opt) => (
            <button
              key={opt.value}
              onClick={() => setStatus(opt.value)}
              className={`px-2.5 py-1 rounded-full text-xs font-medium border transition-colors ${
                (filters.status ?? '') === opt.value
                  ? 'bg-green-600 text-white border-green-600'
                  : 'bg-white text-gray-600 border-gray-300 hover:border-green-400'
              }`}
            >
              {tr(opt.labelKey)}
            </button>
          ))}
        </div>

        {/* Priority */}
        <select
          value={filters.priority ?? ''}
          onChange={(e) => onChange({ ...filters, priority: e.target.value || undefined })}
          className="border border-gray-300 rounded px-2 py-1 text-sm"
        >
          <option value="">{tr('taskFilter.allPriorities')}</option>
          <option value="low">{tr('taskFilter.low')}</option>
          <option value="medium">{tr('taskFilter.medium')}</option>
          <option value="high">{tr('taskFilter.high')}</option>
          <option value="urgent">{tr('taskFilter.urgent')}</option>
        </select>

        {/* Calendar */}
        <select
          value={filters.calendar_id ?? ''}
          onChange={(e) => onChange({ ...filters, calendar_id: e.target.value || undefined })}
          className="border border-gray-300 rounded px-2 py-1 text-sm"
        >
          <option value="">{tr('taskFilter.allCalendars')}</option>
          {calendars.map((c) => (
            <option key={c.id} value={c.id}>{c.name}</option>
          ))}
        </select>

        {/* Due quick-filter */}
        <div className="flex gap-1">
          {DUE_OPTIONS.map((opt) => (
            <button
              key={opt.value}
              onClick={() => setDue(opt.value)}
              className={`px-2.5 py-1 rounded-full text-xs font-medium border transition-colors ${
                filters.due === opt.value
                  ? 'bg-blue-600 text-white border-blue-600'
                  : 'bg-white text-gray-600 border-gray-300 hover:border-blue-400'
              }`}
            >
              {tr(opt.labelKey)}
            </button>
          ))}
        </div>
      </div>
    </div>
  );
}
