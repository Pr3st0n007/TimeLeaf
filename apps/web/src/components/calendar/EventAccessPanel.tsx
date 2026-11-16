'use client';

import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { X } from 'lucide-react';
import type { Event, EventAttendee, Person, Visibility } from '@timeleaf/shared';
import { getApiClient } from '@/lib/api';
import { useAuthStore } from '@/store/auth.store';
import { visibilityLabels } from '../settings/PeopleSettings';
import { useI18n } from '@/lib/useI18n';

interface Permission { person_id: string; visibility: Visibility | null; can_edit: boolean | null }

export function EventAccessPanel({ event }: { event: Event }) {
  const user = useAuthStore((state) => state.user);
  const { tr } = useI18n();
  const client = useQueryClient();
  const [inviteeSearch, setInviteeSearch] = useState('');
  const [selectedInvitees, setSelectedInvitees] = useState<string[]>([]);
  const [optionalInvitees, setOptionalInvitees] = useState<string[]>([]);
  const [note, setNote] = useState(event.private_note ?? '');
  const [error, setError] = useState<string | null>(null);
  const calendars = useQuery({ queryKey: ['event-access-calendars'], queryFn: async () => {
    const response = await getApiClient().get<{ id: string; group_id?: string | null }[]>('/api/v1/calendars');
    if (response.error) throw new Error(response.error.message);
    return response.data ?? [];
  } });
  const people = useQuery({ queryKey: ['people'], queryFn: async () => {
    const response = await getApiClient().get<Person[]>('/api/v1/people');
    if (response.error) throw new Error(response.error.message);
    return response.data ?? [];
  } });
  const canSetPolicy = people.data?.some((person) => person.id === event.created_by && person.can_manage) ?? false;
  const attendees = useQuery({ queryKey: ['event-attendees', event.id], queryFn: async () => {
    const response = await getApiClient().get<EventAttendee[]>(`/api/v1/events/${event.id}/attendees`);
    if (response.error) throw new Error(response.error.message);
    return response.data ?? [];
  } });
  const invitees = useQuery({ queryKey: ['event-invitees', event.calendar_id], enabled: event.can_edit, queryFn: async () => {
    const response = await getApiClient().get<Person[]>(`/api/v1/events/invitees?calendar_id=${encodeURIComponent(event.calendar_id)}`);
    if (response.error) throw new Error(response.error.message);
    return response.data ?? [];
  } });
  const permissions = useQuery({ queryKey: ['event-permissions', event.id], enabled: canSetPolicy, queryFn: async () => {
    const response = await getApiClient().get<Permission[]>(`/api/v1/events/${event.id}/permissions`);
    if (response.error) throw new Error(response.error.message);
    return response.data ?? [];
  } });
  const mutation = useMutation({
    mutationFn: async (operation: () => Promise<{ error: { message: string } | null }>) => {
      setError(null); const response = await operation(); if (response.error) throw new Error(response.error.message);
    },
    onSuccess: () => { void client.invalidateQueries({ queryKey: ['events'] }); void client.invalidateQueries({ queryKey: ['event'] }); void client.invalidateQueries({ queryKey: ['event-attendees'] }); void client.invalidateQueries({ queryKey: ['event-permissions'] }); },
    onError: (failure: Error) => setError(failure.message),
  });
  const setPermission = (personId: string, visibility: Visibility | null, canEdit: boolean | null) => mutation.mutate(() => getApiClient().put(`/api/v1/events/${event.id}/permissions`, { person_id: personId, visibility, can_edit: canEdit }));
  return <div className="space-y-4 border-t border-gray-200 pt-3">
    {error && <p role="alert" className="text-sm text-red-700">{error}</p>}
    <div className="space-y-2">
      <h3 className="text-sm font-medium">Participation</h3>
      {attendees.error && <p role="alert" className="text-sm text-red-700">{attendees.error.message}</p>}
      {(attendees.data ?? []).map((attendee) => {
        const person = people.data?.find((item) => item.id === attendee.user_id);
        const name = attendee.display_name || person?.display_name || 'Participant';
        return <div key={attendee.user_id} className="flex flex-wrap items-center justify-between gap-2 text-sm">
          <span className="min-w-0 break-words">{name}</span>
          {event.can_edit ? <label className="flex items-center gap-1 text-xs text-gray-600">
            <input type="checkbox" aria-label={`${name} optional`} checked={attendee.is_optional} disabled={mutation.isPending} onChange={(change) => {
              mutation.mutate(() => getApiClient().patch(`/api/v1/events/${event.id}/attendees/${attendee.user_id}`, { is_optional: change.target.checked }));
            }} />
            Optional
          </label> : attendee.is_optional && <span className="text-xs text-gray-500">Optional</span>}
          {(attendee.user_id === user?.id || person?.can_manage) && attendee.response_status ? <select aria-label={`Attendance for ${name}`} value={attendee.response_status} disabled={mutation.isPending} onChange={(change) => {
            const responseStatus = change.target.value;
            mutation.mutate(() => getApiClient().patch(`/api/v1/events/${event.id}/attendees/${attendee.user_id}`, { response_status: responseStatus }));
          }} className="rounded border border-gray-300 px-2 py-1 text-sm">
            <option value="pending" disabled>Pending</option><option value="accepted">Accepted</option><option value="tentative">Tentative</option><option value="declined">Declined</option>
          </select> : attendee.response_status && <span className="text-xs text-gray-500">{attendee.response_status}</span>}
        </div>;
      })}
      {event.can_edit && <div className="space-y-2">
        <button type="button" disabled={mutation.isPending || invitees.isFetching || attendees.isPending || !!invitees.error || !invitees.data} onClick={() => {
          const selected = (invitees.data ?? []).filter((person) => !attendees.data?.some((attendee) => attendee.user_id === person.id)).map((person) => person.id);
          setSelectedInvitees(selected);
          setOptionalInvitees([]);
        }} className="text-sm text-green-700 disabled:opacity-50">
          {calendars.data?.find((calendar) => calendar.id === event.calendar_id)?.group_id ? 'Add all current group members' : 'Add all calendar members'}
        </button>
        <label htmlFor={`invitee-search-${event.id}`} className="block text-xs font-medium text-gray-600">Find people to invite</label>
        <input id={`invitee-search-${event.id}`} type="search" value={inviteeSearch} onChange={(change) => setInviteeSearch(change.target.value)} placeholder="Search calendar members" className="w-full rounded border border-gray-300 px-2 py-1.5 text-sm" />
        {selectedInvitees.length > 0 && <ul className="flex flex-wrap gap-1.5" aria-label="Selected invitees">
          {selectedInvitees.map((id) => {
            const person = invitees.data?.find((item) => item.id === id);
            return person ? <li key={id} className="inline-flex items-center gap-1 rounded-full bg-green-50 py-0.5 pl-2.5 pr-1 text-xs text-green-900">
              <span>{person.display_name}</span>
              <label className="flex items-center gap-1 px-1">
                <input type="checkbox" aria-label={`${person.display_name} optional`} checked={optionalInvitees.includes(id)} onChange={(change) => {
                  setOptionalInvitees((current) => change.target.checked ? [...new Set([...current, id])] : current.filter((item) => item !== id));
                }} />
                Optional
              </label>
              <button type="button" aria-label={`Remove ${person.display_name}`} onClick={() => {
                setSelectedInvitees((current) => current.filter((item) => item !== id));
                setOptionalInvitees((current) => current.filter((item) => item !== id));
              }} className="inline-flex h-7 w-7 items-center justify-center rounded-full hover:bg-green-100">
                <X size={13} aria-hidden="true" />
              </button>
            </li> : null;
          })}
        </ul>}
        <div className="max-h-32 overflow-y-auto rounded border border-gray-200 p-1">
          {(invitees.data ?? []).filter((person) => !attendees.data?.some((attendee) => attendee.user_id === person.id)
            && person.display_name.toLocaleLowerCase().includes(inviteeSearch.trim().toLocaleLowerCase()))
            .map((person) => <label key={person.id} className="flex items-center gap-2 rounded px-2 py-1.5 text-sm hover:bg-gray-50">
              <input type="checkbox" checked={selectedInvitees.includes(person.id)} disabled={mutation.isPending || invitees.isFetching || !!invitees.error} onChange={(change) => {
                const checked = change.target.checked;
                setSelectedInvitees((current) => checked ? [...new Set([...current, person.id])] : current.filter((id) => id !== person.id));
                setOptionalInvitees((current) => checked ? current : current.filter((id) => id !== person.id));
              }} />
              <span>{person.display_name}</span>
            </label>)}
          {invitees.isPending && <p className="px-2 py-1 text-sm text-gray-500">Loading people…</p>}
          {invitees.error && <p role="alert" className="px-2 py-1 text-sm text-red-700">{invitees.error.message}</p>}
        </div>
        <button type="button" disabled={mutation.isPending || selectedInvitees.length === 0} onClick={() => {
          mutation.mutate(async () => {
            for (const userId of selectedInvitees) {
              const response = await getApiClient().post(`/api/v1/events/${event.id}/attendees`, { user_id: userId, is_optional: optionalInvitees.includes(userId) });
              if (response.error) throw new Error(response.error.message);
            }
            setSelectedInvitees([]);
            setOptionalInvitees([]);
            return { error: null };
          });
        }} className="rounded bg-green-700 px-3 py-1.5 text-sm text-white disabled:opacity-50">Invite selected</button>
      </div>}
    </div>
    {canSetPolicy && <fieldset className="space-y-2">
      <legend className="mb-2 text-sm font-medium">Event permissions</legend>
      {permissions.error && <p role="alert" className="text-sm text-red-700">{permissions.error.message}</p>}
      {people.data?.filter((person) => person.id !== user?.id).map((person) => {
        const permission = permissions.data?.find((item) => item.person_id === person.id);
        return <div key={person.id} className="grid grid-cols-[minmax(0,1fr)_minmax(0,1fr)] items-center gap-2 text-xs">
          <span className="break-words">{person.display_name}</span>
          <div className="min-w-0 space-y-1">
            <select aria-label={`Event visibility for ${person.display_name}`} value={permission?.visibility ?? 'inherit'} disabled={mutation.isPending || permissions.isPending} onChange={(change) => setPermission(person.id, change.target.value === 'inherit' ? null : change.target.value as Visibility, permission?.can_edit ?? null)} className="w-full rounded border border-gray-300 px-2 py-1">
              <option value="inherit">Default permissions</option>{Object.entries(visibilityLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
            </select>
            <select
              aria-label={tr('eventPermission.editPolicyFor').replace('{name}', person.display_name)}
              value={permission?.can_edit === true ? 'edit' : permission?.can_edit === false ? 'read-only' : 'inherit'}
              disabled={mutation.isPending || permissions.isPending}
              onChange={(change) => setPermission(person.id, permission?.visibility ?? null, change.target.value === 'inherit' ? null : change.target.value === 'edit')}
              className="w-full rounded border border-gray-300 px-2 py-1"
            >
              <option value="inherit">{tr('eventPermission.inherit')}</option>
              <option value="read-only">{tr('eventPermission.readOnly')}</option>
              <option value="edit">{tr('eventPermission.canEdit')}</option>
            </select>
          </div>
        </div>;
      })}
    </fieldset>}
    <form className="space-y-2" onSubmit={(submit) => { submit.preventDefault(); mutation.mutate(() => getApiClient().put(`/api/v1/events/${event.id}/private-note`, { private_note: note })); }}>
      <label className="flex flex-col gap-1 text-sm">Private note<textarea value={note} onChange={(change) => setNote(change.target.value)} maxLength={4000} rows={2} className="rounded border border-gray-300 px-2 py-1" /></label>
      <button disabled={mutation.isPending} className="text-sm text-green-700 disabled:opacity-50">Save private note</button>
    </form>
  </div>;
}