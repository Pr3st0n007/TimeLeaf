'use client';
import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { useAuthStore } from '@/store/auth.store';
import { colorForDisplay } from '@/lib/colors';
import type { Memo } from '@timeleaf/shared';

const MEMO_MAX_LENGTH = 2000;

interface CalendarInfo {
  id: string;
  name: string;
  color: string;
}

/** "5 minutes ago" style label using the browser locale. */
function formatRelativeTime(iso: string, locale?: string): string {
  const then = new Date(iso).getTime();
  if (Number.isNaN(then)) return '';
  const diffSec = Math.round((then - Date.now()) / 1000);
  const rtf = new Intl.RelativeTimeFormat(locale, { numeric: 'auto' });
  const abs = Math.abs(diffSec);
  if (abs < 60) return rtf.format(Math.trunc(diffSec), 'second');
  if (abs < 3600) return rtf.format(Math.trunc(diffSec / 60), 'minute');
  if (abs < 86400) return rtf.format(Math.trunc(diffSec / 3600), 'hour');
  if (abs < 2592000) return rtf.format(Math.trunc(diffSec / 86400), 'day');
  if (abs < 31536000) return rtf.format(Math.trunc(diffSec / 2592000), 'month');
  return rtf.format(Math.trunc(diffSec / 31536000), 'year');
}

export function KeepPanel() {
  const queryClient = useQueryClient();
  const user = useAuthStore((s) => s.user);
  const locale = typeof navigator !== 'undefined' ? navigator.language : undefined;

  const [selectedCalendarId, setSelectedCalendarId] = useState('');
  const [draft, setDraft] = useState('');
  const [editingId, setEditingId] = useState<string | null>(null);
  const [editingBody, setEditingBody] = useState('');
  const [error, setError] = useState<string | null>(null);

  const { data: calendarsRes } = useQuery({
    queryKey: ['calendars'],
    queryFn: () => getApiClient().get<CalendarInfo[]>('/api/v1/calendars'),
  });
  const calendars = calendarsRes?.data ?? [];
  const calendarId = selectedCalendarId || user?.default_memo_calendar_id || calendars[0]?.id || '';
  const selectedCalendar = calendars.find((c) => c.id === calendarId);

  const memosQuery = useQuery({
    queryKey: ['memos', calendarId],
    queryFn: async () => {
      const res = await getApiClient().get<Memo[]>(`/api/v1/calendars/${calendarId}/memos`);
      if (res.error) throw new Error(res.error.message);
      return res.data ?? [];
    },
    enabled: Boolean(calendarId),
  });

  const createMut = useMutation({
    mutationFn: async (body: string) => {
      const res = await getApiClient().post<Memo>(`/api/v1/calendars/${calendarId}/memos`, { body });
      if (res.error) throw new Error(res.error.message);
      return res.data;
    },
    onSuccess: () => {
      setDraft('');
      queryClient.invalidateQueries({ queryKey: ['memos', calendarId] });
    },
    onError: (err: unknown) => {
      setError((err as { message?: string })?.message ?? 'Failed to add memo');
    },
  });

  const updateMut = useMutation({
    mutationFn: async ({ id, body }: { id: string; body: string }) => {
      const res = await getApiClient().patch<Memo>(`/api/v1/memos/${id}`, { body });
      if (res.error) throw new Error(res.error.message);
      return res.data;
    },
    onSuccess: () => {
      setEditingId(null);
      setEditingBody('');
      queryClient.invalidateQueries({ queryKey: ['memos', calendarId] });
    },
    onError: (err: unknown) => {
      setError((err as { message?: string })?.message ?? 'Failed to update memo');
    },
  });

  const deleteMut = useMutation({
    mutationFn: async (id: string) => {
      const res = await getApiClient().delete(`/api/v1/memos/${id}`);
      if (res.error) throw new Error(res.error.message);
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['memos', calendarId] });
    },
    onError: (err: unknown) => {
      setError((err as { message?: string })?.message ?? 'Failed to delete memo');
    },
  });

  function handleCreate(e: React.FormEvent) {
    e.preventDefault();
    const body = draft.trim();
    if (!body || !calendarId) return;
    setError(null);
    createMut.mutate(body);
  }

  const memos = memosQuery.data ?? [];

  return (
    <div className="mx-auto max-w-2xl space-y-4">
      {/* Calendar selector */}
      <div className="flex flex-wrap items-center gap-3 rounded-lg bg-white p-4 shadow">
        <label htmlFor="keep-calendar" className="flex items-center gap-2 text-sm text-gray-700">
          <span className="text-xs font-medium text-gray-600">Calendar:</span>
        </label>
        <div className="flex items-center gap-2">
          {selectedCalendar && (
            <span
              className="h-3 w-3 rounded-full"
              style={{ backgroundColor: colorForDisplay(selectedCalendar.color) }}
              aria-hidden="true"
            />
          )}
          <select
            id="keep-calendar"
            value={calendarId}
            onChange={(e) => setSelectedCalendarId(e.target.value)}
            className="rounded border border-gray-300 px-3 py-1.5 text-sm"
          >
            {calendars.map((c) => (
              <option key={c.id} value={c.id}>{c.name}</option>
            ))}
          </select>
        </div>
      </div>

      {error && <p className="rounded bg-red-50 p-2 text-sm text-red-500">{error}</p>}

      {/* Composer */}
      <form onSubmit={handleCreate} className="rounded-lg bg-white p-4 shadow">
        <label htmlFor="keep-composer" className="mb-1 block text-xs font-medium text-gray-600">
          Add a note
        </label>
        <textarea
          id="keep-composer"
          value={draft}
          onChange={(e) => setDraft(e.target.value)}
          placeholder="Keep an idea, list, or reminder without a date…"
          rows={3}
          maxLength={MEMO_MAX_LENGTH}
          className="w-full resize-none rounded border border-gray-300 px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-green-500"
        />
        <div className="mt-2 flex items-center justify-between">
          <span className="text-xs text-gray-400">{draft.length}/{MEMO_MAX_LENGTH}</span>
          <button
            type="submit"
            disabled={createMut.isPending || !draft.trim() || !calendarId}
            className="rounded bg-green-600 px-4 py-1.5 text-sm text-white hover:bg-green-700 disabled:opacity-50"
          >
            {createMut.isPending ? 'Adding…' : 'Add note'}
          </button>
        </div>
      </form>

      {/* Memo list */}
      {memosQuery.isLoading && (
        <p className="py-8 text-center text-sm text-gray-400">Loading notes…</p>
      )}
      {memosQuery.isError && (
        <p className="py-4 text-center text-sm text-red-600">Failed to load notes.</p>
      )}
      {!memosQuery.isLoading && !memosQuery.isError && memos.length === 0 && (
        <p className="py-8 text-center text-sm text-gray-400">
          No notes yet. Keep unscheduled ideas here until they become events.
        </p>
      )}

      <ul className="space-y-3" aria-label="Notes">
        {memos.map((memo) => {
          const isOwn = memo.author_id === user?.id;
          const isEditing = editingId === memo.id;
          return (
            <li key={memo.id} className="rounded-lg bg-white p-4 shadow">
              <div className="mb-2 flex items-center justify-between gap-2">
                <div className="flex min-w-0 items-center gap-2">
                  <div className="flex h-7 w-7 shrink-0 items-center justify-center rounded-full bg-green-600 text-xs font-bold text-white">
                    {memo.author_name.charAt(0).toUpperCase()}
                  </div>
                  <div className="min-w-0">
                    <p className="truncate text-sm font-medium text-gray-800">{memo.author_name}</p>
                    <p className="text-xs text-gray-400">
                      {formatRelativeTime(memo.created_at, locale)}
                      {memo.updated_at !== memo.created_at && ' (edited)'}
                    </p>
                  </div>
                </div>
                {isOwn && !isEditing && (
                  <div className="flex shrink-0 gap-1">
                    <button
                      type="button"
                      onClick={() => {
                        setEditingId(memo.id);
                        setEditingBody(memo.body);
                      }}
                      className="rounded border border-gray-300 px-2 py-1 text-xs text-gray-700 hover:bg-gray-50"
                    >
                      Edit
                    </button>
                    <button
                      type="button"
                      onClick={() => {
                        if (window.confirm('Delete this note?')) deleteMut.mutate(memo.id);
                      }}
                      disabled={deleteMut.isPending}
                      className="rounded border border-red-300 px-2 py-1 text-xs text-red-600 hover:bg-red-50 disabled:opacity-50"
                    >
                      Delete
                    </button>
                  </div>
                )}
              </div>

              {isEditing ? (
                <form
                  onSubmit={(e) => {
                    e.preventDefault();
                    const body = editingBody.trim();
                    if (!body) return;
                    setError(null);
                    updateMut.mutate({ id: memo.id, body });
                  }}
                  className="space-y-2"
                >
                  <textarea
                    value={editingBody}
                    onChange={(e) => setEditingBody(e.target.value)}
                    rows={3}
                    maxLength={MEMO_MAX_LENGTH}
                    aria-label="Edit note"
                    className="w-full resize-none rounded border border-gray-300 px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-green-500"
                  />
                  <div className="flex justify-end gap-1">
                    <button
                      type="submit"
                      disabled={updateMut.isPending || !editingBody.trim()}
                      className="rounded bg-green-600 px-3 py-1 text-xs text-white hover:bg-green-700 disabled:opacity-50"
                    >
                      {updateMut.isPending ? 'Saving…' : 'Save'}
                    </button>
                    <button
                      type="button"
                      onClick={() => {
                        setEditingId(null);
                        setEditingBody('');
                      }}
                      className="rounded border border-gray-300 px-3 py-1 text-xs text-gray-600 hover:bg-gray-50"
                    >
                      Cancel
                    </button>
                  </div>
                </form>
              ) : (
                <p className="whitespace-pre-wrap break-words text-sm text-gray-800">{memo.body}</p>
              )}
            </li>
          );
        })}
      </ul>
    </div>
  );
}
