'use client';
import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import type { EventAttachment } from '@timeleaf/shared';
import {
  TIMEZONES,
  getBrowserTimezone,
  utcToWallClock,
  wallClockToUtc,
  wallDateToUtc,
} from '@/lib/timezones';

interface Calendar {
  id: string;
  name: string;
  color: string;
  timezone?: string;
  default_event_duration_minutes?: number;
  default_event_start_hour?: number;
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
  timezone?: string | null;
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

function pad2(n: number): string {
  return n < 10 ? `0${n}` : `${n}`;
}

/** Difference in minutes between two `YYYY-MM-DDTHH:MM` wall-clock strings. */
function minutesBetween(startLocal: string, endLocal: string): number {
  const s = new Date(startLocal).getTime();
  const e = new Date(endLocal).getTime();
  if (Number.isNaN(s) || Number.isNaN(e)) return 60;
  return Math.round((e - s) / 60000);
}

/** Add `minutes` to a `YYYY-MM-DDTHH:MM` wall-clock string, preserving the format. */
function addMinutesLocal(local: string, minutes: number): string {
  const d = new Date(local);
  if (Number.isNaN(d.getTime())) return local;
  d.setMinutes(d.getMinutes() + minutes);
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}T${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
}

/**
 * Replace the date portion of a `YYYY-MM-DDTHH:MM` string while preserving
 * the time. Used by the date-only input so toggling all-day on/off doesn't
 * destroy the user's chosen time.
 */
function replaceDatePart(local: string, dateStr: string): string {
  const time = local && local.length >= 16 ? local.slice(11, 16) : '00:00';
  return `${dateStr}T${time}`;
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
  // Resolve the active timezone: explicit on event > selected calendar > browser.
  const browserTz = getBrowserTimezone();
  const initialCalendar = calendars.find((c) => c.id === (event?.calendar_id ?? defaultCalendarId ?? calendars[0]?.id));
  const [timezone, setTimezone] = useState<string>(
    event?.timezone ?? initialCalendar?.timezone ?? browserTz,
  );
  // Track whether the user explicitly chose a timezone (so changing the calendar
  // doesn't silently overwrite their choice).
  const [tzManuallySet, setTzManuallySet] = useState<boolean>(Boolean(event?.timezone));
  const [showDetails, setShowDetails] = useState<boolean>(Boolean(event?.timezone));

  const [title, setTitle] = useState(event?.title ?? '');
  const [description, setDescription] = useState(event?.description ?? '');
  const [startAt, setStartAt] = useState(() => {
    const tz = event?.timezone ?? initialCalendar?.timezone ?? browserTz;
    const iso = event?.start_at ?? defaultStart ?? new Date().toISOString();
    return utcToWallClock(iso, tz);
  });
  const [endAt, setEndAt] = useState(() => {
    const tz = event?.timezone ?? initialCalendar?.timezone ?? browserTz;
    const iso = event?.end_at ?? defaultEnd ?? new Date(Date.now() + 3600_000).toISOString();
    return utcToWallClock(iso, tz);
  });
  // Tracks whether the user has manually edited the end time. While false, we
  // auto-shift the end by the same delta as the start so the duration stays
  // stable when the user picks a new start.
  const [endManuallyEdited, setEndManuallyEdited] = useState(false);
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
    mutationFn: () => {
      // Convert the wall-clock inputs to UTC using the chosen timezone. For
      // all-day events, anchor at 00:00 / 23:59 in that timezone.
      const startIso = allDay
        ? wallDateToUtc(startAt.slice(0, 10), 0, 0, timezone)
        : wallClockToUtc(startAt, timezone);
      const endIso = allDay
        ? wallDateToUtc(endAt.slice(0, 10), 23, 59, timezone)
        : wallClockToUtc(endAt, timezone);
      // Only send timezone when it differs from the browser's, so we don't
      // pollute the DB for users who didn't override anything.
      const tzPayload = timezone && timezone !== browserTz ? timezone : null;
      if (isEdit && event?.id) {
        return getApiClient().patch(`/api/v1/events/${event.id}`, {
          title,
          description: description || null,
          start_at: startIso,
          end_at: endIso,
          all_day: allDay,
          location: location || null,
          url: url || null,
          label_color: useLabelColor ? labelColor : null,
          recurrence_rule: recurrencePreset === 'custom' ? customRrule || null : buildRrule(recurrencePreset, startAt) || null,
          // Only include reminder_offsets when the user explicitly changed the reminder
          // to avoid inadvertently clearing existing reminders on the backend.
          ...(reminderChanged && { reminder_offsets: reminderOffset ? [parseInt(reminderOffset, 10)] : [] }),
          timezone: tzPayload,
          version: event.version,
        });
      }
      return getApiClient().post('/api/v1/events', {
        calendar_id: calendarId,
        title,
        description: description || null,
        start_at: startIso,
        end_at: endIso,
        all_day: allDay,
        location: location || null,
        url: url || null,
        label_color: useLabelColor ? labelColor : null,
        recurrence_rule: recurrencePreset === 'custom' ? customRrule || null : buildRrule(recurrencePreset, startAt) || null,
        reminder_offsets: reminderOffset ? [parseInt(reminderOffset, 10)] : [],
        timezone: tzPayload,
      });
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

  /**
   * Update the start and, while the user hasn't manually edited the end, shift
   * the end by the same delta so the duration stays stable.
   */
  function handleStartChange(next: string) {
    if (!next) {
      setStartAt(next);
      return;
    }
    if (!endManuallyEdited && startAt && endAt) {
      const delta = minutesBetween(startAt, endAt);
      setEndAt(addMinutesLocal(next, delta > 0 ? delta : 60));
    } else if (endAt && new Date(endAt) <= new Date(next)) {
      // Even when the user has edited the end, keep it strictly after the start.
      setEndAt(addMinutesLocal(next, 60));
    }
    setStartAt(next);
  }

  function handleEndChange(next: string) {
    setEndAt(next);
    setEndManuallyEdited(true);
  }

  /**
   * Toggle "all day" without losing the user's chosen times: when turning it
   * off we restore the previously typed time portion, when turning it on we
   * keep the time around (it just isn't shown) so a later toggle-off feels
   * non-destructive.
   */
  function handleAllDayChange(next: boolean) {
    setAllDay(next);
    if (next) {
      // Make sure end-date is on/after start-date so a fresh toggle is sane.
      if (startAt && endAt && endAt.slice(0, 10) < startAt.slice(0, 10)) {
        setEndAt(replaceDatePart(endAt, startAt.slice(0, 10)));
      }
    }
  }

  function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (!title.trim()) {
      setError('Title is required');
      return;
    }
    if (!startAt || !endAt) {
      setError('Start and end times are required');
      return;
    }
    if (allDay) {
      const startDate = startAt.slice(0, 10);
      const endDate = endAt.slice(0, 10);
      if (endDate < startDate) {
        setError('End date must be on or after the start date');
        return;
      }
    } else if (new Date(endAt) < new Date(startAt)) {
      setError('End time must be after the start time');
      return;
    }
    setError(null);
    saveMut.mutate();
  }

  return (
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
                onChange={(e) => {
                  const newId = e.target.value;
                  setCalendarId(newId);
                  if (!tzManuallySet) {
                    const cal = calendars.find((c) => c.id === newId);
                    if (cal?.timezone) setTimezone(cal.timezone);
                  }
                }}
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
              onChange={(e) => handleAllDayChange(e.target.checked)}
              className="rounded"
            />
            <label htmlFor="allDay" className="text-sm text-gray-700">All day</label>
          </div>

          <div className="grid grid-cols-2 gap-2">
            <div>
              <label className="block text-xs font-medium text-gray-600 mb-1">Start</label>
              <input
                type={allDay ? 'date' : 'datetime-local'}
                value={allDay ? startAt.slice(0, 10) : startAt}
                onChange={(e) =>
                  handleStartChange(allDay ? replaceDatePart(startAt, e.target.value) : e.target.value)
                }
                className="w-full border border-gray-300 rounded px-2 py-1.5 text-sm"
                required
              />
            </div>
            <div>
              <label className="block text-xs font-medium text-gray-600 mb-1">End</label>
              <input
                type={allDay ? 'date' : 'datetime-local'}
                value={allDay ? endAt.slice(0, 10) : endAt}
                min={allDay ? startAt.slice(0, 10) : startAt}
                onChange={(e) =>
                  handleEndChange(allDay ? replaceDatePart(endAt, e.target.value) : e.target.value)
                }
                className="w-full border border-gray-300 rounded px-2 py-1.5 text-sm"
                required
              />
            </div>
          </div>
          <p className="text-xs text-gray-500">
            Times in <span className="font-medium">{timezone}</span>
            {timezone !== browserTz && <> · your browser is {browserTz}</>}
          </p>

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

          {isEdit && event?.id && (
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
                  {(attachmentsQuery.data ?? []).map((a) => (
                    <li key={a.id} className="flex items-center justify-between gap-2 rounded bg-white px-2 py-1.5 text-xs">
                      <div className="min-w-0">
                        <p className="truncate font-medium text-gray-700">{a.original_name}</p>
                        <p className="text-gray-500">{formatBytes(a.size_bytes)} • {a.mime_type}</p>
                      </div>
                      <button
                        type="button"
                        onClick={() => deleteAttachmentMut.mutate(a.id)}
                        disabled={deleteAttachmentMut.isPending}
                        className="shrink-0 rounded border border-red-300 px-2 py-1 text-red-600 hover:bg-red-50 disabled:opacity-50"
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

          <div className="border-t border-gray-200 pt-3">
            <button
              type="button"
              onClick={() => setShowDetails((v) => !v)}
              className="flex w-full items-center justify-between text-xs font-medium text-gray-600 hover:text-gray-800"
              aria-expanded={showDetails}
            >
              <span>Details</span>
              <span aria-hidden="true">{showDetails ? '−' : '+'}</span>
            </button>
            {showDetails && (
              <div className="mt-2">
                <label className="block text-xs font-medium text-gray-600 mb-1">Timezone</label>
                <select
                  value={timezone}
                  onChange={(e) => { setTimezone(e.target.value); setTzManuallySet(true); }}
                  className="w-full border border-gray-300 rounded px-3 py-2 text-sm"
                >
                  {TIMEZONES.includes(timezone) ? null : <option value={timezone}>{timezone}</option>}
                  {TIMEZONES.map((tz) => (
                    <option key={tz} value={tz}>{tz}</option>
                  ))}
                </select>
                <p className="mt-1 text-xs text-gray-500">
                  Stored as UTC; displayed wall-clock matches the selected timezone.
                </p>
              </div>
            )}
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
  );
}
