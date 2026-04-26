'use client';
import { useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';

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
  const [recurrence, setRecurrence] = useState(event?.recurrence_rule ?? '');
  const [error, setError] = useState<string | null>(null);

  const saveMut = useMutation({
    mutationFn: () => {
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
          recurrence_rule: recurrence || null,
          version: event.version,
        });
      }
      return getApiClient().post('/api/v1/events', {
        calendar_id: calendarId,
        title,
        description: description || null,
        start_at: fromDatetimeLocal(startAt),
        end_at: fromDatetimeLocal(endAt),
        all_day: allDay,
        location: location || null,
        url: url || null,
        label_color: useLabelColor ? labelColor : null,
        recurrence_rule: recurrence || null,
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

  function handleSubmit(e: React.FormEvent) {
    e.preventDefault();
    if (!title.trim()) { setError('Title is required'); return; }
    if (!startAt || !endAt) { setError('Start and end times are required'); return; }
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

          <div>
            <label className="block text-xs font-medium text-gray-600 mb-1">Recurrence (RRULE)</label>
            <input
              value={recurrence}
              onChange={(e) => setRecurrence(e.target.value)}
              placeholder="e.g. FREQ=WEEKLY;BYDAY=MO"
              className="w-full border border-gray-300 rounded px-3 py-2 text-sm font-mono"
            />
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
