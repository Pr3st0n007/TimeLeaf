'use client';

import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { Event, EventAttendee, Person, Visibility } from '@timeleaf/shared';
import { getApiClient } from '@/lib/api';
import { useAuthStore } from '@/store/auth.store';
import { visibilityLabels } from '../settings/PeopleSettings';

interface Permission { person_id: string; visibility: Visibility | null; can_edit: boolean }

export function EventAccessPanel({ event }: { event: Event }) {
  const user = useAuthStore((state) => state.user);
  const client = useQueryClient();
  const [invitee, setInvitee] = useState('');
  const [note, setNote] = useState(event.private_note ?? '');
  const [error, setError] = useState<string | null>(null);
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
  const setPermission = (personId: string, visibility: Visibility | null, canEdit: boolean) => mutation.mutate(() => getApiClient().put(`/api/v1/events/${event.id}/permissions`, { person_id: personId, visibility, can_edit: canEdit }));
  return <div className="space-y-4 border-t border-gray-200 pt-3">
    {error && <p role="alert" className="text-sm text-red-700">{error}</p>}
    <div className="space-y-2">
      <h3 className="text-sm font-medium">Participation</h3>
      {attendees.error && <p role="alert" className="text-sm text-red-700">{attendees.error.message}</p>}
      {(attendees.data ?? []).map((attendee) => {
        const person = people.data?.find((item) => item.id === attendee.user_id);
        return <div key={attendee.user_id} className="flex flex-wrap items-center justify-between gap-2 text-sm">
          <span className="min-w-0 break-words">{person?.display_name ?? 'Participant'}</span>
          {attendee.user_id === user?.id || person?.can_manage ? <select aria-label={`Attendance for ${person?.display_name ?? 'me'}`} value={attendee.response_status} disabled={mutation.isPending} onChange={(change) => {
            const responseStatus = change.target.value;
            mutation.mutate(() => getApiClient().patch(`/api/v1/events/${event.id}/attendees/${attendee.user_id}`, { response_status: responseStatus }));
          }} className="rounded border border-gray-300 px-2 py-1 text-sm">
            <option value="pending" disabled>Pending</option><option value="accepted">Accepted</option><option value="tentative">Tentative</option><option value="declined">Declined</option>
          </select> : <span className="text-xs text-gray-500">{attendee.response_status}</span>}
        </div>;
      })}
      {event.can_edit && <form className="flex flex-wrap gap-2" onSubmit={(submit) => { submit.preventDefault(); mutation.mutate(() => getApiClient().post(`/api/v1/events/${event.id}/attendees`, { user_id: invitee })); setInvitee(''); }}>
        <select aria-label="Invite participant" required value={invitee} onChange={(change) => setInvitee(change.target.value)} className="min-w-0 flex-1 rounded border border-gray-300 px-2 py-1 text-sm">
          <option value="">Select person</option>{people.data?.filter((person) => !attendees.data?.some((attendee) => attendee.user_id === person.id)).map((person) => <option key={person.id} value={person.id}>{person.display_name}</option>)}
        </select>
        <button disabled={mutation.isPending || !invitee} className="rounded bg-green-700 px-3 py-1 text-sm text-white disabled:opacity-50">Invite</button>
      </form>}
    </div>
    {canSetPolicy && <fieldset className="space-y-2">
      <legend className="mb-2 text-sm font-medium">Event permissions</legend>
      {permissions.error && <p role="alert" className="text-sm text-red-700">{permissions.error.message}</p>}
      {people.data?.filter((person) => person.id !== user?.id).map((person) => {
        const permission = permissions.data?.find((item) => item.person_id === person.id);
        return <div key={person.id} className="grid grid-cols-[minmax(0,1fr)_minmax(0,1fr)] items-center gap-2 text-xs">
          <span className="break-words">{person.display_name}</span>
          <div className="min-w-0 space-y-1">
            <select aria-label={`Event visibility for ${person.display_name}`} value={permission?.visibility ?? 'inherit'} disabled={mutation.isPending || permissions.isPending} onChange={(change) => setPermission(person.id, change.target.value === 'inherit' ? null : change.target.value as Visibility, permission?.can_edit ?? false)} className="w-full rounded border border-gray-300 px-2 py-1">
              <option value="inherit">Default permissions</option>{Object.entries(visibilityLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
            </select>
            <label className="flex items-center gap-1"><input type="checkbox" checked={permission?.can_edit ?? false} disabled={mutation.isPending} onChange={(change) => setPermission(person.id, permission?.visibility ?? null, change.target.checked)} />Can edit</label>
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