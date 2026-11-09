'use client';

import { useState } from 'react';
import { CalendarDays, Check, KeyRound, LogOut, Pencil, Plus, ShieldCheck, Trash2, UserMinus, UserPlus, UserRound, UsersRound, X } from 'lucide-react';
import Link from 'next/link';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { ApiResponse, Calendar, Group, GroupMember, Person, PersonManager, Visibility } from '@timeleaf/shared';
import { getApiClient } from '@/lib/api';
import { useAuthStore } from '@/store/auth.store';
import { colorForDisplay } from '@/lib/colors';

const inputClass = 'min-w-0 rounded-md border border-gray-300 bg-white px-3 py-2 text-sm text-gray-900 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-green-700 disabled:opacity-50';
const actionClass = 'inline-flex min-h-10 items-center justify-center gap-2 rounded-md bg-green-700 px-3 py-2 text-sm font-medium text-white hover:bg-green-800 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-green-700 disabled:opacity-50';
const secondaryClass = 'inline-flex min-h-10 items-center justify-center gap-2 rounded-md border border-gray-300 bg-white px-3 py-2 text-sm font-medium text-gray-700 hover:bg-gray-50 disabled:opacity-50';
const dangerClass = 'inline-flex min-h-10 items-center justify-center gap-2 rounded-md border border-red-200 px-3 py-2 text-sm font-medium text-red-700 hover:bg-red-50 disabled:opacity-50';
export const visibilityLabels: Record<Visibility, string> = {
  none: 'Nothing', busy: 'Busy only', title: 'Title and time', full: 'All details',
};

function dataOrThrow<T>(response: ApiResponse<T>): T {
  if (response.error) throw new Error(response.error.message);
  if (response.data === null) throw new Error('No data returned');
  return response.data;
}

function useEntityDraft<T extends Record<string, string>>(entityId: string | undefined, initial: T) {
  const [draft, setDraft] = useState({ entityId, values: initial });
  const values = draft.entityId === entityId ? draft.values : initial;
  const update = (changes: Partial<T>) => setDraft((current) => ({
    entityId,
    values: { ...(current.entityId === entityId ? current.values : initial), ...changes },
  }));
  return [values, update] as const;
}

export function PeopleSettings() {
  const client = useQueryClient();
  const currentUserId = useAuthStore((state) => state.user?.id);
  const [personName, setPersonName] = useState('');
  const [groupName, setGroupName] = useState('');
  const [selectedGroup, setSelectedGroup] = useState('');
  const [selectedPerson, setSelectedPerson] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [saved, setSaved] = useState(false);
  const people = useQuery({ queryKey: ['people'], queryFn: async () => dataOrThrow(await getApiClient().get<Person[]>('/api/v1/people')) });
  const groups = useQuery({ queryKey: ['groups'], queryFn: async () => dataOrThrow(await getApiClient().get<Group[]>('/api/v1/groups')) });
  const calendars = useQuery({ queryKey: ['calendars'], queryFn: () => getApiClient().get<Calendar[]>('/api/v1/calendars') });
  const group = groups.data?.find((item) => item.id === selectedGroup && item.accepted_at)
    ?? groups.data?.find((item) => item.accepted_at);
  const manageable = (people.data ?? []).filter((person) => person.can_manage);
  const person = manageable.find((item) => item.id === selectedPerson) ?? manageable[0];
  const [{ inviteUsername, managedMember }, updateGroupDraft] = useEntityDraft(group?.id, { inviteUsername: '', managedMember: '' });
  const [inviteCalendarRole, setInviteCalendarRole] = useState<'editor' | 'reader'>('reader');
  const [{ managerId, username, password }, updateProfileDraft] = useEntityDraft(person?.id, { managerId: '', username: '', password: '' });
  const setInviteUsername = (inviteUsername: string) => updateGroupDraft({ inviteUsername });
  const setManagedMember = (managedMember: string) => updateGroupDraft({ managedMember });
  const setManagerId = (managerId: string) => updateProfileDraft({ managerId });
  const setUsername = (username: string) => updateProfileDraft({ username });
  const setPassword = (password: string) => updateProfileDraft({ password });
  const selfPersonId = people.data?.find((item) => item.user_id === currentUserId)?.id ?? currentUserId;
  const members = useQuery({
    queryKey: ['groups', group?.id, 'members'], enabled: Boolean(group?.accepted_at),
    queryFn: async () => dataOrThrow(await getApiClient().get<GroupMember[]>(`/api/v1/groups/${group!.id}/members`)),
  });
  const shares = useQuery({
    queryKey: ['people', person?.id, 'shares'], enabled: Boolean(person),
    queryFn: async () => dataOrThrow(await getApiClient().get<{ recipient_id: string; visibility: Visibility }[]>(`/api/v1/people/${person!.id}/shares`)),
  });
  const managers = useQuery({
    queryKey: ['people', person?.id, 'managers'], enabled: Boolean(person),
    queryFn: async () => dataOrThrow(await getApiClient().get<PersonManager[]>(`/api/v1/people/${person!.id}/managers`)),
  });
  const acceptedGroupCount = groups.data?.filter((item) => item.accepted_at).length ?? 0;
  const activeMemberCount = members.data?.filter((member) => member.accepted_at).length ?? 0;
  const invitationCount = members.data?.filter((member) => !member.accepted_at).length ?? 0;
  const adminCount = members.data?.filter((member) => member.accepted_at && member.role === 'admin').length ?? 0;
  const mutation = useMutation({
    mutationFn: async (operation: () => Promise<unknown>) => { setError(null); setSaved(false); await operation(); },
    onSuccess: async () => { await client.invalidateQueries(); setSaved(true); },
    onError: (failure: Error) => setError(failure.message),
  });
  const run = (operation: () => Promise<unknown>) => mutation.mutate(operation);

  return (
    <section id="people-settings" className="pb-6" aria-labelledby="people-settings-heading" aria-busy={mutation.isPending}>
      <div className="mb-6 flex flex-wrap items-center justify-between gap-3">
        <h2 id="people-settings-heading" className="text-xl font-semibold text-gray-900">People, groups and privacy</h2>
        {people.data && groups.data && <p className="text-sm text-gray-600">{people.data.length} {people.data.length === 1 ? 'person' : 'people'} · {acceptedGroupCount} {acceptedGroupCount === 1 ? 'group' : 'groups'}</p>}
      </div>
      {(error || people.error || groups.error) && <p role="alert" className="mb-3 text-sm text-red-700">{error ?? people.error?.message ?? groups.error?.message}</p>}
      {saved && <p role="status" className="mb-4 rounded-md border border-green-200 bg-green-50 px-3 py-2 text-sm text-green-800">Changes saved</p>}
      {mutation.isPending && <p role="status" className="mb-3 text-sm text-gray-600">Saving changes...</p>}
      {(people.isPending || groups.isPending) && <p role="status" className="py-6 text-sm text-gray-600">Loading people and groups...</p>}
      {(people.isError || groups.isError) && <button type="button" className={secondaryClass} onClick={() => { void people.refetch(); void groups.refetch(); }}>Retry loading</button>}
      <fieldset disabled={mutation.isPending} className="min-w-0 space-y-10">
        <div className="min-w-0 space-y-4">
          <h3 className="flex items-center gap-2 text-lg font-semibold text-gray-900"><UsersRound aria-hidden="true" className="size-5 shrink-0" />Groups <span className="text-sm font-normal text-gray-500">({groups.data?.length ?? 0})</span></h3>
          <form className="flex flex-wrap gap-2" onSubmit={(event) => { event.preventDefault(); run(async () => {
            const created = dataOrThrow(await getApiClient().post<Group>('/api/v1/groups', { name: groupName }));
            setGroupName(''); setSelectedGroup(created.id); setInviteUsername(''); setManagedMember('');
          }); }}>
            <label className="flex min-w-0 flex-1 flex-col gap-1 text-sm font-medium text-gray-700">New group name<input placeholder="Family or team" required maxLength={120} value={groupName} onChange={(event) => setGroupName(event.target.value)} className={inputClass} /></label>
            <button disabled={mutation.isPending || !groupName.trim()} className={`${actionClass} self-end`}><Plus aria-hidden="true" className="size-4 shrink-0" />Create group</button>
          </form>
          {groups.data?.length === 0 && <p className="border-y border-dashed border-gray-200 py-5 text-sm text-gray-500">No groups yet.</p>}
          <div className="grid items-start gap-6 lg:grid-cols-[minmax(0,1fr)_minmax(0,2fr)]">
          <ul aria-label="Your groups" className="min-w-0 space-y-2">
            {(groups.data ?? []).map((item) => (
              <li key={item.id} className="min-w-0 text-sm">
                {item.accepted_at ? <button type="button" aria-label={item.name} disabled={mutation.isPending} aria-pressed={group?.id === item.id} onClick={() => { setSelectedGroup(item.id); setInviteUsername(''); setManagedMember(''); setError(null); setSaved(false); }} className={`flex w-full min-w-0 items-center justify-between gap-3 rounded-md border p-3 text-left focus-visible:outline-2 focus-visible:outline-green-700 ${group?.id === item.id ? 'border-green-600 bg-green-50 text-green-900' : 'border-gray-200 text-gray-700 hover:bg-gray-50'}`}><span className="min-w-0 break-words font-medium">{item.name}</span><span className="shrink-0 text-xs capitalize">{item.role}</span></button> : <div className="space-y-2 rounded-md border border-amber-200 bg-amber-50 p-3"><p className="break-words font-medium">{item.name}</p><p className="text-xs text-amber-800">Invitation pending · {item.role}</p><div className="flex flex-wrap gap-3">
                    <button type="button" disabled={mutation.isPending} onClick={() => run(async () => dataOrThrow(await getApiClient().patch(`/api/v1/groups/${item.id}/invitation`, { accept: true })))} className="inline-flex items-center gap-2 text-green-700"><Check aria-hidden="true" className="size-4" />Accept</button>
                    <button type="button" disabled={mutation.isPending} onClick={() => run(async () => dataOrThrow(await getApiClient().patch(`/api/v1/groups/${item.id}/invitation`, { accept: false })))} className="inline-flex items-center gap-2 text-gray-600"><X aria-hidden="true" className="size-4" />Decline</button>
                  </div></div>}
              </li>
            ))}
          </ul>
          {group?.accepted_at && <div key={group.id} aria-label="Selected group" role="region" className="min-w-0 space-y-4 border-l-2 border-green-200 pl-4">
            <div><h4 className="break-words text-lg font-semibold text-gray-900">{group.name}</h4><p className="mt-1 text-sm text-gray-600">Your role: {group.role}{members.data ? ` · ${activeMemberCount} ${activeMemberCount === 1 ? 'member' : 'members'} · ${invitationCount} pending ${invitationCount === 1 ? 'invitation' : 'invitations'}` : ''}</p></div>
            {group.role === 'admin' && <form className="flex flex-wrap items-end gap-2" onSubmit={(event) => {
              event.preventDefault();
              const name = String(new FormData(event.currentTarget).get('name') ?? '').trim();
              if (name && name !== group.name) run(async () => dataOrThrow(await getApiClient().patch<Group>(`/api/v1/groups/${group.id}`, { name })));
            }}><label className="flex min-w-0 flex-1 flex-col gap-1 text-sm font-medium text-gray-700">Group name<input key={group.name} name="name" defaultValue={group.name} required maxLength={120} className={inputClass} /></label><button className={secondaryClass}><Pencil aria-hidden="true" className="size-4 shrink-0" />Rename group</button></form>}
            <h5 className="text-sm font-semibold text-gray-800">Members</h5>
            {members.isPending && <p role="status" className="text-sm text-gray-500">Loading members...</p>}
            {members.error && <p role="alert" className="text-sm text-red-700">{members.error.message}</p>}
            {members.isError && <button type="button" className={secondaryClass} onClick={() => void members.refetch()}>Retry members</button>}
            <ul aria-label="Group members" className="divide-y divide-gray-100 text-sm">{members.data?.map((member) => {
              const isSelf = member.person_id === selfPersonId;
              const isLastAdmin = Boolean(member.accepted_at) && member.role === 'admin' && adminCount <= 1;
              return <li key={member.id} className="flex flex-wrap items-center justify-between gap-3 py-3">
              <div className="min-w-0"><span className="break-words font-medium text-gray-800">{member.display_name}{isSelf ? ' (you)' : ''}</span><p className="mt-1 text-xs text-gray-500">{member.accepted_at ? (isLastAdmin ? 'Last admin' : 'Active member') : 'Invitation pending'}</p></div>
              <div className="flex flex-wrap items-center gap-2">
                {group.role === 'admin' && member.accepted_at ? <select aria-label={`Group role for ${member.display_name}`} title={isLastAdmin ? 'Assign another admin before changing this role' : 'Group role'} value={member.role} disabled={mutation.isPending || isLastAdmin} onChange={(event) => {
                  const role = event.target.value;
                  run(async () => dataOrThrow(await getApiClient().patch(`/api/v1/groups/${group.id}/members/${member.id}`, { role })));
                }} className="rounded border border-gray-300 px-2 py-1 text-xs"><option value="member">Member</option><option value="admin">Admin</option></select> : <span className="text-xs text-gray-500">{member.accepted_at ? member.role : 'Invited'}</span>}
                {group.role === 'admin' && member.role === 'member' && member.accepted_at && <select aria-label={`Calendar role for ${member.display_name}`} value={member.calendar_role} disabled={mutation.isPending} onChange={(event) => {
                  const calendarRole = event.target.value;
                  run(async () => dataOrThrow(await getApiClient().patch(`/api/v1/groups/${group.id}/members/${member.id}`, { calendar_role: calendarRole })));
                }} className="rounded border border-gray-300 px-2 py-1 text-xs"><option value="reader">Reader</option><option value="editor">Editor</option></select>}
                {(group.role === 'admin' || isSelf) && <button type="button" disabled={mutation.isPending || isLastAdmin} title={isLastAdmin ? 'Assign another admin before leaving or removing this member' : undefined} onClick={() => {
                  const warning = !member.accepted_at ? `Cancel the invitation for ${member.display_name}?` : isSelf
                    ? 'Leave this group? You will lose access to its shared calendars.'
                    : `Remove ${member.display_name} from this group? They will lose access to its shared calendars.`;
                  if (window.confirm(warning)) run(async () => dataOrThrow(await getApiClient().delete(`/api/v1/groups/${group.id}/members/${member.id}`)));
                }} className={dangerClass}>{!member.accepted_at ? <X aria-hidden="true" className="size-4 shrink-0" /> : isSelf ? <LogOut aria-hidden="true" className="size-4 shrink-0" /> : <UserMinus aria-hidden="true" className="size-4 shrink-0" />}{!member.accepted_at ? 'Cancel invitation' : isSelf ? 'Leave' : 'Remove'}</button>}
              </div>
            </li>; })}</ul>
            {members.data?.some((member) => member.person_id === selfPersonId && member.role === 'admin') && adminCount === 1 && <p className="text-xs text-gray-600">Assign another admin before leaving or changing your role.</p>}
            {group.role === 'admin' && <>
              <form className="flex flex-wrap items-end gap-2 border-t border-gray-200 pt-4" onSubmit={(event) => { event.preventDefault(); run(async () => {
                dataOrThrow(await getApiClient().post(`/api/v1/groups/${group.id}/members`, { username: inviteUsername, calendar_role: inviteCalendarRole })); setInviteUsername('');
              }); }}>
                <label className="flex min-w-0 flex-1 flex-col gap-1 text-sm font-medium text-gray-700">Invite username<input placeholder="Username" required minLength={3} maxLength={40} pattern="[a-zA-Z0-9._-]+" value={inviteUsername} onChange={(event) => setInviteUsername(event.target.value)} className={inputClass} /></label>
                <label className="flex flex-col gap-1 text-xs font-medium text-gray-700">Calendar role<select value={inviteCalendarRole} onChange={(event) => setInviteCalendarRole(event.target.value as 'editor' | 'reader')} className={inputClass}><option value="reader">Reader</option><option value="editor">Editor</option></select></label>
                <button disabled={mutation.isPending || !inviteUsername.trim()} className={actionClass}><UserPlus aria-hidden="true" className="size-4 shrink-0" />Invite</button>
              </form>
              <form className="flex flex-wrap gap-2" onSubmit={(event) => { event.preventDefault(); run(async () => {
                dataOrThrow(await getApiClient().post(`/api/v1/groups/${group.id}/members`, { person_id: managedMember, calendar_role: inviteCalendarRole })); setManagedMember('');
              }); }}>
                <label className="flex min-w-0 flex-1 flex-col gap-1 text-sm font-medium text-gray-700">Managed group member<select value={managedMember} disabled={!members.data} required onChange={(event) => setManagedMember(event.target.value)} className={inputClass}>
                  <option value="">Managed person</option>{manageable.filter((item) => !members.data?.some((member) => member.person_id === item.id)).map((item) => <option key={item.id} value={item.id}>{item.display_name}</option>)}
                </select></label>
                <button disabled={mutation.isPending || !managedMember || !members.data} className={`${actionClass} self-end`}><UserPlus aria-hidden="true" className="size-4 shrink-0" />Add member</button>
              </form>
            </>}
            <div className="border-t border-gray-200 pt-4"><h5 className="flex items-center gap-2 text-sm font-semibold text-gray-800"><CalendarDays aria-hidden="true" className="size-4 shrink-0" />Available group calendars</h5>
              {calendars.isPending && <p role="status" className="mt-2 text-sm text-gray-500">Loading calendars...</p>}
              {(calendars.error || calendars.data?.error) && <p role="alert" className="mt-2 text-sm text-red-700">{calendars.error?.message ?? calendars.data?.error?.message}</p>}
              {calendars.data?.data && (
                <>
                  <p className="mt-2 text-xs text-gray-500">
                    {calendars.data.data.filter((calendar) => calendar.group_id === group.id).length} calendars
                  </p>
                  <ul className="mt-2 space-y-2">
                    {calendars.data.data.filter((calendar) => calendar.group_id === group.id).map((calendar) => (
                      <li key={calendar.id} className="flex min-w-0 items-center gap-2 text-sm">
                        <span className="h-3 w-3 shrink-0 rounded-sm" style={{ backgroundColor: colorForDisplay(calendar.color) }} />
                        <span className="break-words">{calendar.name}</span>
                      </li>
                    ))}
                  </ul>
                  <Link href="/calendar" className="mt-3 inline-block text-sm font-medium text-green-800 underline underline-offset-4">
                    Open calendar
                  </Link>
                </>
              )}
            </div>
            {group.role === 'admin' && <div className="border-t border-gray-200 pt-4"><button type="button" className={dangerClass} onClick={() => {
              if (window.confirm(`Delete group "${group.name}"? This removes its shared calendars and access. This cannot be undone.`)) run(async () => { dataOrThrow(await getApiClient().delete<{ deleted: true }>(`/api/v1/groups/${group.id}`)); setSelectedGroup(''); setInviteUsername(''); setManagedMember(''); });
            }}><Trash2 aria-hidden="true" className="size-4 shrink-0" />Delete group</button></div>}
          </div>}
          </div>
        </div>
        <div className="min-w-0 space-y-4 border-t border-gray-200 pt-6">
          <h3 className="flex items-center gap-2 text-lg font-semibold text-gray-900"><UserRound aria-hidden="true" className="size-5 shrink-0" />Profiles <span className="text-sm font-normal text-gray-500">({manageable.length} managed)</span></h3>
          <form className="flex flex-wrap gap-2" onSubmit={(event) => { event.preventDefault(); run(async () => {
            const created = dataOrThrow(await getApiClient().post<Person>('/api/v1/people', { display_name: personName })); setPersonName(''); setSelectedPerson(created.id); setUsername(''); setPassword(''); setManagerId('');
          }); }}>
            <label className="flex min-w-0 flex-1 flex-col gap-1 text-sm font-medium text-gray-700">New person name<input placeholder="Person name" required maxLength={120} value={personName} onChange={(event) => setPersonName(event.target.value)} className={inputClass} /></label>
            <button disabled={mutation.isPending || !personName.trim()} className={`${actionClass} self-end`}><UserPlus aria-hidden="true" className="size-4 shrink-0" />Create profile</button>
          </form>
          <label className="flex flex-col gap-1 text-sm text-gray-700">Manage profile
            <select disabled={mutation.isPending} value={person?.id ?? ''} onChange={(event) => { setSelectedPerson(event.target.value); setPassword(''); setUsername(''); setManagerId(''); setError(null); setSaved(false); }} className={inputClass}>
              {manageable.map((item) => <option key={item.id} value={item.id}>{item.display_name}{item.user_id ? '' : ' (no login)'}</option>)}
            </select>
          </label>
          {people.data && manageable.length === 0 && <p className="py-3 text-sm text-gray-500">No managed profiles.</p>}
          {person && <div key={person.id} className="space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-2 border-b border-gray-100 pb-3"><h4 className="min-w-0 break-words font-semibold text-gray-900">{person.display_name}</h4><span className="rounded-md bg-gray-100 px-2 py-1 text-xs text-gray-600">{person.user_id ? 'Login active' : 'Managed · no login'}</span></div>
            {person.can_manage && !person.user_id && <form className="flex flex-wrap items-end gap-2" onSubmit={(event) => {
              event.preventDefault();
              const display_name = String(new FormData(event.currentTarget).get('display_name') ?? '').trim();
              if (display_name && display_name !== person.display_name) run(async () => dataOrThrow(await getApiClient().patch<Person>(`/api/v1/people/${person.id}`, { display_name })));
            }}><label className="flex min-w-0 flex-1 flex-col gap-1 text-sm font-medium text-gray-700">Profile name<input key={person.display_name} name="display_name" defaultValue={person.display_name} required maxLength={120} className={inputClass} /></label><button className={secondaryClass}><Pencil aria-hidden="true" className="size-4 shrink-0" />Rename profile</button></form>}
            <h4 className="text-sm font-medium">Personal visibility</h4>
            {shares.isPending && <p role="status" className="text-sm text-gray-500">Loading privacy settings...</p>}
            {shares.error && <p role="alert" className="text-sm text-red-700">{shares.error.message}</p>}
            {shares.isError && <button type="button" className={secondaryClass} onClick={() => void shares.refetch()}>Retry privacy settings</button>}
            {people.data?.length === 1 && <p className="text-sm text-gray-500">No other people to share with.</p>}
            <div className="space-y-2">{(people.data ?? []).filter((item) => item.id !== person.id).map((recipient) => (
              <label key={recipient.id} className="grid grid-cols-[minmax(0,1fr)_minmax(0,1fr)] items-center gap-2 text-sm">
                <span className="break-words">{recipient.display_name}</span>
                <select aria-label={`Visibility for ${recipient.display_name}`} disabled={mutation.isPending || !shares.data} value={shares.data?.find((share) => share.recipient_id === recipient.id)?.visibility ?? 'none'} onChange={(event) => {
                  const visibility = event.target.value;
                  run(async () => dataOrThrow(await getApiClient().put(`/api/v1/people/${person.id}/shares`, { recipient_id: recipient.id, visibility })));
                }} className={inputClass}>
                  {Object.entries(visibilityLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
                </select>
              </label>
            ))}</div>
            <div role="region" aria-label="Profile managers" className="space-y-3">
            <h4 className="text-sm font-medium">Profile managers</h4>
            {managers.isPending && <p role="status" className="text-sm text-gray-500">Loading profile managers...</p>}
            {managers.error && <p role="alert" className="text-sm text-red-700">{managers.error.message}</p>}
            {managers.isError && <button type="button" className={secondaryClass} onClick={() => void managers.refetch()}>Retry profile managers</button>}
            {managers.data?.length === 0 && <p className="text-sm text-gray-500">No additional managers.</p>}
            <ul aria-label="Current profile managers" className="divide-y divide-gray-100 text-sm">
              {managers.data?.map((manager) => <li key={manager.manager_id} className="flex flex-wrap items-center justify-between gap-3 py-3">
                <span className="min-w-0 break-words font-medium text-gray-800">{manager.display_name}{manager.manager_id === currentUserId ? ' (you)' : ''}</span>
                {manager.can_revoke ? <button type="button" className={dangerClass} onClick={() => {
                  if (window.confirm(`Revoke management for ${manager.display_name} on ${person.display_name}? Management-derived access to this profile and its personal calendars will be removed. Independent sharing will remain.`)) run(async () => {
                    dataOrThrow(await getApiClient().delete<{ deleted: true }>(`/api/v1/people/${person.id}/managers/${manager.manager_id}`));
                    if (manager.manager_id === currentUserId && person.user_id !== currentUserId) {
                      client.setQueryData<Person[]>(['people'], (current) => current?.map((item) => item.id === person.id ? { ...item, can_manage: false, can_release: false } : item));
                      setSelectedPerson(''); setManagerId(''); setUsername(''); setPassword('');
                    }
                  });
                }}><UserMinus aria-hidden="true" className="size-4 shrink-0" />Revoke management</button> : <span className="text-xs text-gray-500">Protected manager</span>}
              </li>)}
            </ul>
            <form className="flex flex-wrap gap-2" onSubmit={(event) => { event.preventDefault(); run(async () => {
              dataOrThrow(await getApiClient().post(`/api/v1/people/${person.id}/managers`, { manager_id: managerId })); setManagerId('');
            }); }}>
              <label className="flex min-w-0 flex-1 flex-col gap-1 text-sm font-medium text-gray-700">Additional profile manager<select required disabled={!managers.data} value={managerId} onChange={(event) => setManagerId(event.target.value)} className={inputClass}>
                <option value="">Additional manager</option>{(people.data ?? []).filter((item) => item.id !== person.id && item.user_id && !managers.data?.some((manager) => manager.manager_id === item.id)).map((item) => <option key={item.id} value={item.id}>{item.display_name}</option>)}
              </select></label>
              <button disabled={mutation.isPending || !managerId || !managers.data} className={`${actionClass} self-end`}><ShieldCheck aria-hidden="true" className="size-4 shrink-0" />Grant management</button>
            </form>
            </div>
            {!person.user_id && <form className="space-y-2 border-t border-gray-200 pt-3" onSubmit={(event) => { event.preventDefault(); run(async () => {
              dataOrThrow(await getApiClient().post(`/api/v1/people/${person.id}/activate`, { username, password })); setPassword(''); setUsername('');
            }); }}>
              <h4 className="text-sm font-medium">Create login</h4>
              <label className="flex flex-col gap-1 text-sm text-gray-700">Profile username<input autoComplete="off" required minLength={3} maxLength={40} pattern="[a-zA-Z0-9._-]+" placeholder="Username" value={username} onChange={(event) => setUsername(event.target.value)} className={`${inputClass} w-full`} /></label>
              <label className="flex flex-col gap-1 text-sm text-gray-700">Profile password<input type="password" autoComplete="new-password" required minLength={12} maxLength={128} placeholder="Password" value={password} onChange={(event) => setPassword(event.target.value)} className={`${inputClass} w-full`} /></label>
              <button disabled={mutation.isPending} className={actionClass}><KeyRound aria-hidden="true" className="size-4 shrink-0" />Activate login</button>
            </form>}
            {person.can_manage && !person.user_id && <div className="border-t border-gray-200 pt-4"><button type="button" className={dangerClass} onClick={() => {
              if (window.confirm(`Delete profile "${person.display_name}"? This removes its personal calendar and access. This cannot be undone.`)) run(async () => { dataOrThrow(await getApiClient().delete<{ deleted: true }>(`/api/v1/people/${person.id}`)); setSelectedPerson(''); setManagerId(''); setUsername(''); setPassword(''); });
            }}><Trash2 aria-hidden="true" className="size-4 shrink-0" />Delete profile</button></div>}
            {person.can_release && <div className="border-t border-gray-200 pt-3">
              <button type="button" disabled={mutation.isPending} onClick={() => {
                if (window.confirm(`Release ${person.display_name} and transfer its personal calendar to its login? You will lose access, and this cannot be undone.`)) {
                  run(async () => dataOrThrow(await getApiClient().post(`/api/v1/people/${person.id}/release`)));
                }
              }} className={dangerClass}><LogOut aria-hidden="true" className="size-4 shrink-0" />Release profile</button>
            </div>}
          </div>}
        </div>
      </fieldset>
    </section>
  );
}