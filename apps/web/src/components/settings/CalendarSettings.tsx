'use client';
import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { TIMEZONES } from '@/lib/timezones';
import { useAuthStore } from '@/store/auth.store';

interface Calendar {
  id: string;
  name: string;
  color: string;
  timezone: string;
  default_event_duration_minutes: number;
  default_event_start_hour: number;
}

export function CalendarSettings() {
  const queryClient = useQueryClient();
  const userTz = useAuthStore((s) => s.user?.timezone) ?? 'UTC';

  const [newName, setNewName] = useState('');
  const [newColor, setNewColor] = useState('#2E6F40');
  const [newTimezone, setNewTimezone] = useState(userTz);
  const [newDuration, setNewDuration] = useState(60);
  const [newStartHour, setNewStartHour] = useState(12);
  const [error, setError] = useState<string | null>(null);

  const { data: calRes } = useQuery({
    queryKey: ['calendars'],
    queryFn: () => getApiClient().get<Calendar[]>('/api/v1/calendars'),
  });

  const calendars = calRes?.data ?? [];

  const createMut = useMutation({
    mutationFn: () =>
      getApiClient().post('/api/v1/calendars', {
        name: newName,
        color: newColor,
        timezone: newTimezone,
        default_event_duration_minutes: newDuration,
        default_event_start_hour: newStartHour,
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['calendars'] });
      setNewName('');
      setError(null);
    },
    onError: () => setError('Failed to create calendar'),
  });

  return (
    <section className="bg-white rounded-xl shadow-sm border border-gray-200 p-6">
      <h2 className="text-lg font-semibold text-gray-800 mb-4">Calendars</h2>

      {error && <p className="text-red-500 text-sm bg-red-50 p-2 rounded mb-3">{error}</p>}

      <ul className="space-y-3 mb-6">
        {calendars.map((cal) => (
          <CalendarRow key={cal.id} calendar={cal} />
        ))}
      </ul>

      <div>
        <h3 className="text-sm font-medium text-gray-700 mb-3">Create new calendar</h3>
        <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
          <label className="flex flex-col gap-1 text-xs text-gray-600">
            Name
            <input
              value={newName}
              onChange={(e) => setNewName(e.target.value)}
              placeholder="Calendar name"
              className="border border-gray-300 rounded px-3 py-2 text-sm"
            />
          </label>
          <label className="flex flex-col gap-1 text-xs text-gray-600">
            Color
            <input
              type="color"
              value={newColor}
              onChange={(e) => setNewColor(e.target.value)}
              className="h-9 w-full cursor-pointer border border-gray-300 rounded"
            />
          </label>
          <label className="flex flex-col gap-1 text-xs text-gray-600">
            Timezone
            <select
              value={newTimezone}
              onChange={(e) => setNewTimezone(e.target.value)}
              className="border border-gray-300 rounded px-3 py-2 text-sm"
            >
              {TIMEZONES.map((tz) => (
                <option key={tz} value={tz}>{tz}</option>
              ))}
            </select>
          </label>
          <label className="flex flex-col gap-1 text-xs text-gray-600">
            Default duration (min)
            <input
              type="number"
              min={1}
              max={1440}
              value={newDuration}
              onChange={(e) => setNewDuration(Math.max(1, Math.min(1440, parseInt(e.target.value, 10) || 60)))}
              className="border border-gray-300 rounded px-3 py-2 text-sm"
            />
          </label>
          <label className="flex flex-col gap-1 text-xs text-gray-600">
            Default start hour (0–23)
            <input
              type="number"
              min={0}
              max={23}
              value={newStartHour}
              onChange={(e) => setNewStartHour(Math.max(0, Math.min(23, parseInt(e.target.value, 10) || 0)))}
              className="border border-gray-300 rounded px-3 py-2 text-sm"
            />
          </label>
        </div>
        <div className="mt-3 flex justify-end">
          <button
            onClick={() => { setError(null); createMut.mutate(); }}
            disabled={!newName || createMut.isPending}
            className="bg-green-600 text-white px-4 py-2 rounded text-sm hover:bg-green-700 disabled:opacity-50"
          >
            {createMut.isPending ? '…' : 'Create calendar'}
          </button>
        </div>
      </div>
    </section>
  );
}

function CalendarRow({ calendar }: { calendar: Calendar }) {
  const queryClient = useQueryClient();
  const [editing, setEditing] = useState(false);
  const [name, setName] = useState(calendar.name);
  const [color, setColor] = useState(calendar.color);
  const [timezone, setTimezone] = useState(calendar.timezone);
  const [duration, setDuration] = useState(calendar.default_event_duration_minutes);
  const [startHour, setStartHour] = useState(calendar.default_event_start_hour);
  const [err, setErr] = useState<string | null>(null);

  const updateMut = useMutation({
    mutationFn: () =>
      getApiClient().patch(`/api/v1/calendars/${calendar.id}`, {
        name,
        color,
        timezone,
        default_event_duration_minutes: duration,
        default_event_start_hour: startHour,
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['calendars'] });
      setEditing(false);
      setErr(null);
    },
    onError: () => setErr('Failed to save'),
  });

  if (!editing) {
    return (
      <li className="flex items-center gap-3 py-2 border-b border-gray-100">
        <span className="w-4 h-4 rounded-full shrink-0" style={{ backgroundColor: calendar.color }} />
        <div className="flex-1 min-w-0">
          <div className="text-sm text-gray-800 truncate">{calendar.name}</div>
          <div className="text-xs text-gray-500">
            {calendar.timezone} · default {calendar.default_event_duration_minutes} min @ {String(calendar.default_event_start_hour).padStart(2, '0')}:00
          </div>
        </div>
        <button
          onClick={() => setEditing(true)}
          className="text-xs text-green-700 hover:underline"
        >
          Edit
        </button>
      </li>
    );
  }

  return (
    <li className="border border-gray-200 rounded-lg p-3 space-y-2">
      <div className="grid grid-cols-1 md:grid-cols-2 gap-2">
        <label className="flex flex-col gap-1 text-xs text-gray-600">
          Name
          <input
            value={name}
            onChange={(e) => setName(e.target.value)}
            className="border border-gray-300 rounded px-3 py-2 text-sm"
          />
        </label>
        <label className="flex flex-col gap-1 text-xs text-gray-600">
          Color
          <input
            type="color"
            value={color}
            onChange={(e) => setColor(e.target.value)}
            className="h-9 w-full cursor-pointer border border-gray-300 rounded"
          />
        </label>
        <label className="flex flex-col gap-1 text-xs text-gray-600">
          Timezone
          <select
            value={timezone}
            onChange={(e) => setTimezone(e.target.value)}
            className="border border-gray-300 rounded px-3 py-2 text-sm"
          >
            {TIMEZONES.map((tz) => (
              <option key={tz} value={tz}>{tz}</option>
            ))}
          </select>
        </label>
        <label className="flex flex-col gap-1 text-xs text-gray-600">
          Default duration (min)
          <input
            type="number"
            min={1}
            max={1440}
            value={duration}
            onChange={(e) => setDuration(Math.max(1, Math.min(1440, parseInt(e.target.value, 10) || 60)))}
            className="border border-gray-300 rounded px-3 py-2 text-sm"
          />
        </label>
        <label className="flex flex-col gap-1 text-xs text-gray-600">
          Default start hour (0–23)
          <input
            type="number"
            min={0}
            max={23}
            value={startHour}
            onChange={(e) => setStartHour(Math.max(0, Math.min(23, parseInt(e.target.value, 10) || 0)))}
            className="border border-gray-300 rounded px-3 py-2 text-sm"
          />
        </label>
      </div>
      {err && <p className="text-red-500 text-xs">{err}</p>}
      <div className="flex justify-end gap-2 pt-1">
        <button
          onClick={() => setEditing(false)}
          className="text-sm text-gray-600 px-3 py-1.5 rounded hover:bg-gray-100"
        >
          Cancel
        </button>
        <button
          onClick={() => updateMut.mutate()}
          disabled={updateMut.isPending || !name}
          className="bg-green-600 text-white px-3 py-1.5 rounded text-sm hover:bg-green-700 disabled:opacity-50"
        >
          {updateMut.isPending ? 'Saving…' : 'Save'}
        </button>
      </div>
    </li>
  );
}
