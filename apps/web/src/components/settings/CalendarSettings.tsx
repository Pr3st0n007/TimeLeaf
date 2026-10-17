'use client';
import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { CalendarAdminSheet } from '@/components/calendar/CalendarAdminSheet';
import { useI18n } from '@/lib/useI18n';
import type { Group, Person, Visibility } from '@timeleaf/shared';
import { visibilityLabels } from './PeopleSettings';

interface Calendar {
  id: string;
  name: string;
  color: string;
  owner_id: string | null;
  group_id?: string | null;
  default_visibility?: Visibility;
  default_event_duration_minutes: number;
  default_event_start_hour: number;
}

export function CalendarSettings() {
  const { tr } = useI18n();
  const queryClient = useQueryClient();

  const [newName, setNewName] = useState('');
  const [newColor, setNewColor] = useState('#2E6F40');
  const [newDuration, setNewDuration] = useState(60);
  const [newStartHour, setNewStartHour] = useState(12);
  const [ownership, setOwnership] = useState('self');
  const [defaultVisibility, setDefaultVisibility] = useState<Visibility>('full');
  const groups = useQuery({ queryKey: ['calendar-owner-groups'], queryFn: () => getApiClient().get<Group[]>('/api/v1/groups') });
  const people = useQuery({ queryKey: ['calendar-owner-people'], queryFn: () => getApiClient().get<Person[]>('/api/v1/people') });
  const [selectedCalendarId, setSelectedCalendarId] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const { data: calRes } = useQuery({
    queryKey: ['calendars'],
    queryFn: () => getApiClient().get<Calendar[]>('/api/v1/calendars'),
  });

  const calendars = calRes?.data ?? [];
  const selectedCalendar = calendars.find((calendar) => calendar.id === selectedCalendarId) ?? null;

  const createMut = useMutation({
    mutationFn: async () => {
      const response = await getApiClient().post('/api/v1/calendars', {
        name: newName,
        color: newColor,
        default_event_duration_minutes: newDuration,
        default_event_start_hour: newStartHour,
        default_visibility: defaultVisibility,
        ...(ownership.startsWith('group:') ? { group_id: ownership.slice(6) } : ownership.startsWith('person:') ? { owner_id: ownership.slice(7) } : {}),
      });
      if (response.error) throw new Error(response.error.message);
      return response;
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['calendars'] });
      setNewName('');
      setError(null);
    },
    onError: () => setError(tr('calendarSettings.failedCreate')),
  });

  return (
    <section className="bg-white rounded-xl shadow-sm border border-gray-200 p-6">
      <h2 className="text-lg font-semibold text-gray-800 mb-4">{tr('calendarSettings.title')}</h2>

      {error && <p className="text-red-500 text-sm bg-red-50 p-2 rounded mb-3">{error}</p>}

      <ul className="space-y-3 mb-6">
        {calendars.map((cal) => (
          <li key={cal.id} className="flex items-center gap-3 py-2 border-b border-gray-100">
            <span className="w-4 h-4 rounded-full shrink-0" style={{ backgroundColor: cal.color }} />
            <div className="flex-1 min-w-0">
              <div className="text-sm text-gray-800 truncate">{cal.name}</div>
              <div className="text-xs text-gray-500">
                {tr('calendarSettings.defaultLine')} {cal.default_event_duration_minutes} min @ {String(cal.default_event_start_hour).padStart(2, '0')}:00
              </div>
            </div>
            <button
              onClick={() => setSelectedCalendarId(cal.id)}
              className="text-xs text-green-700 hover:underline"
            >
              {tr('calendarSettings.openSettings')}
            </button>
          </li>
        ))}
      </ul>

      {selectedCalendar && (
        <div className="mb-6">
          <CalendarAdminSheet
            calendar={selectedCalendar}
            embedded
            onClose={() => {
              setSelectedCalendarId(null);
              queryClient.invalidateQueries({ queryKey: ['calendars'] });
            }}
          />
        </div>
      )}

      <div className="rounded-xl border border-gray-200 bg-white shadow-sm overflow-hidden">
        <div className="p-4 border-b border-gray-200">
          <h3 className="font-semibold text-gray-800">{tr('calendarSettings.createTitle')}</h3>
        </div>
        <div className="p-4 space-y-4">
          <label className="flex flex-col gap-1 text-xs text-gray-600">Owner
            <select value={ownership} onChange={(event) => setOwnership(event.target.value)} className="rounded border border-gray-300 px-3 py-2 text-sm">
              <option value="self">My profile</option>
              {(people.data?.data ?? []).filter((person) => person.can_manage).map((person) => <option key={person.id} value={`person:${person.id}`}>{person.display_name}</option>)}
              {(groups.data?.data ?? []).filter((group) => group.accepted_at && group.role === 'admin').map((group) => <option key={group.id} value={`group:${group.id}`}>{group.name}</option>)}
            </select>
          </label>
          <label className="flex flex-col gap-1 text-xs text-gray-600">Default visibility for members
            <select value={defaultVisibility} onChange={(event) => setDefaultVisibility(event.target.value as Visibility)} className="rounded border border-gray-300 px-3 py-2 text-sm">
              {Object.entries(visibilityLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
            </select>
          </label>
          <div>
            <label className="block text-xs font-medium text-gray-600 mb-1">{tr('calendarAdmin.calendarName')}</label>
            <input
              value={newName}
              onChange={(e) => setNewName(e.target.value)}
              placeholder={tr('calendarSettings.calendarNamePlaceholder')}
              className="w-full border border-gray-300 rounded px-3 py-1.5 text-sm"
            />
          </div>
          <div>
            <label className="block text-xs font-medium text-gray-600 mb-1">{tr('calendarAdmin.color')}</label>
            <input
              type="color"
              value={newColor}
              onChange={(e) => setNewColor(e.target.value)}
              className="h-8 w-20 cursor-pointer border border-gray-300 rounded"
            />
          </div>
          <div className="grid grid-cols-2 gap-2">
            <label className="flex flex-col gap-1 text-xs text-gray-600">
              {tr('calendarAdmin.defaultDuration')}
              <input
                type="number"
                min={1}
                max={1440}
                value={newDuration}
                onChange={(e) => setNewDuration(Math.max(1, Math.min(1440, parseInt(e.target.value, 10) || 60)))}
                className="border border-gray-300 rounded px-3 py-1.5 text-sm"
              />
            </label>
            <label className="flex flex-col gap-1 text-xs text-gray-600">
              {tr('calendarAdmin.defaultStartHour')}
              <input
                type="number"
                min={0}
                max={23}
                value={newStartHour}
                onChange={(e) => setNewStartHour(Math.max(0, Math.min(23, parseInt(e.target.value, 10) || 0)))}
                className="border border-gray-300 rounded px-3 py-1.5 text-sm"
              />
            </label>
          </div>
          <button
            onClick={() => { setError(null); createMut.mutate(); }}
            disabled={!newName || createMut.isPending}
            className="w-full bg-green-600 text-white py-2 rounded text-sm hover:bg-green-700 disabled:opacity-50"
          >
            {createMut.isPending ? tr('calendarSettings.creating') : tr('calendarSettings.createCalendar')}
          </button>
        </div>
      </div>
    </section>
  );
}
