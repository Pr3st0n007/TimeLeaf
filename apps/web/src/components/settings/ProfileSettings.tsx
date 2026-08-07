'use client';
import { useState } from 'react';
import { useMutation } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { useAuthStore } from '@/store/auth.store';
import type { User, DateFormat, TimeFormat, WeekStart } from '@timeleaf/shared';
import { TIMEZONES, getBrowserTimezone } from '@/lib/timezones';
import { formatDate, formatTime } from '@/lib/formatting';

const DATE_FORMAT_OPTIONS: { value: DateFormat; label: string }[] = [
  { value: 'auto',      label: 'Auto (browser locale)' },
  { value: 'iso',       label: 'ISO (2026-04-28)' },
  { value: 'eu_dot',    label: 'European (28.04.2026)' },
  { value: 'eu_slash',  label: 'European (28/04/2026)' },
  { value: 'us_slash',  label: 'US (04/28/2026)' },
  { value: 'long',      label: 'Long (April 28, 2026)' },
];

const TIME_FORMAT_OPTIONS: { value: TimeFormat; label: string }[] = [
  { value: 'auto', label: 'Auto (browser locale)' },
  { value: 'h24',  label: '24-hour (14:30)' },
  { value: 'h12',  label: '12-hour (2:30 PM)' },
];

const WEEK_START_OPTIONS: { value: WeekStart; label: string }[] = [
  { value: 1, label: 'Monday' },
  { value: 0, label: 'Sunday' },
];

export function ProfileSettings() {
  const user = useAuthStore((s) => s.user);
  const setUser = useAuthStore((s) => s.setUser);
  const [displayName, setDisplayName] = useState(user?.display_name ?? '');
  const [timezone, setTimezone] = useState(user?.timezone ?? 'UTC');
  const [useBrowserTz, setUseBrowserTz] = useState<boolean>(user?.use_browser_timezone ?? false);
  const [dateFormat, setDateFormat] = useState<DateFormat>((user?.date_format ?? 'auto') as DateFormat);
  const [timeFormat, setTimeFormat] = useState<TimeFormat>((user?.time_format ?? 'auto') as TimeFormat);
  const [weekStart, setWeekStart] = useState<WeekStart>(((user?.week_start ?? 1) as WeekStart));
  const [success, setSuccess] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const browserTz = getBrowserTimezone();
  const effectiveTz = useBrowserTz ? browserTz : timezone || 'UTC';
  const previewIso = new Date().toISOString();
  const datePreview = formatDate(previewIso, { tz: effectiveTz, dateFormat, timeFormat });
  const timePreview = formatTime(previewIso, { tz: effectiveTz, dateFormat, timeFormat });

  const saveMut = useMutation({
    mutationFn: () =>
      getApiClient().patch<User>('/api/v1/users/me', {
        display_name: displayName,
        timezone,
        use_browser_timezone: useBrowserTz,
        date_format: dateFormat,
        time_format: timeFormat,
        week_start: weekStart,
      }),
    onSuccess: (res) => {
      if (res.data) setUser(res.data);
      setSuccess(true);
      setError(null);
    },
    onError: () => {
      setError('Failed to update profile');
      setSuccess(false);
    },
  });

  return (
    <section className="bg-white rounded-xl shadow-sm border border-gray-200 p-6">
      <h2 className="text-lg font-semibold text-gray-800 mb-4">Profile</h2>

      {success && <p className="text-green-600 text-sm bg-green-50 p-2 rounded mb-3">Profile updated</p>}
      {error && <p className="text-red-500 text-sm bg-red-50 p-2 rounded mb-3">{error}</p>}

      <div className="space-y-4">
        <div>
          <label className="block text-sm font-medium text-gray-700 mb-1">Username</label>
          <input
            value={user?.username ?? ''}
            disabled
            className="w-full border border-gray-200 rounded px-3 py-2 text-sm bg-gray-50 text-gray-500"
          />
        </div>

        <div>
          <label className="block text-sm font-medium text-gray-700 mb-1">Email</label>
          <input
            value={user?.email ?? ''}
            disabled
            className="w-full border border-gray-200 rounded px-3 py-2 text-sm bg-gray-50 text-gray-500"
            placeholder="Not set"
          />
        </div>

        <div>
          <label className="block text-sm font-medium text-gray-700 mb-1">Display name</label>
          <input
            value={displayName}
            onChange={(e) => setDisplayName(e.target.value)}
            className="w-full border border-gray-300 rounded px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-green-500"
          />
        </div>

        <div>
          <label className="flex items-center gap-2 text-sm font-medium text-gray-700 mb-2">
            <input
              type="checkbox"
              checked={useBrowserTz}
              onChange={(e) => setUseBrowserTz(e.target.checked)}
              className="h-4 w-4"
            />
            Use browser timezone ({browserTz})
          </label>
          <label className="block text-sm font-medium text-gray-700 mb-1">Default timezone</label>
          <select
            value={timezone}
            onChange={(e) => setTimezone(e.target.value)}
            disabled={useBrowserTz}
            className="w-full border border-gray-300 rounded px-3 py-2 text-sm disabled:bg-gray-50 disabled:text-gray-500"
          >
            {TIMEZONES.includes(timezone) ? null : <option value={timezone}>{timezone}</option>}
            {TIMEZONES.map((tz) => (
              <option key={tz} value={tz}>{tz}</option>
            ))}
          </select>
          <p className="mt-1 text-xs text-gray-500">
            All event times are stored in UTC and shown in your effective timezone.
          </p>
        </div>

        <div>
          <label htmlFor="date-format" className="block text-sm font-medium text-gray-700 mb-1">Date format</label>
          <select
            id="date-format"
            value={dateFormat}
            onChange={(e) => setDateFormat(e.target.value as DateFormat)}
            className="w-full border border-gray-300 rounded px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-green-500"
          >
            {DATE_FORMAT_OPTIONS.map((o) => (
              <option key={o.value} value={o.value}>{o.label}</option>
            ))}
          </select>
          <p className="mt-1 text-xs text-gray-500">Preview: {datePreview}</p>
        </div>

        <div>
          <label htmlFor="time-format" className="block text-sm font-medium text-gray-700 mb-1">Time format</label>
          <select
            id="time-format"
            value={timeFormat}
            onChange={(e) => setTimeFormat(e.target.value as TimeFormat)}
            className="w-full border border-gray-300 rounded px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-green-500"
          >
            {TIME_FORMAT_OPTIONS.map((o) => (
              <option key={o.value} value={o.value}>{o.label}</option>
            ))}
          </select>
          <p className="mt-1 text-xs text-gray-500">Preview: {timePreview}</p>
        </div>

        <div>
          <label htmlFor="week-start" className="block text-sm font-medium text-gray-700 mb-1">Week starts on</label>
          <select
            id="week-start"
            value={weekStart}
            onChange={(e) => setWeekStart(Number(e.target.value) as WeekStart)}
            className="w-full border border-gray-300 rounded px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-green-500"
          >
            {WEEK_START_OPTIONS.map((o) => (
              <option key={o.value} value={o.value}>{o.label}</option>
            ))}
          </select>
        </div>

        <button
          onClick={() => saveMut.mutate()}
          disabled={saveMut.isPending}
          className="bg-green-600 text-white px-6 py-2 rounded text-sm hover:bg-green-700 disabled:opacity-50"
        >
          {saveMut.isPending ? 'Saving…' : 'Save profile'}
        </button>
      </div>
    </section>
  );
}
