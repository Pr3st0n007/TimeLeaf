'use client';
import { useMemo, useState } from 'react';
import {
  useInfiniteQuery,
  useMutation,
  useQuery,
  useQueryClient,
} from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { useAuthStore } from '@/store/auth.store';
import { usePreferences } from '@/lib/usePreferences';
import { formatDate, formatDateTime } from '@/lib/formatting';
import { colorForDisplay } from '@/lib/colors';
import { EventAccessPanel } from './EventAccessPanel';
import { EventReminderSummary } from './CalendarReminderSettings';
import type { Person } from '@timeleaf/shared';
import type {
  Event,
   EventAttendee,
  EventComment,
  EventCommentPage,
  EventReactionAggregate,
} from '@timeleaf/shared';

/** Common emojis offered by the "+" reaction picker (TimeTree-style). */
const COMMON_EMOJIS = ['👍', '❤️', '😂', '🎉', '😮', '😢', '🙏', '🔥', '👀', '✅'];

const COMMENTS_PAGE_SIZE = 30;

interface CalendarInfo {
  id: string;
  name: string;
  color: string;
}

interface Props {
  event: Event;
  calendars: CalendarInfo[];
  /** Effective display timezone resolved by the parent. */
  displayTz: string;
  /** Called when the user clicks "Edit" — the parent opens the editor dialog. */
  onEdit: () => void;
  onClose: () => void;
}

/** Only http/https URLs are rendered as clickable links. */
function isSafeHttpUrl(url: string): boolean {
  try {
    const parsed = new URL(url);
    return parsed.protocol === 'http:' || parsed.protocol === 'https:';
  } catch {
    return false;
  }
}

export function EventDetailDialog({ event: initialEvent, calendars, displayTz, onEdit, onClose }: Props) {
  const queryClient = useQueryClient();
  const user = useAuthStore((s) => s.user);
  const prefs = usePreferences();
  const eventQuery = useQuery({ queryKey: ['event', initialEvent.id], queryFn: async () => {
    const response = await getApiClient().get<Event>(`/api/v1/events/${initialEvent.id}`);
    if (response.error || !response.data) throw new Error(response.error?.message ?? 'Event not found');
    return { ...response.data, start_at: initialEvent.start_at, end_at: initialEvent.end_at };
  } });
  const event = eventQuery.data ?? initialEvent;
  const fullDetails = eventQuery.data?.visibility === 'full';
  const fmtOpts = { tz: displayTz, dateFormat: prefs.dateFormat, timeFormat: prefs.timeFormat, locale: prefs.locale };

  const [emojiPickerOpen, setEmojiPickerOpen] = useState(false);
  const [commentDraft, setCommentDraft] = useState('');
  const [editingCommentId, setEditingCommentId] = useState<string | null>(null);
  const [editingBody, setEditingBody] = useState('');
  const [error, setError] = useState<string | null>(null);

  const calendar = calendars.find((c) => c.id === event.calendar_id);

  // --- Members (used for the attendees row and comment author names) ---
  const membersQuery = useQuery({
    queryKey: ['people'],
    queryFn: async () => {
      const res = await getApiClient().get<Person[]>('/api/v1/people');
      if (res.error) throw new Error(res.error.message);
      return res.data ?? [];
    },
  });
  const memberNameById = useMemo(() => {
    const map: Record<string, string> = {};
    for (const m of membersQuery.data ?? []) {
      map[m.id] = m.display_name;
    }
    return map;
  }, [membersQuery.data]);
  const attendeesQuery = useQuery({
    queryKey: ["event-attendees", event.id],
    queryFn: async () => {
      const res = await getApiClient().get<EventAttendee[]>(`/api/v1/events/${event.id}/attendees`);
      if (res.error) throw new Error(res.error.message);
      return res.data ?? [];
    },
  });
  const attendees = attendeesQuery.data ?? [];

  // --- Reactions ---
  const reactionsQuery = useQuery({
    enabled: fullDetails,
    queryKey: ['event-reactions', event.id],
    queryFn: async () => {
      const res = await getApiClient().get<EventReactionAggregate[]>(
        `/api/v1/events/${event.id}/reactions`,
      );
      if (res.error) throw new Error(res.error.message);
      return res.data ?? [];
    },
  });
  const reactions = reactionsQuery.data ?? [];

  const toggleReactionMut = useMutation({
    mutationFn: async ({ emoji, reacted }: { emoji: string; reacted: boolean }) => {
      const res = reacted
        ? await getApiClient().delete<EventReactionAggregate[]>(
            `/api/v1/events/${event.id}/reactions/${encodeURIComponent(emoji)}`,
          )
        : await getApiClient().post<EventReactionAggregate[]>(
            `/api/v1/events/${event.id}/reactions`,
            { emoji },
          );
      if (res.error) throw new Error(res.error.message);
      return res.data ?? [];
    },
    onSuccess: (aggregate) => {
      queryClient.setQueryData(['event-reactions', event.id], aggregate);
    },
    onError: (err: unknown) => {
      setError((err as { message?: string })?.message ?? 'Failed to update reaction');
    },
  });

  function toggleReaction(emoji: string) {
    const existing = reactions.find((r) => r.emoji === emoji);
    setError(null);
    setEmojiPickerOpen(false);
    toggleReactionMut.mutate({ emoji, reacted: Boolean(existing?.reactedByMe) });
  }

  // --- Comments (cursor pagination, newest first from the server) ---
  const commentsQuery = useInfiniteQuery({
    enabled: fullDetails,
    queryKey: ['event-comments', event.id],
    queryFn: async ({ pageParam }) => {
      const params = new URLSearchParams({ limit: String(COMMENTS_PAGE_SIZE) });
      if (pageParam) params.set('cursor', pageParam);
      const res = await getApiClient().get<EventCommentPage>(
        `/api/v1/events/${event.id}/comments?${params.toString()}`,
      );
      if (res.error) throw new Error(res.error.message);
      return res.data ?? { items: [], next_cursor: null };
    },
    initialPageParam: null as string | null,
    getNextPageParam: (lastPage) => lastPage.next_cursor,
  });

  // Pages arrive newest-first; render the thread chronologically (oldest at top).
  const commentsChronological: EventComment[] = useMemo(() => {
    const pages = commentsQuery.data?.pages ?? [];
    const all = pages.flatMap((p) => p.items);
    return [...all].reverse();
  }, [commentsQuery.data]);

  const createCommentMut = useMutation({
    mutationFn: async (body: string) => {
      const res = await getApiClient().post<EventComment>(
        `/api/v1/events/${event.id}/comments`,
        { body },
      );
      if (res.error) throw new Error(res.error.message);
      return res.data;
    },
    onSuccess: () => {
      setCommentDraft('');
      queryClient.invalidateQueries({ queryKey: ['event-comments', event.id] });
    },
    onError: (err: unknown) => {
      setError((err as { message?: string })?.message ?? 'Failed to post comment');
    },
  });

  const updateCommentMut = useMutation({
    mutationFn: async ({ commentId, body }: { commentId: string; body: string }) => {
      const res = await getApiClient().patch<EventComment>(
        `/api/v1/events/${event.id}/comments/${commentId}`,
        { body },
      );
      if (res.error) throw new Error(res.error.message);
      return res.data;
    },
    onSuccess: () => {
      setEditingCommentId(null);
      setEditingBody('');
      queryClient.invalidateQueries({ queryKey: ['event-comments', event.id] });
    },
    onError: (err: unknown) => {
      setError((err as { message?: string })?.message ?? 'Failed to update comment');
    },
  });

  const deleteCommentMut = useMutation({
    mutationFn: async (commentId: string) => {
      const res = await getApiClient().delete<{ message: string }>(
        `/api/v1/events/${event.id}/comments/${commentId}`,
      );
      if (res.error) throw new Error(res.error.message);
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['event-comments', event.id] });
    },
    onError: (err: unknown) => {
      setError((err as { message?: string })?.message ?? 'Failed to delete comment');
    },
  });

  function handleCommentSubmit(e: React.FormEvent) {
    e.preventDefault();
    const body = commentDraft.trim();
    if (!body) return;
    setError(null);
    createCommentMut.mutate(body);
  }

  const calendarColor = colorForDisplay(calendar?.color);
  const labelColor = event.visibility === 'full' ? event.label_color : null;
  const eventColor = colorForDisplay(labelColor, calendarColor);
  const whenLabel = event.all_day
    ? `${formatDate(event.start_at, { ...fmtOpts, tz: 'UTC' })} – ${formatDate(new Date(new Date(event.end_at).getTime() - 1), { ...fmtOpts, tz: 'UTC' })} (all day)`
    : `${formatDateTime(event.start_at, fmtOpts)} – ${formatDateTime(event.end_at, fmtOpts)}`;

  if (eventQuery.isPending || eventQuery.isError) return <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 p-4"><div role="dialog" aria-label="Event details" className="w-full max-w-lg rounded-lg bg-white p-6"><p role={eventQuery.isError ? 'alert' : 'status'}>{eventQuery.error?.message ?? 'Loading event...'}</p><button type="button" onClick={onClose} className="mt-3 text-green-700">Close</button></div></div>;

  return (
    <div className="fixed inset-0 z-50 overflow-y-auto bg-black/40" onClick={onClose}>
      <div className="flex min-h-full items-center justify-center p-4">
        <div
          className="bg-white rounded-xl shadow-xl w-full max-w-lg my-4 flex flex-col max-h-[90vh]"
          onClick={(e) => e.stopPropagation()}
          role="dialog"
          aria-label={`Event details: ${event.title}`}
        >
          {/* Header */}
          <div className="flex items-start justify-between gap-3 border-b border-gray-100 p-4">
            <div className="flex min-w-0 items-center gap-2">
              {labelColor != null && (
                <span
                  className="event-label-color-marker mt-0.5 h-3 w-3 shrink-0 rounded-full"
                  style={{ backgroundColor: eventColor }}
                  aria-hidden="true"
                />
              )}
              <h2 className="min-w-0 truncate text-lg font-semibold text-gray-800">
                {event.pinned && (
                  <span title="Pinned event" aria-label="Pinned" className="mr-1">📌</span>
                )}
                {event.title}
              </h2>
            </div>
            <div className="flex shrink-0 items-center gap-2">
              <button
                type="button"
                onClick={onEdit}
                hidden={!event.can_edit}
                className="rounded border border-gray-300 px-3 py-1 text-sm text-gray-700 hover:bg-gray-50"
              >
                Edit
              </button>
              <button
                type="button"
                onClick={onClose}
                className="text-xl leading-none text-gray-400 hover:text-gray-600"
                aria-label="Close event details"
              >
                ×
              </button>
            </div>
          </div>

          {/* Scrollable body */}
          <div className="flex-1 overflow-y-auto p-4 space-y-4">
            {error && <p className="rounded bg-red-50 p-2 text-sm text-red-500">{error}</p>}
            <EventReminderSummary event={event} onEdit={onEdit} />

            {/* Event fields */}
            <dl className="space-y-2 text-sm">
              <div className="flex items-start gap-2">
                <dt className="w-20 shrink-0 text-xs font-medium uppercase tracking-wide text-gray-400 pt-0.5">When</dt>
                <dd className="text-gray-800">{whenLabel}</dd>
              </div>
              {event.location && (
                <div className="flex items-start gap-2">
                  <dt className="w-20 shrink-0 text-xs font-medium uppercase tracking-wide text-gray-400 pt-0.5">Location</dt>
                  <dd className="min-w-0">
                    <a
                      href={`https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(event.location)}`}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="break-words text-green-700 hover:underline"
                    >
                      {event.location}
                    </a>
                  </dd>
                </div>
              )}
              {event.url && (
                <div className="flex items-start gap-2">
                  <dt className="w-20 shrink-0 text-xs font-medium uppercase tracking-wide text-gray-400 pt-0.5">URL</dt>
                  <dd className="min-w-0">
                    {isSafeHttpUrl(event.url) ? (
                      <a
                        href={event.url}
                        target="_blank"
                        rel="noopener noreferrer"
                        className="break-all text-green-700 hover:underline"
                      >
                        {event.url}
                      </a>
                    ) : (
                      <span className="break-all text-gray-800">{event.url}</span>
                    )}
                  </dd>
                </div>
              )}
              {event.description && (
                <div className="flex items-start gap-2">
                  <dt className="w-20 shrink-0 text-xs font-medium uppercase tracking-wide text-gray-400 pt-0.5">Notes</dt>
                  <dd className="whitespace-pre-wrap break-words text-gray-800">{event.description}</dd>
                </div>
              )}
              <div className="flex items-start gap-2">
                <dt className="w-20 shrink-0 text-xs font-medium uppercase tracking-wide text-gray-400 pt-0.5">Calendar</dt>
                <dd className="flex items-center gap-1.5 text-gray-800">
                  {calendar && (
                    <span
                      className="calendar-color-marker h-2.5 w-2.5 rounded-full"
                      style={{ backgroundColor: colorForDisplay(calendar.color) }}
                      aria-hidden="true"
                    />
                  )}
                  {calendar?.name ?? 'Unknown calendar'}
                </dd>
              </div>
              {attendees.length > 0 && (
                <div className="flex items-start gap-2">
                  <dt className="w-20 shrink-0 text-xs font-medium uppercase tracking-wide text-gray-400 pt-0.5">Attendees</dt>
                  <dd className="flex flex-wrap gap-1">
                     {attendees.map((attendee) => {
                       const name = attendee.display_name || memberNameById[attendee.user_id] || "Calendar member";
                       return (
                         <span
                           key={attendee.user_id}
                           className="rounded-full bg-gray-100 px-2 py-0.5 text-xs text-gray-700"
                           aria-label={attendee.response_status ? `${name}: ${attendee.response_status}` : name}
                         >
                           <span>{name}</span>
                           {attendee.is_optional && <span className="ml-1 text-gray-500">(Optional)</span>}
                           {attendee.response_status && <span className="ml-1 text-gray-500">({attendee.response_status})</span>}
                         </span>
                       );
                     })}
                  </dd>
                </div>
              )}
            </dl>

            <EventAccessPanel key={event.id} event={event} />

            {/* Reactions */}
            {fullDetails && <div>
              <h3 className="mb-1.5 text-xs font-medium uppercase tracking-wide text-gray-400">Reactions</h3>
              <div className="relative flex flex-wrap items-center gap-1.5" role="group" aria-label="Emoji reactions">
                {reactions.map((r) => (
                  <button
                    key={r.emoji}
                    type="button"
                    onClick={() => toggleReaction(r.emoji)}
                    disabled={toggleReactionMut.isPending}
                    aria-pressed={r.reactedByMe}
                    aria-label={`${r.emoji} ${r.count} ${r.reactedByMe ? '(you reacted, tap to remove)' : '(tap to react)'}`}
                    className={`flex items-center gap-1 rounded-full border px-2 py-0.5 text-sm transition-colors disabled:opacity-50 ${
                      r.reactedByMe
                        ? 'border-green-500 bg-green-50 text-green-800'
                        : 'border-gray-200 bg-gray-50 text-gray-700 hover:bg-gray-100'
                    }`}
                  >
                    <span aria-hidden="true">{r.emoji}</span>
                    <span className="text-xs font-medium">{r.count}</span>
                  </button>
                ))}
                <button
                  type="button"
                  onClick={() => setEmojiPickerOpen((o) => !o)}
                  aria-label="Add reaction"
                  aria-expanded={emojiPickerOpen}
                  className="flex h-7 w-7 items-center justify-center rounded-full border border-dashed border-gray-300 text-gray-500 hover:bg-gray-50"
                >
                  +
                </button>
                {emojiPickerOpen && (
                  <div
                    className="absolute left-0 top-full z-10 mt-1 flex flex-wrap gap-1 rounded-lg border border-gray-200 bg-white p-2 shadow-lg"
                    role="menu"
                    aria-label="Choose an emoji"
                  >
                    {COMMON_EMOJIS.map((emoji) => (
                      <button
                        key={emoji}
                        type="button"
                        role="menuitem"
                        onClick={() => toggleReaction(emoji)}
                        className="rounded p-1 text-lg hover:bg-gray-100"
                        aria-label={`React with ${emoji}`}
                      >
                        {emoji}
                      </button>
                    ))}
                  </div>
                )}
              </div>
            </div>}

            {/* Comments thread */}
            {fullDetails && <div>
              <h3 className="mb-1.5 text-xs font-medium uppercase tracking-wide text-gray-400">Comments</h3>

              {commentsQuery.hasNextPage && (
                <div className="mb-2 text-center">
                  <button
                    type="button"
                    onClick={() => commentsQuery.fetchNextPage()}
                    disabled={commentsQuery.isFetchingNextPage}
                    className="text-xs text-green-700 hover:text-green-800 hover:underline disabled:opacity-50"
                  >
                    {commentsQuery.isFetchingNextPage ? 'Loading…' : 'Load older comments'}
                  </button>
                </div>
              )}

              {commentsQuery.isLoading && (
                <p className="py-4 text-center text-xs text-gray-400">Loading comments…</p>
              )}
              {commentsQuery.isError && (
                <p className="py-2 text-center text-xs text-red-600">Failed to load comments.</p>
              )}
              {!commentsQuery.isLoading && !commentsQuery.isError && commentsChronological.length === 0 && (
                <p className="py-4 text-center text-xs text-gray-400">No comments yet. Start the conversation!</p>
              )}

              <ul className="space-y-2" aria-label="Comment thread">
                {commentsChronological.map((c) => {
                  const isOwn = c.author_id === user?.id;
                  const authorName = memberNameById[c.author_id] ?? 'Member';
                  const isEditing = editingCommentId === c.id;
                  return (
                    <li key={c.id} className={`flex ${isOwn ? 'justify-end' : 'justify-start'}`}>
                      <div className={`max-w-[80%] ${isOwn ? 'text-right' : 'text-left'}`}>
                        {!isOwn && (
                          <p className="mb-0.5 px-1 text-[11px] font-medium text-gray-500">{authorName}</p>
                        )}
                        {isEditing ? (
                          <form
                            onSubmit={(e) => {
                              e.preventDefault();
                              const body = editingBody.trim();
                              if (!body) return;
                              updateCommentMut.mutate({ commentId: c.id, body });
                            }}
                            className="space-y-1"
                          >
                            <textarea
                              value={editingBody}
                              onChange={(e) => setEditingBody(e.target.value)}
                              rows={2}
                              maxLength={4000}
                              aria-label="Edit comment"
                              className="w-full rounded border border-gray-300 px-2 py-1 text-left text-sm"
                            />
                            <div className="flex justify-end gap-1">
                              <button
                                type="submit"
                                disabled={updateCommentMut.isPending || !editingBody.trim()}
                                className="rounded bg-green-600 px-2 py-0.5 text-xs text-white hover:bg-green-700 disabled:opacity-50"
                              >
                                Save
                              </button>
                              <button
                                type="button"
                                onClick={() => {
                                  setEditingCommentId(null);
                                  setEditingBody('');
                                }}
                                className="rounded border border-gray-300 px-2 py-0.5 text-xs text-gray-600 hover:bg-gray-50"
                              >
                                Cancel
                              </button>
                            </div>
                          </form>
                        ) : (
                          <>
                            <div
                              className={`inline-block whitespace-pre-wrap break-words rounded-2xl px-3 py-1.5 text-left text-sm ${
                                isOwn
                                  ? 'rounded-br-sm bg-green-600 text-white'
                                  : 'rounded-bl-sm bg-gray-100 text-gray-800'
                              }`}
                            >
                              {c.body}
                            </div>
                            <p className="mt-0.5 px-1 text-[10px] text-gray-400">
                              {formatDateTime(c.created_at, fmtOpts)}
                              {c.updated_at !== c.created_at && ' (edited)'}
                              {isOwn && (
                                <>
                                  {' · '}
                                  <button
                                    type="button"
                                    onClick={() => {
                                      setEditingCommentId(c.id);
                                      setEditingBody(c.body);
                                    }}
                                    className="text-green-700 hover:underline"
                                    aria-label="Edit comment"
                                  >
                                    Edit
                                  </button>
                                  {' · '}
                                  <button
                                    type="button"
                                    onClick={() => {
                                      if (window.confirm('Delete this comment?')) {
                                        deleteCommentMut.mutate(c.id);
                                      }
                                    }}
                                    disabled={deleteCommentMut.isPending}
                                    className="text-red-600 hover:underline disabled:opacity-50"
                                    aria-label="Delete comment"
                                  >
                                    Delete
                                  </button>
                                </>
                              )}
                            </p>
                          </>
                        )}
                      </div>
                    </li>
                  );
                })}
              </ul>
            </div>}
          </div>

          {/* Comment input bar */}
          {fullDetails && <form
            onSubmit={handleCommentSubmit}
            className="flex items-end gap-2 border-t border-gray-100 p-3"
          >
            <textarea
              value={commentDraft}
              onChange={(e) => setCommentDraft(e.target.value)}
              onKeyDown={(e) => {
                if (e.key === 'Enter' && !e.shiftKey) {
                  e.preventDefault();
                  handleCommentSubmit(e);
                }
              }}
              placeholder="Write a comment…"
              rows={1}
              maxLength={4000}
              aria-label="Write a comment"
              className="max-h-24 flex-1 resize-none rounded-full border border-gray-300 px-4 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-green-500"
            />
            <button
              type="submit"
              disabled={createCommentMut.isPending || !commentDraft.trim()}
              className="shrink-0 rounded-full bg-green-600 px-4 py-2 text-sm font-medium text-white hover:bg-green-700 disabled:opacity-50"
            >
              {createCommentMut.isPending ? '…' : 'Send'}
            </button>
          </form>}
        </div>
      </div>
    </div>
  );
}
