'use client';
import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { REMINDER_OFFSETS } from '@timeleaf/shared';
import { getApiClient } from '@/lib/api';
import { useI18n } from '@/lib/useI18n';
import { useAuthStore } from '@/store/auth.store';

interface ReminderSettings {
  days_before: number | null;
  reminder_offsets: number[];
  time_of_day: string;
  repeat_minutes: number | null;
}
interface EventPreference extends ReminderSettings { mode: 'inherit' | 'off' | 'custom' }

function offsetLabel(offset: number, tr: (key: string) => string) {
  const keys: Record<number, string> = {
    5: 'reminders.offset5',
    15: 'reminders.offset15',
    30: 'reminders.offset30',
    60: 'reminders.offset60',
    1440: 'reminders.offset1440',
    10080: 'reminders.offset10080',
  };
  return tr(keys[offset] ?? 'reminders.disabled');
}

function ReminderFields({ value, onChange, disabled = false }: {
  value: ReminderSettings; onChange: (value: ReminderSettings) => void; disabled?: boolean;
}) {
  const { tr } = useI18n();
  function toggleOffset(offset: number) {
    const offsets = value.reminder_offsets.includes(offset)
      ? value.reminder_offsets.filter((item) => item !== offset)
      : [...value.reminder_offsets, offset].sort((left, right) => left - right);
    onChange({
      ...value,
      reminder_offsets: offsets,
      days_before: offsets[0] !== undefined && offsets[0] % 1440 === 0 ? offsets[0] / 1440 : null,
    });
  }
  return <fieldset disabled={disabled} className="space-y-3 text-xs text-gray-600">
    <legend className="font-medium">{tr('reminders.offsets')}</legend>
    <div className="grid grid-cols-2 gap-2">
      {REMINDER_OFFSETS.map((offset) => {
        const selected = value.reminder_offsets.includes(offset);
        const limitReached = value.reminder_offsets.length >= 3 && !selected;
        return <label key={offset} className="flex items-center gap-2">
          <input type="checkbox" checked={selected} disabled={disabled || limitReached}
            onChange={() => toggleOffset(offset)} />
          {offsetLabel(offset, tr)}
        </label>;
      })}
    </div>
    {value.reminder_offsets.length >= 3 && <p>{tr('reminders.offsetLimit')}</p>}
    <label className="flex flex-col gap-1">{tr('reminders.time')}
      <input type="time" required value={value.time_of_day}
        onChange={(event) => onChange({ ...value, time_of_day: event.target.value })}
        className="min-w-0 rounded border border-gray-300 px-2 py-2" />
    </label>
    <label className="flex flex-col gap-1">{tr('reminders.repeat')}
      <select value={value.repeat_minutes ?? ''} onChange={(event) => onChange({ ...value, repeat_minutes: event.target.value ? Number(event.target.value) : null })}
        className="rounded border border-gray-300 px-2 py-2">
        <option value="">{tr('reminders.once')}</option>
        <option value={60}>{tr('reminders.hourly')}</option>
        <option value={1440}>{tr('reminders.daily')}</option>
        <option value={10080}>{tr('reminders.weekly')}</option>
      </select>
    </label>
    {value.repeat_minutes !== null && <p className="text-amber-800">{tr('reminders.untilConfirmed')}</p>}
  </fieldset>;
}

function DefaultsForm({ calendarId, initial }: { calendarId: string; initial: ReminderSettings }) {
  const { tr } = useI18n();
  const client = useQueryClient();
  const [value, setValue] = useState(initial);
  const mutation = useMutation({
    mutationFn: async () => {
      const daysBefore = value.reminder_offsets.find((offset) => offset % 1440 === 0);
      const response = await getApiClient().put(`/api/v1/calendars/${calendarId}/reminders`, {
        ...value,
        days_before: daysBefore === undefined ? null : daysBefore / 1440,
      });
      if (response.error) throw new Error(response.error.message);
    },
    onSuccess: () => client.invalidateQueries({ queryKey: ['calendar-reminders', calendarId] }),
  });
  const enabled = value.reminder_offsets.length > 0;
  return <form onSubmit={(event) => { event.preventDefault(); mutation.mutate(); }} className="space-y-3">
    <label className="flex items-center gap-2 text-sm">
      <input type="checkbox" checked={enabled} onChange={(event) => setValue({
        ...value,
        reminder_offsets: event.target.checked ? [1440] : [],
        days_before: event.target.checked ? 1 : null,
      })} />
      {tr('reminders.defaultEnabled')}
    </label>
    {enabled && <ReminderFields value={value} onChange={setValue} disabled={mutation.isPending} />}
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
  const defaults = query.data?.defaults;
  return <section className="space-y-3 border-t border-gray-200 pt-4" aria-label={tr('reminders.title')}>
    <h3 className="text-sm font-semibold text-gray-800">{tr('reminders.title')}</h3>
    {query.isPending && <p role="status">{tr('reminders.loading')}</p>}
    {(query.isError || subscription.isError) && <p role="alert" className="text-sm text-red-600">{tr('reminders.failed')}</p>}
    {query.data && defaults && <>
      {isOwner && <DefaultsForm key={JSON.stringify(defaults)} calendarId={calendarId} initial={defaults} />}
      {!isOwner && <p className="text-sm text-gray-600">{defaults.reminder_offsets.length === 0
        ? tr('reminders.disabled')
        : `${defaults.reminder_offsets.map((offset) => offsetLabel(offset, tr)).join(', ')} · ${defaults.time_of_day}`}</p>}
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
      const daysBefore = value.reminder_offsets.find((offset) => offset % 1440 === 0);
      const response = await getApiClient().put(`/api/v1/events/${eventId}/calendar-reminder`, {
        ...value,
        days_before: daysBefore === undefined ? null : daysBefore / 1440,
      });
      if (response.error) throw new Error(response.error.message);
    },
    onSuccess: () => {
      client.invalidateQueries({ queryKey: ['event-calendar-reminder', eventId] });
      client.invalidateQueries({ queryKey: ['event', eventId] });
    },
  });
  return <div className="space-y-3 border-t border-gray-200 pt-3">
    <label className="flex flex-col gap-1 text-xs text-gray-600">{tr('reminders.event')}
      <select value={value.mode} onChange={(event) => setValue({ ...value, mode: event.target.value as EventPreference['mode'] })} className="rounded border border-gray-300 px-2 py-2">
        <option value="inherit">{tr('reminders.inherit')}</option><option value="off">{tr('reminders.disabled')}</option><option value="custom">{tr('reminders.custom')}</option>
      </select>
    </label>
    {value.mode === 'custom' && <>
      <ReminderFields value={value} onChange={(settings) => setValue({ ...value, ...settings })} />
      {value.reminder_offsets.length === 0
        && <p role="alert" className="text-sm text-red-600">{tr('reminders.customRequiresOffset')}</p>}
    </>}
    <button type="button" disabled={mutation.isPending || value.mode === 'custom' && value.reminder_offsets.length === 0}
      onClick={() => mutation.mutate()} className="rounded border border-gray-300 px-3 py-2 text-sm disabled:opacity-50">{tr('reminders.save')}</button>
    {mutation.isError && <p role="alert" className="text-sm text-red-600">{tr('reminders.failed')}</p>}
    {mutation.isSuccess && <p role="status" className="text-sm text-green-700">{tr('reminders.saved')}</p>}
  </div>;
}

export function EventCalendarReminder({ eventId }: { eventId: string }) {
  const query = useQuery({ queryKey: ['event-calendar-reminder', eventId], queryFn: async () => {
    const response = await getApiClient().get<EventPreference>(`/api/v1/events/${eventId}/calendar-reminder`);
    if (response.error || !response.data) throw new Error(response.error?.message ?? 'No data');
    return response.data;
  } });
  const { tr } = useI18n();
  if (query.isPending) return <p role="status">{tr('reminders.loading')}</p>;
  if (query.isError) return <p role="alert" className="text-sm text-red-600">{tr('reminders.failed')}</p>;
  return query.data ? <EventPreferenceForm key={JSON.stringify(query.data)} eventId={eventId} initial={query.data} /> : null;
}

export function EventReminderSummary({ event, onEdit }: {
  event: {
    id: string;
    calendar_id: string;
    can_edit?: boolean;
    visibility?: string;
    event_reminder_default?: { mode: 'inherit' | 'off' | 'custom' } ;
    personal_reminder_override?: { mode: 'off' | 'custom' } | null;
    effective_reminder?: {
      mode: 'off' | 'custom';
      reminder_offsets: number[];
      time_of_day: string;
      repeat_minutes: number | null;
      subscription_enabled: boolean;
    };
  };
  onEdit: () => void;
}) {
  const { tr } = useI18n();
  const [editingPersonal, setEditingPersonal] = useState(false);
  const calendarQuery = useQuery({
    queryKey: ['calendar-reminder-subscription', event.calendar_id],
    enabled: event.visibility === 'full',
    queryFn: async () => {
      const response = await getApiClient().get<{ subscription: { enabled: boolean } }>(
        `/api/v1/calendars/${event.calendar_id}/reminders`,
      );
      if (response.error || !response.data) throw new Error(response.error?.message ?? 'No data');
      return response.data.subscription;
    },
  });
  if (event.visibility !== 'full') return null;
  const effective = event.effective_reminder;
  const source = event.personal_reminder_override
    ? 'reminders.sourcePersonal'
    : event.event_reminder_default?.mode === 'inherit'
      ? 'reminders.inherit'
      : 'reminders.sourceEvent';
  const summary = !effective || effective.mode === 'off'
    ? tr('reminders.disabled')
    : `${effective.reminder_offsets.map((offset) => offsetLabel(offset, tr)).join(', ')} · ${effective.time_of_day}`;

  return <section className="space-y-2 border-t border-gray-200 pt-3" aria-label={tr('reminders.title')}>
    <h3 className="text-sm font-semibold text-gray-800">{tr('reminders.title')}</h3>
    <p className="text-sm text-gray-700"><span className="font-medium">{tr(source)}:</span> {summary}</p>
    {effective?.repeat_minutes !== null && effective?.repeat_minutes !== undefined
      && <p className="text-xs text-gray-600">{tr('reminders.repeat')}: {effective.repeat_minutes} {tr('reminders.minutes')}</p>}
    {calendarQuery.isPending && <p role="status" className="text-xs text-gray-500">{tr('reminders.loading')}</p>}
    {calendarQuery.isError && <p role="alert" className="text-xs text-red-600">{tr('reminders.failed')}</p>}
    {calendarQuery.data?.enabled === false
      && <p className="text-sm text-amber-800">{tr('reminders.subscriptionDisabled')}</p>}
    {event.can_edit
      ? <button type="button" onClick={onEdit} className="rounded border border-gray-300 px-3 py-1 text-sm">{tr('reminders.edit')}</button>
      : <button type="button" onClick={() => setEditingPersonal((current) => !current)}
          className="rounded border border-gray-300 px-3 py-1 text-sm">{tr('reminders.editPersonal')}</button>}
    {!event.can_edit && editingPersonal && <EventCalendarReminder eventId={event.id} />}
  </section>;
}
