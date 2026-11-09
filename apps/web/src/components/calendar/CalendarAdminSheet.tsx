'use client';
import { useEffect, useId, useMemo, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { useAuthStore } from '@/store/auth.store';
import { useI18n } from '@/lib/useI18n';
import type { Visibility } from '@timeleaf/shared';
import type { User } from '@timeleaf/shared';
import { visibilityLabels } from '../settings/PeopleSettings';
import { CalendarReminderSettings } from './CalendarReminderSettings';
import { ColorPicker } from '@/components/shared/ColorPicker';

const USER_SEARCH_DEBOUNCE_MS = 250;

interface UserSearchItem {
  id: string;
  username: string;
  display_name: string;
  email: string | null;
}

interface Calendar {
  id: string;
  name: string;
  color: string;
  owner_id: string | null;
  personal_user_id?: string | null;
  group_id?: string | null;
  default_visibility?: Visibility;
  role?: 'owner' | 'member' | 'reader';
  default_event_duration_minutes?: number;
  default_event_start_hour?: number;
  default_event_assignment?: 'creator' | 'all' | 'none';
  default_task_assignment?: 'creator' | 'all' | 'none';
}

interface Member {
  id: string;
  user_id: string;
  display_name: string;
  username: string;
  email: string | null;
  role: string;
  accepted_at: string | null;
}

interface Props {
  calendar: Calendar;
  onClose: () => void;
  embedded?: boolean;
}

export function CalendarAdminSheet({ calendar, onClose, embedded = false }: Props) {
  const { tr } = useI18n();
  const queryClient = useQueryClient();
  const currentUserId = useAuthStore((state) => state.user?.id ?? null);
  const setUser = useAuthStore((state) => state.setUser);
  const [name, setName] = useState(calendar.name);
  const [color, setColor] = useState(calendar.color);
  const [defaultVisibility, setDefaultVisibility] = useState<Visibility>(calendar.default_visibility ?? 'full');
  const [defaultDuration, setDefaultDuration] = useState(calendar.default_event_duration_minutes ?? 60);
  const [defaultStartHour, setDefaultStartHour] = useState(calendar.default_event_start_hour ?? 12);
  const [defaultEventAssignment, setDefaultEventAssignment] = useState(calendar.default_event_assignment ?? 'creator');
  const [defaultTaskAssignment, setDefaultTaskAssignment] = useState(calendar.default_task_assignment ?? 'creator');
  const [inviteQuery, setInviteQuery] = useState('');
  const [debouncedInviteQuery, setDebouncedInviteQuery] = useState('');
  const [selectedInviteUser, setSelectedInviteUser] = useState<UserSearchItem | null>(null);
  const [inviteRole, setInviteRole] = useState<'owner' | 'member' | 'reader'>('reader');
  const [inviteOpen, setInviteOpen] = useState(false);
  const [highlightedInviteIndex, setHighlightedInviteIndex] = useState(-1);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);
  const inviteWrapperRef = useRef<HTMLDivElement>(null);
  const inviteListboxId = useId();
  const normalizedInviteSearchQuery = debouncedInviteQuery.replace(/^@/, '').toLowerCase();

  const { data: membersRes, refetch: refetchMembers } = useQuery({
    queryKey: ['calendars', calendar.id, 'members'],
    queryFn: () =>
      getApiClient().get<{ calendar: Calendar; members: Member[] }>(`/api/v1/calendars/${calendar.id}/members`),
  });

  const members = membersRes?.data?.members ?? [];
  const currentMember = useMemo(
    () => (currentUserId ? members.find((member) => member.user_id === currentUserId) : undefined),
    [currentUserId, members],
  );
  const isOwner = calendar.role === 'owner' || (currentMember?.role === 'owner' && !!currentMember.accepted_at);
  const isPersonal = calendar.personal_user_id != null;
  const isGroup = calendar.group_id != null;
  const isPersonalOwner = calendar.personal_user_id === currentUserId;

  useEffect(() => {
    const timer = setTimeout(() => setDebouncedInviteQuery(inviteQuery.trim()), USER_SEARCH_DEBOUNCE_MS);
    return () => clearTimeout(timer);
  }, [inviteQuery]);

  useEffect(() => {
    if (!inviteOpen) {
      return;
    }
    const handleDocumentClick = (event: MouseEvent) => {
      if (inviteWrapperRef.current && !inviteWrapperRef.current.contains(event.target as Node)) {
        setInviteOpen(false);
      }
    };
    document.addEventListener('mousedown', handleDocumentClick);
    return () => document.removeEventListener('mousedown', handleDocumentClick);
  }, [inviteOpen]);

  const memberUserIds = useMemo(() => new Set(members.map((member) => member.user_id)), [members]);

  const { data: usersSearchRes, isFetching: isSearchingUsers } = useQuery({
    queryKey: ['users', 'search', normalizedInviteSearchQuery],
    queryFn: async () => {
      const params = new URLSearchParams({ query: normalizedInviteSearchQuery });
      return getApiClient().get<{ items: UserSearchItem[] }>(`/api/v1/users/search?${params.toString()}`);
    },
    enabled: inviteOpen && normalizedInviteSearchQuery.length >= 2,
  });

  const matchedUsers = usersSearchRes?.data?.items ?? [];

  const inviteCandidates = useMemo(() => {
    return matchedUsers.filter((user) => !memberUserIds.has(user.id));
  }, [matchedUsers, memberUserIds]);

  const hasOnlyExistingMembers = matchedUsers.length > 0 && inviteCandidates.length === 0;

  useEffect(() => {
    if (!inviteOpen || inviteCandidates.length === 0) {
      setHighlightedInviteIndex(-1);
      return;
    }
    setHighlightedInviteIndex((current) => {
      if (current < 0 || current >= inviteCandidates.length) {
        return 0;
      }
      return current;
    });
  }, [inviteOpen, inviteCandidates]);

  const updateMut = useMutation({
    mutationFn: async (data: {
      name: string;
      color: string;
      default_event_duration_minutes: number;
      default_event_start_hour: number;
      default_event_assignment?: 'creator' | 'all' | 'none';
      default_task_assignment?: 'creator' | 'all' | 'none';
    }) => {
      const response = await getApiClient().patch(`/api/v1/calendars/${calendar.id}`, { ...data, default_visibility: defaultVisibility });
      if (response.error) throw new Error(response.error.message);
      return response;
    },
    onSuccess: () => {
      setSuccess(tr('calendarAdmin.saveChanges'));
      queryClient.invalidateQueries({ queryKey: ['calendars'] });
    },
    onError: () => setError(tr('calendarAdmin.failedUpdateCalendar')),
  });

  const inviteMut = useMutation({
    mutationFn: ({ username, role }: { username: string; role: 'owner' | 'member' | 'reader' }) =>
      getApiClient().post(`/api/v1/calendars/${calendar.id}/invites`, { username, role }),
    onSuccess: (_data, username) => {
      setSuccess(`Invited @${username.username} as ${username.role}`);
      setInviteQuery('');
      setDebouncedInviteQuery('');
      setSelectedInviteUser(null);
      setInviteRole('reader');
      setInviteOpen(false);
      refetchMembers();
    },
    onError: (err: unknown) => {
      const msg = (err as { message?: string })?.message ?? tr('calendarAdmin.failedInviteUser');
      setError(msg);
    },
  });

  const removeMut = useMutation({
    mutationFn: (memberId: string) =>
      getApiClient().delete(`/api/v1/calendars/${calendar.id}/members/${memberId}`),
    onSuccess: () => {
      refetchMembers();
      void getApiClient().get<User>('/api/v1/users/me').then((response) => {
        if (response.data) setUser(response.data);
      });
    },
    onError: () => setError(tr('calendarAdmin.failedRemoveMember')),
  });

  const roleMut = useMutation({
    mutationFn: ({ memberId, role }: { memberId: string; role: 'owner' | 'member' | 'reader' }) =>
      getApiClient().patch(`/api/v1/calendars/${calendar.id}/members/${memberId}`, { role }),
    onSuccess: () => {
      setSuccess('Member role updated');
      refetchMembers();
      queryClient.invalidateQueries({ queryKey: ['calendars'] });
    },
    onError: () => setError(tr('calendarAdmin.failedUpdateMemberRole')),
  });

  const leaveMut = useMutation({
    mutationFn: () => getApiClient().delete(`/api/v1/calendars/${calendar.id}/members/me`),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['calendars'] });
      queryClient.removeQueries({ queryKey: ['calendars', calendar.id, 'members'] });
      void getApiClient().get<User>('/api/v1/users/me').then((response) => {
        if (response.data) setUser(response.data);
      });
      onClose();
    },
    onError: (err: unknown) => {
      const msg = (err as { message?: string })?.message ?? tr('calendarAdmin.failedLeaveCalendar');
      setError(msg);
    },
  });

  const deleteMut = useMutation({
    mutationFn: () => getApiClient().delete(`/api/v1/calendars/${calendar.id}`),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['calendars'] });
      void getApiClient().get<User>('/api/v1/users/me').then((response) => {
        if (response.data) setUser(response.data);
      });
      onClose();
    },
    onError: () => setError(tr('calendarAdmin.failedDeleteCalendar')),
  });

  const inviteIdentifier = selectedInviteUser
    ? selectedInviteUser.username
    : inviteQuery.trim().replace(/^@/, '').toLowerCase();

  const canInvite = inviteIdentifier.length > 0;

  const submitInvite = () => {
    if (!canInvite || !isOwner) {
      return;
    }
    setError(null);
    setSuccess(null);
    inviteMut.mutate({ username: inviteIdentifier, role: inviteRole });
  };

  const content = (
    <>
        <div className="p-4 border-b border-gray-200 flex items-center justify-between">
          <h2 className="font-semibold text-gray-800">{tr('calendarAdmin.title')}</h2>
          <button onClick={onClose} className={`${embedded ? 'text-xs px-2 py-1 rounded border border-gray-300 text-gray-600 hover:bg-gray-50' : 'text-gray-400 hover:text-gray-600 text-xl'}`}>
            {embedded ? tr('calendarAdmin.close') : '×'}
          </button>
        </div>

        <div className="p-4 space-y-4">
          {error && <p className="text-red-500 text-sm bg-red-50 p-2 rounded">{error}</p>}
          {success && <p className="text-green-600 text-sm bg-green-50 p-2 rounded">{success}</p>}

          {/* Name & color */}
          <div>
            <label className="block text-xs font-medium text-gray-600 mb-1">{tr('calendarAdmin.calendarName')}</label>
            <input
              value={name}
              onChange={(e) => setName(e.target.value)}
              className="w-full border border-gray-300 rounded px-3 py-1.5 text-sm"
            />
          </div>
          <div>
            <ColorPicker value={color} onChange={setColor} label={tr('calendarAdmin.color')} />
          </div>
          <button
            onClick={() => {
              setError(null);
              setSuccess(null);
              updateMut.mutate({
                name,
                color,
                default_event_duration_minutes: defaultDuration,
                default_event_start_hour: defaultStartHour,
                default_event_assignment: defaultEventAssignment,
                default_task_assignment: defaultTaskAssignment,
              });
            }}
            disabled={updateMut.isPending}
            className="w-full bg-green-600 text-white py-2 rounded text-sm hover:bg-green-700 disabled:opacity-50"
          >
            {updateMut.isPending ? tr('calendarAdmin.saving') : tr('calendarAdmin.saveChanges')}
          </button>

          <div className="grid grid-cols-2 gap-2">
            <label className="flex flex-col gap-1 text-xs text-gray-600">
              {tr('calendarAdmin.defaultDuration')}
              <input
                type="number"
                min={1}
                max={1440}
                value={defaultDuration}
                onChange={(e) => setDefaultDuration(Math.max(1, Math.min(1440, parseInt(e.target.value, 10) || 60)))}
                className="border border-gray-300 rounded px-3 py-1.5 text-sm"
              />
            </label>
            <label className="flex flex-col gap-1 text-xs text-gray-600">
              {tr('calendarAdmin.defaultStartHour')}
              <input
                type="number"
                min={0}
                max={23}
                value={defaultStartHour}
                onChange={(e) => setDefaultStartHour(Math.max(0, Math.min(23, parseInt(e.target.value, 10) || 0)))}
                className="border border-gray-300 rounded px-3 py-1.5 text-sm"
              />
            </label>
          </div>

          <div className="grid gap-3 sm:grid-cols-2">
            <label className="flex flex-col gap-1 text-xs text-gray-600">
              {tr('calendarAdmin.defaultEventAssignment')}
              <select
                value={defaultEventAssignment}
                disabled={!isOwner}
                onChange={(event) => setDefaultEventAssignment(event.target.value as typeof defaultEventAssignment)}
                className="border border-gray-300 rounded px-3 py-2 text-sm disabled:bg-gray-50"
              >
                <option value="creator">{tr('calendarAdmin.assignmentCreator')}</option>
                {!isPersonal && <option value="all">{tr('calendarAdmin.assignmentAll')}</option>}
                <option value="none">{tr('calendarAdmin.assignmentNone')}</option>
              </select>
            </label>
            <label className="flex flex-col gap-1 text-xs text-gray-600">
              {tr('calendarAdmin.defaultTaskAssignment')}
              <select
                value={defaultTaskAssignment}
                disabled={!isOwner}
                onChange={(event) => setDefaultTaskAssignment(event.target.value as typeof defaultTaskAssignment)}
                className="border border-gray-300 rounded px-3 py-2 text-sm disabled:bg-gray-50"
              >
                <option value="creator">{tr('calendarAdmin.assignmentCreator')}</option>
                {!isPersonal && <option value="all">{tr('calendarAdmin.assignmentAll')}</option>}
                <option value="none">{tr('calendarAdmin.assignmentNone')}</option>
              </select>
            </label>
          </div>

          <CalendarReminderSettings calendarId={calendar.id} isOwner={isOwner} />

          {/* Members */}
          <div className="pt-2">
            <h3 className="text-xs font-semibold text-gray-500 uppercase tracking-wider mb-2">{tr('calendarAdmin.members')}</h3>
            <ul className="space-y-2">
              {members.map((m) => (
                <li key={m.id} className="flex items-center justify-between gap-2">
                  <div className="min-w-0">
                    <p className="text-sm font-medium text-gray-800 truncate">{m.display_name}</p>
                    <p className="text-xs text-gray-500 truncate">@{m.username}</p>
                    {m.email && <p className="text-xs text-gray-500 truncate">{m.email}</p>}
                  </div>
                  <div className="flex items-center gap-1 shrink-0">
                    {m.accepted_at && isOwner && !isPersonal && !isGroup ? (
                      <select
                        value={m.role}
                        disabled={roleMut.isPending}
                        onChange={(e) => {
                          const nextRole = e.target.value as 'owner' | 'member' | 'reader';
                          if (nextRole === m.role) {
                            return;
                          }
                          setError(null);
                          setSuccess(null);
                          roleMut.mutate({ memberId: m.id, role: nextRole });
                        }}
                        className="text-xs rounded border border-gray-300 bg-white px-1.5 py-0.5 text-gray-700"
                        aria-label={`Set role for @${m.username}`}
                      >
                        <option value="member">{tr('calendarAdmin.member')}</option>
                        <option value="reader">{tr('calendarAdmin.reader')}</option>
                        <option value="owner">{tr('calendarAdmin.owner')}</option>
                      </select>
                    ) : (
                      <span className={`text-xs px-1.5 py-0.5 rounded ${m.role === 'owner' ? 'bg-green-100 text-green-700' : 'bg-gray-100 text-gray-600'}`}>
                        {m.accepted_at ? m.role : tr('calendarAdmin.invited')}
                      </span>
                    )}
                    {isOwner && !isPersonal && !isGroup && m.role !== 'owner' && (
                      <button
                        onClick={() => {
                          if (!window.confirm(tr('calendarAdmin.confirmRemoveMember'))) return;
                          setError(null);
                          removeMut.mutate(m.id);
                        }}
                        className="text-xs text-red-400 hover:text-red-600"
                        title={tr('calendarAdmin.removeMember')}
                      >
                        ✕
                      </button>
                    )}
                  </div>
                </li>
              ))}
            </ul>
          </div>

          {/* Invite */}
          <div className="pt-2">
            <h3 className="text-xs font-semibold text-gray-500 uppercase tracking-wider mb-2">{tr('calendarAdmin.inviteSomeone')}</h3>
            <div className="flex gap-2" ref={inviteWrapperRef}>
              <div className="relative flex-1">
                <input
                  placeholder={tr('calendarAdmin.searchUser')}
                  value={inviteQuery}
                  onFocus={() => setInviteOpen(true)}
                  onChange={(e) => {
                    setInviteQuery(e.target.value);
                    setSelectedInviteUser(null);
                    setHighlightedInviteIndex(-1);
                    setInviteOpen(true);
                  }}
                  className="w-full border border-gray-300 rounded px-2 py-1.5 text-sm"
                  onKeyDown={(e) => {
                    if (e.key === 'Escape') {
                      setInviteOpen(false);
                      return;
                    }
                    if (e.key === 'ArrowDown') {
                      e.preventDefault();
                      setInviteOpen(true);
                      if (inviteCandidates.length > 0) {
                        setHighlightedInviteIndex((current) => {
                          if (current < 0) {
                            return 0;
                          }
                          return (current + 1) % inviteCandidates.length;
                        });
                      }
                      return;
                    }
                    if (e.key === 'ArrowUp') {
                      e.preventDefault();
                      setInviteOpen(true);
                      if (inviteCandidates.length > 0) {
                        setHighlightedInviteIndex((current) => {
                          if (current < 0) {
                            return inviteCandidates.length - 1;
                          }
                          return (current - 1 + inviteCandidates.length) % inviteCandidates.length;
                        });
                      }
                      return;
                    }
                    if (e.key === 'Enter' && inviteOpen && highlightedInviteIndex >= 0 && inviteCandidates[highlightedInviteIndex]) {
                      e.preventDefault();
                      const pickedUser = inviteCandidates[highlightedInviteIndex];
                      setSelectedInviteUser(pickedUser);
                      setInviteQuery(pickedUser.username);
                      setInviteOpen(false);
                      return;
                    }
                    if (e.key === 'Enter' && canInvite) {
                      e.preventDefault();
                      submitInvite();
                    }
                  }}
                  aria-label={tr('calendarAdmin.searchUserAria')}
                  role="combobox"
                  aria-haspopup="listbox"
                  aria-expanded={inviteOpen}
                  aria-controls={inviteListboxId}
                  aria-activedescendant={highlightedInviteIndex >= 0 ? `${inviteListboxId}-option-${highlightedInviteIndex}` : undefined}
                />
                {inviteOpen && (
                  <div id={inviteListboxId} className="absolute z-30 mt-1 max-h-56 w-full overflow-auto rounded-md border border-gray-200 bg-white shadow-lg" role="listbox" aria-label={tr('calendarAdmin.userSearchResults')}>
                    {normalizedInviteSearchQuery.length < 2 ? (
                      <p className="px-3 py-2 text-xs text-gray-500">{tr('calendarAdmin.typeMinChars')}</p>
                    ) : isSearchingUsers ? (
                      <p className="px-3 py-2 text-xs text-gray-500">{tr('calendarAdmin.searchingUsers')}</p>
                    ) : hasOnlyExistingMembers ? (
                      <p className="px-3 py-2 text-xs text-gray-500">{tr('calendarAdmin.alreadyMembers')}</p>
                    ) : inviteCandidates.length === 0 ? (
                      <p className="px-3 py-2 text-xs text-gray-500">{tr('calendarAdmin.noUsersFound')}</p>
                    ) : (
                      inviteCandidates.map((user, index) => (
                        <button
                          key={user.id}
                          id={`${inviteListboxId}-option-${index}`}
                          type="button"
                          role="option"
                          aria-selected={index === highlightedInviteIndex}
                          onClick={() => {
                            setSelectedInviteUser(user);
                            setInviteQuery(user.username);
                            setHighlightedInviteIndex(index);
                            setInviteOpen(false);
                          }}
                          onMouseEnter={() => setHighlightedInviteIndex(index)}
                          className={`w-full border-b border-gray-100 px-3 py-2 text-left last:border-b-0 ${index === highlightedInviteIndex ? 'bg-gray-50' : 'hover:bg-gray-50'}`}
                        >
                          <p className="text-sm text-gray-900 truncate">{user.display_name}</p>
                          <p className="text-xs text-gray-500 truncate">@{user.username}{user.email ? ` · ${user.email}` : ''}</p>
                        </button>
                      ))
                    )}
                  </div>
                )}
              </div>
              {!isGroup && <select
                value={inviteRole}
                onChange={(e) => setInviteRole(e.target.value as 'owner' | 'member' | 'reader')}
                disabled={!isOwner || inviteMut.isPending}
                className="border border-gray-300 rounded px-2 py-1.5 text-sm bg-white"
                aria-label={tr('calendarAdmin.inviteRoleAria')}
              >
                <option value="member">{tr('calendarAdmin.member')}</option>
                <option value="reader">{tr('calendarAdmin.reader')}</option>
                {!isPersonal && <option value="owner">{tr('calendarAdmin.owner')}</option>}
              </select>}
              <button
                onClick={submitInvite}
                disabled={!canInvite || inviteMut.isPending || !isOwner || isGroup}
                className="bg-green-600 text-white px-3 py-1.5 rounded text-sm hover:bg-green-700 disabled:opacity-50"
              >
                {tr('calendarAdmin.invite')}
              </button>
            </div>
          </div>

          <label className="flex flex-col gap-1 text-xs text-gray-600">Default visibility for members
            <select aria-label="Calendar default visibility" disabled={!isOwner} value={defaultVisibility} onChange={(event) => setDefaultVisibility(event.target.value as Visibility)} className="rounded border border-gray-300 px-3 py-2 text-sm">
              {Object.entries(visibilityLabels).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
            </select>
          </label>
          {currentMember?.accepted_at && (!isOwner || (calendar.owner_id !== currentUserId && !isPersonalOwner)) && (
            <div className="pt-4 border-t border-gray-200">
              <button
                onClick={() => {
                  if (window.confirm(tr('calendarAdmin.confirmLeave'))) {
                    setError(null);
                    leaveMut.mutate();
                  }
                }}
                disabled={leaveMut.isPending}
                className="w-full border border-amber-300 text-amber-700 py-2 rounded text-sm hover:bg-amber-50 disabled:opacity-50"
              >
                {leaveMut.isPending ? tr('calendarAdmin.leaving') : tr('calendarAdmin.leaveCalendar')}
              </button>
            </div>
          )}

          {/* Danger zone */}
          {isOwner && !isPersonal && (
          <div className="pt-4 border-t border-gray-200">
            <button
              onClick={() => {
                if (window.confirm(tr('calendarAdmin.confirmDelete'))) {
                  setError(null);
                  deleteMut.mutate();
                }
              }}
              disabled={deleteMut.isPending}
              className="w-full border border-red-300 text-red-600 py-2 rounded text-sm hover:bg-red-50 disabled:opacity-50"
            >
              {deleteMut.isPending ? tr('calendarAdmin.deleting') : tr('calendarAdmin.deleteCalendar')}
            </button>
          </div>
          )}
        </div>
    </>
  );

  if (embedded) {
    return <div className="rounded-xl border border-gray-200 bg-white shadow-sm overflow-hidden">{content}</div>;
  }

  return (
    <div className="fixed inset-0 z-50 flex justify-end" onClick={onClose}>
      <div
        className="w-[28rem] max-w-[96vw] bg-white shadow-xl h-full overflow-y-auto border-l border-gray-200"
        onClick={(e) => e.stopPropagation()}
      >
        {content}
      </div>
    </div>
  );
}
