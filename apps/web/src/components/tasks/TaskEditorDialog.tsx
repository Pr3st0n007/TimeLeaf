'use client';
import { useState, useEffect } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import type { Task } from '@timeleaf/shared';

interface Calendar {
  id: string;
  name: string;
  color: string;
}

interface Props {
  task?: Task | null;
  onClose: () => void;
}

export function TaskEditorDialog({ task, onClose }: Props) {
  const queryClient = useQueryClient();
  const isEdit = !!task;

  const [title, setTitle] = useState(task?.title ?? '');
  const [description, setDescription] = useState(task?.description ?? '');
  const [priority, setPriority] = useState<'low' | 'medium' | 'high' | 'urgent'>(task?.priority ?? 'medium');
  const [status, setStatus] = useState(task?.status ?? 'open');
  const [dueDate, setDueDate] = useState(task?.due_date ?? '');
  const [dueTime, setDueTime] = useState(task?.due_time ?? '');
  const [calendarId, setCalendarId] = useState(task?.calendar_id ?? '');
  const [error, setError] = useState<string | null>(null);

  const { data: calRes } = useQuery({
    queryKey: ['calendars'],
    queryFn: () => getApiClient().get<Calendar[]>('/api/v1/calendars'),
    enabled: !isEdit,
  });
  const calendars = calRes?.data ?? [];

  const saveMut = useMutation({
    mutationFn: async () => {
      if (isEdit) {
        const res = await getApiClient().patch<Task>(`/api/v1/tasks/${task.id}`, {
          title, description: description || null, priority, status,
          due_date: dueDate || null, due_time: dueTime || null,
          version: task.version,
        });
        if (res.error?.code === 'CONFLICT') throw new Error('Conflict: please reload and try again');
        if (res.error) throw new Error(res.error.message);
        return res;
      } else {
        const res = await getApiClient().post<Task>('/api/v1/tasks', {
          title, description: description || null, priority,
          due_date: dueDate || null, due_time: dueTime || null,
          calendar_id: calendarId || null,
        });
        if (res.error) throw new Error(res.error.message);
        return res;
      }
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['tasks'] });
      onClose();
    },
    onError: (e: Error) => setError(e.message),
  });

  const deleteMut = useMutation({
    mutationFn: () => getApiClient().delete(`/api/v1/tasks/${task?.id}`),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['tasks'] });
      onClose();
    },
    onError: () => setError('Failed to delete task'),
  });

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => { if (e.key === 'Escape') onClose(); };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);

  return (
    <div className="fixed inset-0 z-50 overflow-y-auto bg-black/40" onClick={onClose}>
      <div className="flex min-h-full items-center justify-center p-4">
        <div
          className="bg-white rounded-xl shadow-2xl w-full max-w-lg p-6 my-4"
          onClick={(e) => e.stopPropagation()}
        >
        <h2 className="text-lg font-semibold text-gray-800 mb-4">{isEdit ? 'Edit task' : 'New task'}</h2>

        {error && <p className="text-red-500 text-sm bg-red-50 p-2 rounded mb-3">{error}</p>}

        <div className="space-y-3">
          <div>
            <label className="block text-sm font-medium text-gray-700 mb-1">Title *</label>
            <input
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              className="w-full border border-gray-300 rounded px-3 py-2 text-sm"
              placeholder="Task title"
            />
          </div>

          {!isEdit && calendars.length > 0 && (
            <div>
              <label className="block text-sm font-medium text-gray-700 mb-1">Calendar</label>
              <select
                value={calendarId}
                onChange={(e) => setCalendarId(e.target.value)}
                className="w-full border border-gray-300 rounded px-3 py-2 text-sm"
              >
                <option value="">No calendar</option>
                {calendars.map((c) => (
                  <option key={c.id} value={c.id}>{c.name}</option>
                ))}
              </select>
            </div>
          )}

          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="block text-sm font-medium text-gray-700 mb-1">Priority</label>
              <select
                value={priority}
                onChange={(e) => setPriority(e.target.value as typeof priority)}
                className="w-full border border-gray-300 rounded px-3 py-2 text-sm"
              >
                <option value="low">Low</option>
                <option value="medium">Medium</option>
                <option value="high">High</option>
                <option value="urgent">Urgent</option>
              </select>
            </div>

            {isEdit && (
              <div>
                <label className="block text-sm font-medium text-gray-700 mb-1">Status</label>
                <select
                  value={status}
                  onChange={(e) => setStatus(e.target.value as typeof status)}
                  className="w-full border border-gray-300 rounded px-3 py-2 text-sm"
                >
                  <option value="open">Open</option>
                  <option value="in_progress">In Progress</option>
                  <option value="done">Done</option>
                  <option value="cancelled">Cancelled</option>
                </select>
              </div>
            )}
          </div>

          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="block text-sm font-medium text-gray-700 mb-1">Due date</label>
              <input
                type="date"
                value={dueDate}
                onChange={(e) => setDueDate(e.target.value)}
                className="w-full border border-gray-300 rounded px-3 py-2 text-sm"
              />
            </div>
            <div>
              <label className="block text-sm font-medium text-gray-700 mb-1">Due time</label>
              <input
                type="time"
                value={dueTime}
                onChange={(e) => setDueTime(e.target.value)}
                className="w-full border border-gray-300 rounded px-3 py-2 text-sm"
              />
            </div>
          </div>

          <div>
            <label className="block text-sm font-medium text-gray-700 mb-1">Description</label>
            <textarea
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              rows={3}
              className="w-full border border-gray-300 rounded px-3 py-2 text-sm"
              placeholder="Optional description"
            />
          </div>
        </div>

        <div className="flex justify-between mt-6">
          {isEdit ? (
            <button
              onClick={() => deleteMut.mutate()}
              disabled={deleteMut.isPending}
              className="text-red-500 hover:text-red-700 text-sm disabled:opacity-50"
            >
              Delete
            </button>
          ) : <div />}
          <div className="flex gap-2">
            <button onClick={onClose} className="px-4 py-2 text-sm text-gray-600 hover:text-gray-800">
              Cancel
            </button>
            <button
              onClick={() => { setError(null); saveMut.mutate(); }}
              disabled={!title || saveMut.isPending}
              className="px-4 py-2 bg-green-600 text-white rounded text-sm hover:bg-green-700 disabled:opacity-50"
            >
              {saveMut.isPending ? 'Saving…' : isEdit ? 'Save' : 'Create'}
            </button>
          </div>
        </div>
        </div>
      </div>
    </div>
  );
}
