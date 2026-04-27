'use client';
import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getApiClient, resolveApiBaseUrl } from '@/lib/api';
import { useAuthStore } from '@/store/auth.store';
import type { EventAttachment } from '@timeleaf/shared';

async function downloadAttachment(
  eventId: string,
  attachmentId: string,
  token?: string | null,
): Promise<Response> {
  const url = `${resolveApiBaseUrl()}/api/v1/events/${eventId}/attachments/${attachmentId}/download`;
  return fetch(url, {
    method: 'GET',
    credentials: 'include',
    headers: token ? { Authorization: `Bearer ${token}` } : undefined,
  });
}

/**
 * Fetch an attachment as a Blob using the current access token. Used for
 * in-app previews (e.g. PDF viewer) where an <iframe> cannot send the
 * Authorization header itself.
 *
 * On a 401 response the access token is refreshed and the request is retried
 * once, matching the behaviour of `ApiClient.doFetch`.
 */
async function fetchAttachmentBlob(eventId: string, attachmentId: string): Promise<Blob> {
  let token = useAuthStore.getState().accessToken;
  let res = await downloadAttachment(eventId, attachmentId, token);

  if (res.status === 401) {
    await getApiClient().refreshAccessToken();
    token = useAuthStore.getState().accessToken;
    res = await downloadAttachment(eventId, attachmentId, token);
  }

  if (!res.ok) {
    throw new Error(`Failed to load attachment (HTTP ${res.status})`);
  }
  return res.blob();
}

interface Calendar {
  id: string;
  name: string;
  color: string;
}

interface EventData {
  id?: string;
  calendar_id: string;
  title: string;
  description?: string;
  start_at: string;
  end_at: string;
  all_day: boolean;
  location?: string;
  label_color?: string | null;
  url?: string | null;
  recurrence_rule?: string;
  status?: string;
  version?: number;
}

interface Props {
  event?: EventData | null;
  defaultStart?: string;
  defaultEnd?: string;
  defaultCalendarId?: string;
  calendars: Calendar[];
  onClose: () => void;
}

function toDatetimeLocal(iso: string): string {
  if (!iso) return '';
  return iso.slice(0, 16);
}

function fromDatetimeLocal(value: string): string {
  return value ? new Date(value).toISOString() : '';
}

const WEEKDAY_NAMES = ['SU', 'MO', 'TU', 'WE', 'TH', 'FR', 'SA'] as const;
const WEEKDAY_LABELS = ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday'] as const;

function formatBytes(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

function detectRecurrencePreset(rrule: string | null | undefined): string {
  if (!rrule) return '';
  if (rrule === 'FREQ=DAILY') return 'daily';
  if (/^FREQ=WEEKLY;BYDAY=/.test(rrule)) {
    // Only treat as the simple 'weekly' preset when a single weekday is specified.
    // Multi-day rules (e.g. BYDAY=MO,WE) or extra params are preserved as 'custom'
    // so they are not silently collapsed to a single day on save.
    const match = rrule.match(/^FREQ=WEEKLY;BYDAY=([A-Z]{2})$/);
    return match ? 'weekly' : 'custom';
  }
  if (rrule === 'FREQ=MONTHLY') return 'monthly';
  if (rrule === 'FREQ=YEARLY') return 'yearly';
  return 'custom';
}

function buildRrule(preset: string, startAt: string): string {
  if (preset === 'daily') return 'FREQ=DAILY';
  if (preset === 'weekly') {
    const day = startAt ? new Date(startAt).getDay() : 1;
    return `FREQ=WEEKLY;BYDAY=${WEEKDAY_NAMES[day]}`;
  }
  if (preset === 'monthly') return 'FREQ=MONTHLY';
  if (preset === 'yearly') return 'FREQ=YEARLY';
  return '';
}

export function EventEditorDialog({ event, defaultStart, defaultEnd, defaultCalendarId, calendars, onClose }: Props) {
  const queryClient = useQueryClient();
  const isEdit = !!event?.id;

  const [calendarId, setCalendarId] = useState(event?.calendar_id ?? defaultCalendarId ?? calendars[0]?.id ?? '');
  const [title, setTitle] = useState(event?.title ?? '');
  const [description, setDescription] = useState(event?.description ?? '');
  const [startAt, setStartAt] = useState(toDatetimeLocal(event?.start_at ?? defaultStart ?? new Date().toISOString()));
  const [endAt, setEndAt] = useState(toDatetimeLocal(event?.end_at ?? defaultEnd ?? new Date(Date.now() + 3600_000).toISOString()));
  const [allDay, setAllDay] = useState(event?.all_day ?? false);
  const [location, setLocation] = useState(event?.location ?? '');
  const [url, setUrl] = useState(event?.url ?? '');
  const [useLabelColor, setUseLabelColor] = useState(Boolean(event?.label_color));
  const [labelColor, setLabelColor] = useState(event?.label_color ?? '#2E6F40');
  const [recurrencePreset, setRecurrencePreset] = useState(() => detectRecurrencePreset(event?.recurrence_rule));
  const [customRrule, setCustomRrule] = useState(
    () => detectRecurrencePreset(event?.recurrence_rule) === 'custom' ? (event?.recurrence_rule ?? '') : '',
  );
  const [reminderOffset, setReminderOffset] = useState('');
  const [reminderChanged, setReminderChanged] = useState(false);
  const [error, setError] = useState<string | null>(null);
  // Files queued by the user before the event has been saved. They are uploaded
  // sequentially after the create POST returns the new event id.
  const [pendingFiles, setPendingFiles] = useState<File[]>([]);
  // Tracks the id of an event that was successfully created in a previous save
  // attempt but whose file uploads failed. Using this id prevents the mutation
  // from creating a duplicate event when the user retries the save.
  const [createdEventId, setCreatedEventId] = useState<string | null>(null);
  // Authenticated blob preview state (PDF only for now).
  const [preview, setPreview] = useState<{ name: string; url: string } | null>(null);
  const [previewLoadingId, setPreviewLoadingId] = useState<string | null>(null);

  // Revoke any object URL when the preview closes / dialog unmounts to avoid
  // leaking blob references in memory.
  useEffect(() => {
    return () => {
      if (preview) URL.revokeObjectURL(preview.url);
    };
  }, [preview]);

  const attachmentsQuery = useQuery({
    queryKey: ['event-attachments', event?.id],
    queryFn: async () => {
      if (!event?.id) return [] as EventAttachment[];
      const res = await getApiClient().get<EventAttachment[]>(`/api/v1/events/${event.id}/attachments`);
      if (res.error) {
        throw new Error(res.error.message);
      }
      return res.data ?? [];
    },
    enabled: Boolean(event?.id),
  });

  const saveMut = useMutation({
    mutationFn: async () => {
      if (isEdit && event?.id) {
        return getApiClient().patch(`/api/v1/events/${event.id}`, {
          title,
          description: description || null,
          start_at: fromDatetimeLocal(startAt),
          end_at: fromDatetimeLocal(endAt),
          all_day: allDay,
          location: location || null,
          url: url || null,
          label_color: useLabelColor ? labelColor : null,
          recurrence_rule: recurrencePreset === 'custom' ? customRrule || null : buildRrule(recurrencePreset, startAt) || null,
          // Only include reminder_offsets when the user explicitly changed the reminder
          // to avoid inadvertently clearing existing reminders on the backend.
          ...(reminderChanged && { reminder_offsets: reminderOffset ? [parseInt(reminderOffset, 10)] : [] }),
          version: event.version,
        });
      }

      // Snapshot the pending files at the time of submit so that any files the
      // user queues while the mutation is in-flight are not silently dropped.
      const filesToUpload = [...pendingFiles];

      // If the event was already created in a previous attempt (but uploads
      // failed), skip re-creating it to prevent duplicate events.
      let targetEventId = createdEventId;

      if (!targetEventId) {
        const createRes = await getApiClient().post<{ id: string }>('/api/v1/events', {
          calendar_id: calendarId,
          title,
          description: description || null,
          start_at: fromDatetimeLocal(startAt),
          end_at: fromDatetimeLocal(endAt),
          all_day: allDay,
          location: location || null,
          url: url || null,
          label_color: useLabelColor ? labelColor : null,
          recurrence_rule: recurrencePreset === 'custom' ? customRrule || null : buildRrule(recurrencePreset, startAt) || null,
          reminder_offsets: reminderOffset ? [parseInt(reminderOffset, 10)] : [],
        });
        if (createRes.error) {
          throw new Error(createRes.error.message);
        }
        targetEventId = createRes.data?.id ?? null;
        // Record the id immediately so that a subsequent retry (after a failed
        // upload) skips event creation and only retries the uploads.
        if (targetEventId) {
          setCreatedEventId(targetEventId);
        }
      }

      // Upload any files the user attached before saving. Sequential to keep
      // backend pressure low and to surface the first failure clearly.
      if (targetEventId && filesToUpload.length > 0) {
        for (const file of filesToUpload) {
          const fd = new FormData();
          fd.append('file', file);
          const upRes = await getApiClient().postForm<EventAttachment>(
            `/api/v1/events/${targetEventId}/attachments`,
            fd,
          );
          if (upRes.error) {
            throw new Error(`Event saved, but upload of "${file.name}" failed: ${upRes.error.message}`);
          }
          // Remove successfully uploaded files from the queue so they are not
          // re-uploaded if the user retries after a subsequent failure.
          setPendingFiles((prev) => prev.filter((f) => f !== file));
        }
      }
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['events'] });
      onClose();
    },
    onError: (err: unknown) => {
      setError((err as { message?: string })?.message ?? 'Failed to save event');
    },
  });

  const deleteMut = useMutation({
    mutationFn: () => getApiClient().delete(`/api/v1/events/${event!.id}`),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['events'] });
      onClose();
    },
    onError: () => setError('Failed to delete event'),
  });

  const uploadAttachmentMut = useMutation({
    mutationFn: async (file: File) => {
      if (!event?.id) {
        throw new Error('Please save the event before uploading attachments');
      }
      const formData = new FormData();
      formData.append('file', file);
      const res = await getApiClient().postForm<EventAttachment>(`/api/v1/events/${event.id}/attachments`, formData);
      if (res.error) {
        throw new Error(res.error.message);
      }
      return res.data;
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['event-attachments', event?.id] });
    },
    onError: (err: unknown) => {
      setError((err as { message?: string })?.message ?? 'Failed to upload attachment');
    },
  });

  const deleteAttachmentMut = useMutation({
    mutationFn: async (attachmentId: string) => {
      if (!event?.id) {
        throw new Error('Missing event id');
      }
      const res = await getApiClient().delete<{ message: string }>(
        `/api/v1/events/${event.id}/attachments/${attachmentId}`,
      );
      if (res.error) {
        throw new Error(res.error.message);
      }
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['event-attachments', event?.id] });
    },
    onError: (err: unknown) => {
      setError((err as { message?: string })?.message ?? 'Failed to delete attachment');
    },
  });

  function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (!title.trim()) { setError('Title is required'); return; }
    if (!startAt || !endAt) { setError('Start and end times are required'); return; }
    setError(null);
    saveMut.mutate();
  }

  return (
    <>
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40" onClick={onClose}>
      <div
        className="bg-white rounded-xl shadow-xl w-full max-w-md p-6"
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-label={isEdit ? 'Edit Event' : 'Create Event'}
      >
        <div className="flex items-center justify-between mb-4">
          <h2 className="font-semibold text-gray-800 text-lg">{isEdit ? 'Edit Event' : 'New Event'}</h2>
          <button onClick={onClose} className="text-gray-400 hover:text-gray-600 text-xl">×</button>
        </div>

        <form onSubmit={handleSubmit} className="space-y-3">
          {error && <p className="text-red-500 text-sm bg-red-50 p-2 rounded">{error}</p>}

          <div>
            <label className="block text-xs font-medium text-gray-600 mb-1">Title *</label>
            <input
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="Event title"
              className="w-full border border-gray-300 rounded px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-green-500"
              required
            />
          </div>

          {!isEdit && (
            <div>
              <label className="block text-xs font-medium text-gray-600 mb-1">Calendar</label>
              <select
                value={calendarId}
                onChange={(e) => setCalendarId(e.target.value)}
                className="w-full border border-gray-300 rounded px-3 py-2 text-sm"
              >
                {calendars.map((c) => (
                  <option key={c.id} value={c.id}>{c.name}</option>
                ))}
              </select>
            </div>
          )}

          <div className="flex items-center gap-2">
            <input
              id="allDay"
              type="checkbox"
              checked={allDay}
              onChange={(e) => setAllDay(e.target.checked)}
              className="rounded"
            />
            <label htmlFor="allDay" className="text-sm text-gray-700">All day</label>
          </div>

          <div className="grid grid-cols-2 gap-2">
            <div>
              <label className="block text-xs font-medium text-gray-600 mb-1">Start</label>
              <input
                type={allDay ? 'date' : 'datetime-local'}
                value={startAt}
                onChange={(e) => setStartAt(e.target.value)}
                className="w-full border border-gray-300 rounded px-2 py-1.5 text-sm"
              />
            </div>
            <div>
              <label className="block text-xs font-medium text-gray-600 mb-1">End</label>
              <input
                type={allDay ? 'date' : 'datetime-local'}
                value={endAt}
                onChange={(e) => setEndAt(e.target.value)}
                className="w-full border border-gray-300 rounded px-2 py-1.5 text-sm"
              />
            </div>
          </div>

          <div>
            <label className="block text-xs font-medium text-gray-600 mb-1">Location</label>
            <input
              value={location}
              onChange={(e) => setLocation(e.target.value)}
              placeholder="Optional location"
              className="w-full border border-gray-300 rounded px-3 py-2 text-sm"
            />
          </div>

          <div>
            <label className="block text-xs font-medium text-gray-600 mb-1">URL</label>
            <input
              type="url"
              value={url}
              onChange={(e) => setUrl(e.target.value)}
              placeholder="https://example.com"
              className="w-full border border-gray-300 rounded px-3 py-2 text-sm"
            />
          </div>

          <div>
            <div className="flex items-center justify-between mb-1">
              <label className="text-xs font-medium text-gray-600">Custom label color</label>
              <input
                type="checkbox"
                checked={useLabelColor}
                onChange={(e) => setUseLabelColor(e.target.checked)}
                className="rounded"
              />
            </div>
            <input
              type="color"
              value={labelColor}
              onChange={(e) => setLabelColor(e.target.value)}
              disabled={!useLabelColor}
              className="h-10 w-full border border-gray-300 rounded p-1 disabled:opacity-50"
            />
          </div>

          <div>
            <label className="block text-xs font-medium text-gray-600 mb-1">Description</label>
            <textarea
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              placeholder="Optional description"
              rows={2}
              className="w-full border border-gray-300 rounded px-3 py-2 text-sm resize-none"
            />
          </div>

          {isEdit && event?.id ? (
            <div className="space-y-2 rounded border border-gray-200 bg-gray-50 p-3">
              <div className="flex items-center justify-between">
                <label className="text-xs font-medium text-gray-600">Attachments</label>
                <label className="cursor-pointer text-xs text-green-700 hover:text-green-800">
                  + Add file
                  <input
                    type="file"
                    className="hidden"
                    onChange={(e) => {
                      const file = e.target.files?.[0];
                      if (file) {
                        uploadAttachmentMut.mutate(file);
                      }
                      e.currentTarget.value = '';
                    }}
                    disabled={uploadAttachmentMut.isPending}
                  />
                </label>
              </div>

              {attachmentsQuery.isLoading && <p className="text-xs text-gray-500">Loading attachments…</p>}

              {attachmentsQuery.isError && (
                <p className="text-xs text-red-600">
                  Failed to load attachments
                  {attachmentsQuery.error instanceof Error && attachmentsQuery.error.message
                    ? `: ${attachmentsQuery.error.message}`
                    : '.'}
                </p>
              )}

              {!attachmentsQuery.isLoading &&
                !attachmentsQuery.isError &&
                (attachmentsQuery.data?.length ?? 0) === 0 && (
                  <p className="text-xs text-gray-500">No attachments yet.</p>
                )}

              {!attachmentsQuery.isError && (
                <ul className="space-y-1">
                  {(attachmentsQuery.data ?? []).map((a) => {
                    const canPreview = a.mime_type === 'application/pdf';
                    const isLoadingPreview = previewLoadingId === a.id;
                    return (
                      <li key={a.id} className="flex items-center justify-between gap-2 rounded bg-white px-2 py-1.5 text-xs">
                        <div className="min-w-0">
                          <p className="truncate font-medium text-gray-700">{a.original_name}</p>
                          <p className="text-gray-500">{formatBytes(a.size_bytes)} • {a.mime_type}</p>
                        </div>
                        <div className="flex shrink-0 items-center gap-1">
                          {canPreview && (
                            <button
                              type="button"
                              onClick={async () => {
                                if (!event?.id) return;
                                setPreviewLoadingId(a.id);
                                setError(null);
                                try {
                                  const blob = await fetchAttachmentBlob(event.id, a.id);
                                  const url = URL.createObjectURL(blob);
                                  setPreview({ name: a.original_name, url });
                                } catch (err) {
                                  setError((err as Error).message);
                                } finally {
                                  setPreviewLoadingId(null);
                                }
                              }}
                              disabled={isLoadingPreview}
                              className="rounded border border-gray-300 px-2 py-1 text-gray-700 hover:bg-gray-50 disabled:opacity-50"
                            >
                              {isLoadingPreview ? '…' : 'Preview'}
                            </button>
                          )}
                          <button
                            type="button"
                            onClick={() => deleteAttachmentMut.mutate(a.id)}
                            disabled={deleteAttachmentMut.isPending}
                            className="rounded border border-red-300 px-2 py-1 text-red-600 hover:bg-red-50 disabled:opacity-50"
                          >
                            Remove
                          </button>
                        </div>
                      </li>
                    );
                  })}
                </ul>
              )}
            </div>
          ) : (
            <div className="space-y-2 rounded border border-gray-200 bg-gray-50 p-3">
              <div className="flex items-center justify-between">
                <label className="text-xs font-medium text-gray-600">Attachments</label>
                <label className="cursor-pointer text-xs text-green-700 hover:text-green-800">
                  + Add file
                  <input
                    type="file"
                    className="hidden"
                    onChange={(e) => {
                      const file = e.target.files?.[0];
                      if (file) {
                        setPendingFiles((prev) => [...prev, file]);
                      }
                      e.currentTarget.value = '';
                    }}
                    disabled={saveMut.isPending}
                  />
                </label>
              </div>
              {pendingFiles.length === 0 ? (
                <p className="text-xs text-gray-500">
                  Files added here are uploaded after the event is created.
                </p>
              ) : (
                <ul className="space-y-1">
                  {pendingFiles.map((f, idx) => (
                    <li
                      key={`${f.name}-${idx}`}
                      className="flex items-center justify-between gap-2 rounded bg-white px-2 py-1.5 text-xs"
                    >
                      <div className="min-w-0">
                        <p className="truncate font-medium text-gray-700">{f.name}</p>
                        <p className="text-gray-500">
                          {formatBytes(f.size)} • {f.type || 'unknown'}
                        </p>
                      </div>
                      <button
                        type="button"
                        onClick={() => setPendingFiles((prev) => prev.filter((_, i) => i !== idx))}
                        className="shrink-0 rounded border border-red-300 px-2 py-1 text-red-600 hover:bg-red-50"
                      >
                        Remove
                      </button>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          )}

          <div>
            <label className="block text-xs font-medium text-gray-600 mb-1">Recurrence</label>
            <select
              value={recurrencePreset}
              onChange={(e) => setRecurrencePreset(e.target.value)}
              className="w-full border border-gray-300 rounded px-3 py-2 text-sm"
            >
              <option value="">Does not repeat</option>
              <option value="daily">Daily</option>
              <option value="weekly">
                {startAt ? `Weekly on ${WEEKDAY_LABELS[new Date(startAt).getDay()]}` : 'Weekly'}
              </option>
              <option value="monthly">Monthly</option>
              <option value="yearly">Yearly</option>
              <option value="custom">Custom (RRULE)…</option>
            </select>
            {recurrencePreset === 'custom' && (
              <input
                value={customRrule}
                onChange={(e) => setCustomRrule(e.target.value)}
                placeholder="e.g. FREQ=WEEKLY;BYDAY=MO,WE"
                className="mt-1 w-full border border-gray-300 rounded px-3 py-2 text-sm font-mono"
              />
            )}
          </div>

          <div>
            <label className="block text-xs font-medium text-gray-600 mb-1">Reminder</label>
            <select
              value={reminderOffset}
              onChange={(e) => { setReminderOffset(e.target.value); setReminderChanged(true); }}
              className="w-full border border-gray-300 rounded px-3 py-2 text-sm"
            >
              <option value="">None</option>
              <option value="5">5 minutes before</option>
              <option value="15">15 minutes before</option>
              <option value="30">30 minutes before</option>
              <option value="60">1 hour before</option>
              <option value="1440">1 day before</option>
              <option value="10080">1 week before</option>
            </select>
          </div>

          <div className="flex gap-2 pt-2">
            <button
              type="submit"
              disabled={saveMut.isPending}
              className="flex-1 bg-green-600 text-white py-2 rounded text-sm hover:bg-green-700 disabled:opacity-50"
            >
              {saveMut.isPending ? 'Saving…' : isEdit ? 'Save changes' : 'Create'}
            </button>
            {isEdit && (
              <button
                type="button"
                onClick={() => {
                  if (window.confirm('Delete this event?')) deleteMut.mutate();
                }}
                disabled={deleteMut.isPending}
                className="px-4 border border-red-300 text-red-600 py-2 rounded text-sm hover:bg-red-50 disabled:opacity-50"
              >
                Delete
              </button>
            )}
            <button
              type="button"
              onClick={onClose}
              className="px-4 border border-gray-300 text-gray-600 py-2 rounded text-sm hover:bg-gray-50"
            >
              Cancel
            </button>
          </div>
        </form>
      </div>
    </div>
    {preview && (
      <div
        className="fixed inset-0 z-[60] flex items-center justify-center bg-black/70 p-4"
        onClick={() => setPreview(null)}
        role="dialog"
        aria-label={`Preview ${preview.name}`}
      >
        <div
          className="flex h-full max-h-[90vh] w-full max-w-4xl flex-col overflow-hidden rounded-lg bg-white shadow-xl"
          onClick={(e) => e.stopPropagation()}
        >
          <div className="flex items-center justify-between border-b border-gray-200 px-4 py-2">
            <p className="truncate text-sm font-medium text-gray-700">{preview.name}</p>
            <div className="flex items-center gap-2">
              <a
                href={preview.url}
                download={preview.name}
                className="rounded border border-gray-300 px-2 py-1 text-xs text-gray-700 hover:bg-gray-50"
              >
                Download
              </a>
              <button
                type="button"
                onClick={() => setPreview(null)}
                className="rounded px-2 py-1 text-xl leading-none text-gray-400 hover:text-gray-600"
                aria-label="Close preview"
              >
                ×
              </button>
            </div>
          </div>
          <iframe
            src={preview.url}
            title={`Preview of ${preview.name}`}
            className="h-full w-full flex-1 bg-gray-100"
          />
        </div>
      </div>
    )}
    </>
  );
}
