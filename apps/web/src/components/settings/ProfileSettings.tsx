'use client';
import { useState } from 'react';
import { useMutation } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { useAuthStore } from '@/store/auth.store';
import type { User } from '@timeleaf/shared';
import { TIMEZONES, getBrowserTimezone } from '@/lib/timezones';

export function ProfileSettings() {
  const user = useAuthStore((s) => s.user);
  const setUser = useAuthStore((s) => s.setUser);
  const [displayName, setDisplayName] = useState(user?.display_name ?? '');
  const [timezone, setTimezone] = useState(user?.timezone ?? 'UTC');
  const [useBrowserTz, setUseBrowserTz] = useState<boolean>(user?.use_browser_timezone ?? false);
  const [success, setSuccess] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const browserTz = getBrowserTimezone();

  const saveMut = useMutation({
    mutationFn: () =>
      getApiClient().patch<User>('/api/v1/users/me', {
        display_name: displayName,
        timezone,
        use_browser_timezone: useBrowserTz,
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
          <label className="block text-sm font-medium text-gray-700 mb-1">Email</label>
          <input
            value={user?.email ?? ''}
            disabled
            className="w-full border border-gray-200 rounded px-3 py-2 text-sm bg-gray-50 text-gray-500"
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
