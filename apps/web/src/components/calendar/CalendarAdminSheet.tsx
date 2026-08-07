'use client';
import { useEffect, useMemo, useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';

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
  owner_id: string;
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
}

export function CalendarAdminSheet({ calendar, onClose }: Props) {
  const queryClient = useQueryClient();
  const [name, setName] = useState(calendar.name);
  const [color, setColor] = useState(calendar.color);
  const [inviteQuery, setInviteQuery] = useState('');
  const [debouncedInviteQuery, setDebouncedInviteQuery] = useState('');
  const [selectedInviteUser, setSelectedInviteUser] = useState<UserSearchItem | null>(null);
  const [inviteOpen, setInviteOpen] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [success, setSuccess] = useState<string | null>(null);
  const inviteWrapperRef = useRef<HTMLDivElement>(null);

  const { data: membersRes, refetch: refetchMembers } = useQuery({
    queryKey: ['calendars', calendar.id, 'members'],
    queryFn: () =>
      getApiClient().get<{ calendar: Calendar; members: Member[] }>(`/api/v1/calendars/${calendar.id}/members`),
  });

  const members = membersRes?.data?.members ?? [];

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
    queryKey: ['users', 'search', debouncedInviteQuery],
    queryFn: async () => {
      const params = new URLSearchParams({ query: debouncedInviteQuery });
      return getApiClient().get<{ items: UserSearchItem[] }>(`/api/v1/users/search?${params.toString()}`);
    },
    enabled: inviteOpen && debouncedInviteQuery.length >= 2,
  });

  const inviteCandidates = useMemo(() => {
    const users = usersSearchRes?.data?.data?.items ?? [];
    return users.filter((user) => !memberUserIds.has(user.id));
  }, [memberUserIds, usersSearchRes]);

  const updateMut = useMutation({
    mutationFn: (data: { name: string; color: string }) =>
      getApiClient().patch(`/api/v1/calendars/${calendar.id}`, data),
    onSuccess: () => {
      setSuccess('Calendar updated');
      queryClient.invalidateQueries({ queryKey: ['calendars'] });
    },
    onError: () => setError('Failed to update calendar'),
  });

  const inviteMut = useMutation({
    mutationFn: (username: string) =>
      getApiClient().post(`/api/v1/calendars/${calendar.id}/invites`, { username }),
    onSuccess: (_data, username) => {
      setSuccess(`Invited @${username}`);
      setInviteQuery('');
      setDebouncedInviteQuery('');
      setSelectedInviteUser(null);
      setInviteOpen(false);
      refetchMembers();
    },
    onError: (err: unknown) => {
      const msg = (err as { message?: string })?.message ?? 'Failed to invite user';
      setError(msg);
    },
  });

  const removeMut = useMutation({
    mutationFn: (memberId: string) =>
      getApiClient().delete(`/api/v1/calendars/${calendar.id}/members/${memberId}`),
    onSuccess: () => {
      refetchMembers();
    },
    onError: () => setError('Failed to remove member'),
  });

  const deleteMut = useMutation({
    mutationFn: () => getApiClient().delete(`/api/v1/calendars/${calendar.id}`),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['calendars'] });
      onClose();
    },
    onError: () => setError('Failed to delete calendar'),
  });

  const inviteIdentifier = selectedInviteUser
    ? selectedInviteUser.username
    : inviteQuery.trim().replace(/^@/, '').toLowerCase();

  const canInvite = inviteIdentifier.length > 0;

  const submitInvite = () => {
    if (!canInvite) {
      return;
    }
    setError(null);
    setSuccess(null);
    inviteMut.mutate(inviteIdentifier);
  };

  return (
    <div className="fixed inset-0 z-50 flex justify-end" onClick={onClose}>
      <div
        className="w-80 bg-white shadow-xl h-full overflow-y-auto border-l border-gray-200"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="p-4 border-b border-gray-200 flex items-center justify-between">
          <h2 className="font-semibold text-gray-800">Calendar Settings</h2>
          <button onClick={onClose} className="text-gray-400 hover:text-gray-600 text-xl">×</button>
        </div>

        <div className="p-4 space-y-4">
          {error && <p className="text-red-500 text-sm bg-red-50 p-2 rounded">{error}</p>}
          {success && <p className="text-green-600 text-sm bg-green-50 p-2 rounded">{success}</p>}

          {/* Name & color */}
          <div>
            <label className="block text-xs font-medium text-gray-600 mb-1">Calendar name</label>
            <input
              value={name}
              onChange={(e) => setName(e.target.value)}
              className="w-full border border-gray-300 rounded px-3 py-1.5 text-sm"
            />
          </div>
          <div>
            <label className="block text-xs font-medium text-gray-600 mb-1">Color</label>
            <input
              type="color"
              value={color}
              onChange={(e) => setColor(e.target.value)}
              className="h-8 w-20 cursor-pointer border border-gray-300 rounded"
            />
          </div>
          <button
            onClick={() => { setError(null); setSuccess(null); updateMut.mutate({ name, color }); }}
            disabled={updateMut.isPending}
            className="w-full bg-green-600 text-white py-2 rounded text-sm hover:bg-green-700 disabled:opacity-50"
          >
            {updateMut.isPending ? 'Saving…' : 'Save changes'}
          </button>

          {/* Members */}
          <div className="pt-2">
            <h3 className="text-xs font-semibold text-gray-500 uppercase tracking-wider mb-2">Members</h3>
            <ul className="space-y-2">
              {members.map((m) => (
                <li key={m.id} className="flex items-center justify-between gap-2">
                  <div className="min-w-0">
                    <p className="text-sm font-medium text-gray-800 truncate">{m.display_name}</p>
                    <p className="text-xs text-gray-500 truncate">@{m.username}</p>
                    {m.email && <p className="text-xs text-gray-500 truncate">{m.email}</p>}
                  </div>
                  <div className="flex items-center gap-1 shrink-0">
                    <span className={`text-xs px-1.5 py-0.5 rounded ${m.role === 'owner' ? 'bg-green-100 text-green-700' : 'bg-gray-100 text-gray-600'}`}>
                      {m.accepted_at ? m.role : 'invited'}
                    </span>
                    {m.role !== 'owner' && (
                      <button
                        onClick={() => { setError(null); removeMut.mutate(m.id); }}
                        className="text-xs text-red-400 hover:text-red-600"
                        title="Remove member"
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
            <h3 className="text-xs font-semibold text-gray-500 uppercase tracking-wider mb-2">Invite someone</h3>
            <div className="flex gap-2" ref={inviteWrapperRef}>
              <div className="relative flex-1">
                <input
                  placeholder="Search user"
                  value={inviteQuery}
                  onFocus={() => setInviteOpen(true)}
                  onChange={(e) => {
                    setInviteQuery(e.target.value);
                    setSelectedInviteUser(null);
                    setInviteOpen(true);
                  }}
                  className="w-full border border-gray-300 rounded px-2 py-1.5 text-sm"
                  onKeyDown={(e) => {
                    if (e.key === 'Escape') {
                      setInviteOpen(false);
                      return;
                    }
                    if (e.key === 'Enter' && canInvite) {
                      e.preventDefault();
                      submitInvite();
                    }
                  }}
                  aria-label="Search user to invite"
                  aria-haspopup="listbox"
                  aria-expanded={inviteOpen}
                />
                {inviteOpen && (
                  <div className="absolute z-30 mt-1 max-h-56 w-full overflow-auto rounded-md border border-gray-200 bg-white shadow-lg" role="listbox" aria-label="User search results">
                    {inviteQuery.trim().length < 2 ? (
                      <p className="px-3 py-2 text-xs text-gray-500">Type at least 2 characters</p>
                    ) : isSearchingUsers ? (
                      <p className="px-3 py-2 text-xs text-gray-500">Searching users…</p>
                    ) : inviteCandidates.length === 0 ? (
                      <p className="px-3 py-2 text-xs text-gray-500">No users found</p>
                    ) : (
                      inviteCandidates.map((user) => (
                        <button
                          key={user.id}
                          type="button"
                          role="option"
                          onClick={() => {
                            setSelectedInviteUser(user);
                            setInviteQuery(user.username);
                            setInviteOpen(false);
                          }}
                          className="w-full border-b border-gray-100 px-3 py-2 text-left hover:bg-gray-50 last:border-b-0"
                        >
                          <p className="text-sm text-gray-900 truncate">{user.display_name}</p>
                          <p className="text-xs text-gray-500 truncate">@{user.username}{user.email ? ` · ${user.email}` : ''}</p>
                        </button>
                      ))
                    )}
                  </div>
                )}
              </div>
              <button
                onClick={submitInvite}
                disabled={!canInvite || inviteMut.isPending}
                className="bg-green-600 text-white px-3 py-1.5 rounded text-sm hover:bg-green-700 disabled:opacity-50"
              >
                Invite
              </button>
            </div>
          </div>

          {/* Danger zone */}
          <div className="pt-4 border-t border-gray-200">
            <button
              onClick={() => {
                if (window.confirm('Delete this calendar? This cannot be undone.')) {
                  setError(null);
                  deleteMut.mutate();
                }
              }}
              disabled={deleteMut.isPending}
              className="w-full border border-red-300 text-red-600 py-2 rounded text-sm hover:bg-red-50 disabled:opacity-50"
            >
              {deleteMut.isPending ? 'Deleting…' : 'Delete calendar'}
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
