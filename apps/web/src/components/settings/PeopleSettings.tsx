'use client';

import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { ApiResponse, Group, GroupMember, Person, Visibility } from '@timeleaf/shared';
import { getApiClient } from '@/lib/api';
import { useAuthStore } from '@/store/auth.store';

const inputClass = 'min-w-0 rounded border border-gray-300 px-3 py-2 text-sm';
const actionClass = 'rounded bg-green-700 px-3 py-2 text-sm text-white disabled:opacity-50';
export const visibilityLabels: Record<Visibility, string> = {
  none: 'Nothing', busy: 'Busy only', title: 'Title and time', full: 'All details',
};

function dataOrThrow<T>(response: ApiResponse<T>): T {
  if (response.error) throw new Error(response.error.message);
  if (response.data === null) throw new Error('No data returned');
  return response.data;
}

export function PeopleSettings() {
  const client = useQueryClient();
  const currentUserId = useAuthStore((state) => state.user?.id);
  const [personName, setPersonName] = useState('');
  const [groupName, setGroupName] = useState('');
  const [selectedGroup, setSelectedGroup] = useState('');
  const [selectedPerson, setSelectedPerson] = useState('');
  const [inviteUsername, setInviteUsername] = useState('');
  const [managedMember, setManagedMember] = useState('');
  const [managerId, setManagerId] = useState('');
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const people = useQuery({ queryKey: ['people'], queryFn: async () => dataOrThrow(await getApiClient().get<Person[]>('/api/v1/people')) });
  const groups = useQuery({ queryKey: ['groups'], queryFn: async () => dataOrThrow(await getApiClient().get<Group[]>('/api/v1/groups')) });
  const group = groups.data?.find((item) => item.id === selectedGroup);
  const manageable = (people.data ?? []).filter((person) => person.can_manage);
  const person = manageable.find((item) => item.id === selectedPerson) ?? manageable[0];
  const members = useQuery({
    queryKey: ['groups', selectedGroup, 'members'], enabled: Boolean(group?.accepted_at),
    queryFn: async () => dataOrThrow(await getApiClient().get<GroupMember[]>(`/api/v1/groups/${selectedGroup}/members`)),
  });
  const shares = useQuery({
    queryKey: ['people', person?.id, 'shares'], enabled: Boolean(person),
    queryFn: async () => dataOrThrow(await getApiClient().get<{ recipient_id: string; visibility: Visibility }[]>(`/api/v1/people/${person!.id}/shares`)),
  });
  const mutation = useMutation({
    mutationFn: async (operation: () => Promise<unknown>) => { setError(null); setSaved(false); await operation(); },
    onSuccess: () => { setSaved(true); void client.invalidateQueries(); },
    onError: (failure: Error) => setError(failure.message),
  });
  const run = (operation: () => Promise<unknown>) => mutation.mutate(operation);

  return (
    <section className="border-t border-gray-200 py-6" aria-labelledby="people-settings-heading">
      <h2 id="people-settings-heading" className="mb-4 text-lg font-semibold text-gray-800">People, groups and privacy</h2>
      {(error || people.error || groups.error) && <p role="alert" className="mb-3 text-sm text-red-700">{error ?? people.error?.message ?? groups.error?.message}</p>}
      {saved && <p role="status" className="mb-3 text-sm text-green-700">Saved</p>}
      {(people.isPending || groups.isPending) && <p role="status">Loading...</p>}
      <div className="grid gap-8 md:grid-cols-2">
        <div className="min-w-0 space-y-4">
          <h3 className="font-medium text-gray-800">Groups</h3>
          <form className="flex flex-wrap gap-2" onSubmit={(event) => { event.preventDefault(); run(async () => {
            const created = dataOrThrow(await getApiClient().post<Group>('/api/v1/groups', { name: groupName }));
            setGroupName(''); setSelectedGroup(created.id);
          }); }}>
            <input aria-label="New group name" placeholder="Group name" required maxLength={120} value={groupName} onChange={(event) => setGroupName(event.target.value)} className={`${inputClass} flex-1`} />
            <button disabled={mutation.isPending} className={actionClass}>Create group</button>
          </form>
          <ul className="divide-y divide-gray-100">
            {(groups.data ?? []).map((item) => (
              <li key={item.id} className="flex flex-wrap items-center justify-between gap-2 py-2 text-sm">
                <button type="button" disabled={!item.accepted_at} aria-pressed={selectedGroup === item.id} onClick={() => setSelectedGroup(item.id)} className="min-w-0 break-words text-left text-green-800">{item.name}</button>
                {item.accepted_at ? <span className="text-xs text-gray-500">{item.role}</span> : (
                  <div className="flex gap-3">
                    <button type="button" disabled={mutation.isPending} onClick={() => run(async () => dataOrThrow(await getApiClient().patch(`/api/v1/groups/${item.id}/invitation`, { accept: true })))} className="text-green-700">Accept</button>
                    <button type="button" disabled={mutation.isPending} onClick={() => run(async () => dataOrThrow(await getApiClient().patch(`/api/v1/groups/${item.id}/invitation`, { accept: false })))} className="text-gray-600">Decline</button>
                  </div>
                )}
              </li>
            ))}
          </ul>
          {group?.accepted_at && <div className="space-y-3 border-t border-gray-200 pt-3">
            <h4 className="font-medium break-words">{group.name}</h4>
            {members.error && <p role="alert" className="text-sm text-red-700">{members.error.message}</p>}
            <ul className="space-y-2 text-sm">{members.data?.map((member) => <li key={member.id} className="flex flex-wrap items-center justify-between gap-2">
              <span className="min-w-0 break-words">{member.display_name}</span>
              <div className="flex flex-wrap items-center gap-2">
                {group.role === 'admin' && member.accepted_at ? <select aria-label={`Group role for ${member.display_name}`} value={member.role} disabled={mutation.isPending} onChange={(event) => {
                  const role = event.target.value;
                  run(async () => dataOrThrow(await getApiClient().patch(`/api/v1/groups/${group.id}/members/${member.id}`, { role })));
                }} className="rounded border border-gray-300 px-2 py-1 text-xs"><option value="member">Member</option><option value="admin">Admin</option></select> : <span className="text-xs text-gray-500">{member.accepted_at ? member.role : 'Invited'}</span>}
                {(group.role === 'admin' || member.person_id === currentUserId) && <button type="button" disabled={mutation.isPending} onClick={() => {
                  const warning = member.person_id === currentUserId
                    ? 'Leave this group? You will lose access to its calendars. Existing events, tasks, assignments, and history will remain.'
                    : `Remove ${member.display_name} from this group? They will lose access to its calendars. Existing events, tasks, assignments, and history will remain.`;
                  if (window.confirm(warning)) run(async () => dataOrThrow(await getApiClient().delete(`/api/v1/groups/${group.id}/members/${member.id}`)));
                }} className="text-xs text-red-700">{member.person_id === currentUserId ? 'Leave' : 'Remove'}</button>}
              </div>
            </li>)}</ul>
            {group.role === 'admin' && <>
              <form className="flex flex-wrap gap-2" onSubmit={(event) => { event.preventDefault(); run(async () => {
                dataOrThrow(await getApiClient().post(`/api/v1/groups/${group.id}/members`, { username: inviteUsername })); setInviteUsername('');
              }); }}>
                <input aria-label="Invite username" placeholder="Username" required value={inviteUsername} onChange={(event) => setInviteUsername(event.target.value)} className={`${inputClass} flex-1`} />
                <button disabled={mutation.isPending} className={actionClass}>Invite</button>
              </form>
              <form className="flex flex-wrap gap-2" onSubmit={(event) => { event.preventDefault(); run(async () => {
                dataOrThrow(await getApiClient().post(`/api/v1/groups/${group.id}/members`, { person_id: managedMember })); setManagedMember('');
              }); }}>
                <select aria-label="Managed group member" value={managedMember} required onChange={(event) => setManagedMember(event.target.value)} className={`${inputClass} flex-1`}>
                  <option value="">Managed person</option>{manageable.filter((item) => !members.data?.some((member) => member.person_id === item.id)).map((item) => <option key={item.id} value={item.id}>{item.display_name}</option>)}
                </select>
                <button disabled={mutation.isPending || !managedMember} className={actionClass}>Add member</button>
              </form>
            </>}
          </div>}
        </div>
        <div className="min-w-0 space-y-4">
          <h3 className="font-medium text-gray-800">Profiles</h3>
          <form className="flex flex-wrap gap-2" onSubmit={(event) => { event.preventDefault(); run(async () => {
            const created = dataOrThrow(await getApiClient().post<Person>('/api/v1/people', { display_name: personName })); setPersonName(''); setSelectedPerson(created.id);
          }); }}>
            <input aria-label="New person name" placeholder="Person name" required maxLength={120} value={personName} onChange={(event) => setPersonName(event.target.value)} className={`${inputClass} flex-1`} />
            <button disabled={mutation.isPending} className={actionClass}>Create profile</button>
          </form>
          <label className="flex flex-col gap-1 text-sm text-gray-700">Manage profile
            <select value={person?.id ?? ''} onChange={(event) => { setSelectedPerson(event.target.value); setPassword(''); setUsername(''); }} className={inputClass}>
              {manageable.map((item) => <option key={item.id} value={item.id}>{item.display_name}{item.user_id ? '' : ' (no login)'}</option>)}
            </select>
          </label>
          {person && <>
            <h4 className="text-sm font-medium">Personal visibility</h4>
            {shares.error && <p role="alert" className="text-sm text-red-700">{shares.error.message}</p>}
            <div className="space-y-2">{(people.data ?? []).filter((item) => item.id !== person.id).map((recipient) => (
              <label key={recipient.id} className="grid grid-cols-[minmax(0,1fr)_minmax(0,1fr)] items-center gap-2 text-sm">
                <span className="break-words">{recipient.display_name}</span>
                <select aria-label={`Visibility for ${recipient.display_name}`} disabled={mutation.isPending || shares.isPending} value={shares.data?.find((share) => share.recipient_id === recipient.id)?.visibility ?? 'none'} onChange={(event) => {
                  const visibility = event.target.value;
                  run(async () => dataOrThrow(await getApiClient().put(`/api/v1/people/${person.id}/shares`, { recipient_id: recipient.id, visibility })));
                }} className={inputClass}>
                  {Object.entries(visibilityLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
                </select>
              </label>
            ))}</div>
            <form className="flex flex-wrap gap-2" onSubmit={(event) => { event.preventDefault(); run(async () => {
              dataOrThrow(await getApiClient().post(`/api/v1/people/${person.id}/managers`, { manager_id: managerId })); setManagerId('');
            }); }}>
              <select aria-label="Additional profile manager" required value={managerId} onChange={(event) => setManagerId(event.target.value)} className={`${inputClass} flex-1`}>
                <option value="">Additional manager</option>{(people.data ?? []).filter((item) => item.id !== person.id && item.user_id).map((item) => <option key={item.id} value={item.id}>{item.display_name}</option>)}
              </select>
              <button disabled={mutation.isPending || !managerId} className={actionClass}>Grant management</button>
            </form>
            {!person.user_id && <form className="space-y-2 border-t border-gray-200 pt-3" onSubmit={(event) => { event.preventDefault(); run(async () => {
              dataOrThrow(await getApiClient().post(`/api/v1/people/${person.id}/activate`, { username, password })); setPassword(''); setUsername('');
            }); }}>
              <h4 className="text-sm font-medium">Create login</h4>
              <input aria-label="Profile username" autoComplete="off" required minLength={3} maxLength={40} pattern="[a-zA-Z0-9._-]+" placeholder="Username" value={username} onChange={(event) => setUsername(event.target.value)} className={`${inputClass} w-full`} />
              <input aria-label="Profile password" type="password" autoComplete="new-password" required minLength={12} maxLength={128} placeholder="Password" value={password} onChange={(event) => setPassword(event.target.value)} className={`${inputClass} w-full`} />
              <button disabled={mutation.isPending} className={actionClass}>Activate login</button>
            </form>}
            {person.can_release && <div className="border-t border-gray-200 pt-3">
              <button type="button" disabled={mutation.isPending} onClick={() => {
                if (window.confirm(`Release ${person.display_name} and transfer its personal calendar to its login? You will lose access, and this cannot be undone.`)) {
                  run(async () => dataOrThrow(await getApiClient().post(`/api/v1/people/${person.id}/release`)));
                }
              }} className="rounded border border-red-300 px-3 py-2 text-sm text-red-700 disabled:opacity-50">Release profile</button>
            </div>}
          </>}
        </div>
      </div>
    </section>
  );
}