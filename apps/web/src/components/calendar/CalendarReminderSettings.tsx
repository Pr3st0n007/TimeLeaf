'use client';
import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { useI18n } from '@/lib/useI18n';
import { useAuthStore } from '@/store/auth.store';

interface ReminderSettings {
  days_before: number | null;
  time_of_day: string;
  repeat_minutes: number | null;
}
interface EventPreference extends ReminderSettings { mode: 'inherit' | 'off' | 'custom' }

function ReminderFields({ value, onChange, disabled = false }: {
  value: ReminderSettings; onChange: (value: ReminderSettings) => void; disabled?: boolean;
}) {
  const { tr } = useI18n();
  return <fieldset disabled={disabled} className="grid grid-cols-2 gap-3 text-xs text-gray-600">
    <label className="flex flex-col gap-1">{tr('reminders.daysBefore')}
      <input type="number" min={0} max={365} required value={value.days_before ?? 1}
        onChange={(event) => onChange({ ...value, days_before: Number(event.target.value) })} className="rounded border border-gray-300 px-2 py-2" />
    </label>
    <label className="flex flex-col gap-1">{tr('reminders.time')}
      <input type="time" required value={value.time_of_day} onChange={(event) => onChange({ ...value, time_of_day: event.target.value })}
        className="min-w-0 rounded border border-gray-300 px-2 py-2" />
    </label>
    <label className="col-span-2 flex flex-col gap-1">{tr('reminders.repeat')}
      <select value={value.repeat_minutes ?? ''} onChange={(event) => onChange({ ...value, repeat_minutes: event.target.value ? Number(event.target.value) : null })}
        className="rounded border border-gray-300 px-2 py-2">
        <option value="">{tr('reminders.once')}</option>
        <option value={60}>{tr('reminders.hourly')}</option>
        <option value={1440}>{tr('reminders.daily')}</option>
        <option value={10080}>{tr('reminders.weekly')}</option>
      </select>
    </label>
    {value.repeat_minutes !== null && <p className="col-span-2 text-amber-800">{tr('reminders.untilConfirmed')}</p>}
  </fieldset>;
}

function DefaultsForm({ calendarId, initial }: { calendarId: string; initial: ReminderSettings }) {
  const { tr } = useI18n();
  const client = useQueryClient();
  const [value, setValue] = useState(initial);
  const mutation = useMutation({
    mutationFn: async () => {
      const response = await getApiClient().put(`/api/v1/calendars/${calendarId}/reminders`, value);
      if (response.error) throw new Error(response.error.message);
    },
    onSuccess: () => client.invalidateQueries({ queryKey: ['calendar-reminders', calendarId] }),
  });
  return <form onSubmit={(event) => { event.preventDefault(); mutation.mutate(); }} className="space-y-3">
    <label className="flex items-center gap-2 text-sm">
      <input type="checkbox" checked={value.days_before !== null} onChange={(event) => setValue({ ...value, days_before: event.target.checked ? 1 : null })} />
      {tr('reminders.defaultEnabled')}
    </label>
    {value.days_before !== null && <ReminderFields value={value} onChange={setValue} disabled={mutation.isPending} />}
    {mutation.isError && <p role="alert" className="text-sm text-red-600">{tr('reminders.failed')}</p>}
    {mutation.isSuccess && <p role="status" className="text-sm text-green-700">{tr('reminders.saved')}</p>}
    <button disabled={mutation.isPending} className="rounded bg-green-700 px-3 py-2 text-sm text-white disabled:opacity-50">{tr('reminders.save')}</button>
  </form>;
}

export function CalendarReminderSettings({ calendarId, isOwner }: { calendarId: string; isOwner: boolean }) {
  const { tr } = useI18n();
  const user = useAuthStore((state) => state.user);
  const client = useQueryClient();
  const query = useQuery({
    queryKey: ['calendar-reminders', calendarId],
    queryFn: async () => {
      const response = await getApiClient().get<{ defaults: ReminderSettings; subscription: { enabled: boolean; timezone: string } }>(`/api/v1/calendars/${calendarId}/reminders`);
      if (response.error || !response.data) throw new Error(response.error?.message ?? 'No data');
      return response.data;
    },
  });
  const subscription = useMutation({
    mutationFn: async (enabled: boolean) => {
      const timezone = user?.use_browser_timezone ? Intl.DateTimeFormat().resolvedOptions().timeZone : user?.timezone ?? 'UTC';
      const response = await getApiClient().put(`/api/v1/calendars/${calendarId}/reminders/subscription`, { enabled, timezone });
      if (response.error) throw new Error(response.error.message);
    },
    onSuccess: () => client.invalidateQueries({ queryKey: ['calendar-reminders', calendarId] }),
  });
  return <section className="space-y-3 border-t border-gray-200 pt-4" aria-label={tr('reminders.title')}>
    <h3 className="text-sm font-semibold text-gray-800">{tr('reminders.title')}</h3>
    {query.isPending && <p role="status">{tr('reminders.loading')}</p>}
    {(query.isError || subscription.isError) && <p role="alert" className="text-sm text-red-600">{tr('reminders.failed')}</p>}
    {query.data && <>
      {isOwner && <DefaultsForm key={JSON.stringify(query.data.defaults)} calendarId={calendarId} initial={query.data.defaults} />}
      {!isOwner && <p className="text-sm text-gray-600">{query.data.defaults.days_before === null ? tr('reminders.disabled') : `${query.data.defaults.days_before} ${tr('reminders.daysBefore')} · ${query.data.defaults.time_of_day}`}</p>}
      <label className="flex items-center gap-2 text-sm">
        <input type="checkbox" checked={query.data.subscription.enabled} disabled={subscription.isPending} onChange={(event) => subscription.mutate(event.target.checked)} />
        {tr('reminders.personalEnabled')}
      </label>
    </>}
  </section>;
}

function EventPreferenceForm({ eventId, initial }: { eventId: string; initial: EventPreference }) {
  const { tr } = useI18n();
  const [value, setValue] = useState(initial);
  const client = useQueryClient();
  const mutation = useMutation({
    mutationFn: async () => {
      const response = await getApiClient().put(`/api/v1/events/${eventId}/calendar-reminder`, value);
      if (response.error) throw new Error(response.error.message);
    },
    onSuccess: () => client.invalidateQueries({ queryKey: ['event-calendar-reminder', eventId] }),
  });
  return <div className="space-y-3 border-t border-gray-200 pt-3">
    <label className="flex flex-col gap-1 text-xs text-gray-600">{tr('reminders.event')}
      <select value={value.mode} onChange={(event) => setValue({ ...value, mode: event.target.value as EventPreference['mode'] })} className="rounded border border-gray-300 px-2 py-2">
        <option value="inherit">{tr('reminders.inherit')}</option><option value="off">{tr('reminders.disabled')}</option><option value="custom">{tr('reminders.custom')}</option>
      </select>
    </label>
    {value.mode === 'custom' && <ReminderFields value={value} onChange={(settings) => setValue({ ...value, ...settings })} />}
    <button type="button" disabled={mutation.isPending} onClick={() => mutation.mutate()} className="rounded border border-gray-300 px-3 py-2 text-sm disabled:opacity-50">{tr('reminders.save')}</button>
    {mutation.isError && <p role="alert" className="text-sm text-red-600">{tr('reminders.failed')}</p>}
    {mutation.isSuccess && <p role="status" className="text-sm text-green-700">{tr('reminders.saved')}</p>}
  </div>;
}

export function EventCalendarReminder({ eventId }: { eventId: string }) {
  const query = useQuery({ queryKey: ['event-calendar-reminder', eventId], queryFn: async () => {
    const response = await getApiClient().get<EventPreference>(`/api/v1/events/${eventId}/calendar-reminder`);
    return response.data;
  } });
  return query.data ? <EventPreferenceForm key={JSON.stringify(query.data)} eventId={eventId} initial={query.data} /> : null;
}