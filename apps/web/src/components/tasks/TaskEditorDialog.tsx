'use client';
import { useState, useEffect, useRef } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import type { Person, Task, TaskScope, Subtask, TaskComment } from '@timeleaf/shared';
import { useAuthStore } from '@/store/auth.store';
import { ConflictDialog } from '../ConflictDialog';
import { RecurrenceEditor } from '../calendar/RecurrenceEditor';
import { usePreferences } from '@/lib/usePreferences';

interface Calendar {
  id: string;
  name: string;
  color: string;
  group_id?: string | null;
  personal_user_id?: string | null;
  default_task_assignment?: 'creator' | 'all' | 'none';
}

interface TaskCommentsResponse {
  comments: TaskComment[];
  total: number;
}

interface Props {
  task?: Task | null;
  onClose: () => void;
}

type RecurringScope = TaskScope;

// ── Recurring scope mini-dialog ──────────────────────────────────────────────

function RecurringScopePrompt({
  onSelect,
  onCancel,
  mode,
}: {
  mode: 'save' | 'delete';
  onSelect: (scope: RecurringScope) => void;
  onCancel: () => void;
}) {
  return (
    <div className="fixed inset-0 z-[70] overflow-y-auto bg-black/50">
      <div className="flex min-h-full items-center justify-center p-4">
        <div
          className="bg-white rounded-xl shadow-xl w-full max-w-sm p-6"
          onClick={(e) => e.stopPropagation()}
        >
          <h2 className="font-semibold text-gray-800 text-lg mb-4">{mode === 'delete' ? 'Delete recurring task' : 'Edit recurring task'}</h2>
          <p className="text-sm text-gray-600 mb-4">How far should the changes apply?</p>
          <div className="space-y-2">
            {(
              [
                { scope: 'this' as RecurringScope, label: 'Just this task', desc: 'All other occurrences remain unchanged' },
                { scope: 'this_and_future' as RecurringScope, label: 'This and future tasks', desc: 'Splits the series from this occurrence onwards' },
                { scope: 'all' as RecurringScope, label: 'All tasks in the series', desc: 'Every past and future occurrence' },
              ] as const
            ).map(({ scope, label, desc }) => (
              <button
                key={scope}
                onClick={() => onSelect(scope)}
                className="w-full text-left border border-gray-200 rounded-lg p-3 hover:bg-gray-50 hover:border-green-400 transition-colors"
              >
                <p className="text-sm font-medium text-gray-800">{label}</p>
                <p className="text-xs text-gray-500 mt-0.5">{desc}</p>
              </button>
            ))}
          </div>
          <button onClick={onCancel} className="mt-4 text-sm text-gray-500 hover:text-gray-700">
            Cancel
          </button>
        </div>
      </div>
    </div>
  );
}

// ── Subtasks section (Step 13) ───────────────────────────────────────────────

function SubtasksSection({ taskId }: { taskId: string }) {
  const queryClient = useQueryClient();
  const [newTitle, setNewTitle] = useState('');

  const { data: subtasksRes } = useQuery({
    queryKey: ['task-subtasks', taskId],
    queryFn: () => getApiClient().get<Subtask[]>(`/api/v1/tasks/${taskId}/subtasks`),
  });
  const subtasks = subtasksRes?.data ?? [];

  const toggleMut = useMutation({
    mutationFn: ({ subId, isDone }: { subId: string; isDone: boolean }) =>
      getApiClient().patch(`/api/v1/tasks/${taskId}/subtasks/${subId}`, { is_done: isDone }),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['task-subtasks', taskId] }),
  });

  const deleteMut = useMutation({
    mutationFn: (subId: string) =>
      getApiClient().delete(`/api/v1/tasks/${taskId}/subtasks/${subId}`),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['task-subtasks', taskId] }),
  });

  const addMut = useMutation({
    mutationFn: (title: string) =>
      getApiClient().post(`/api/v1/tasks/${taskId}/subtasks`, {
        title,
        position: subtasks.length,
      }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['task-subtasks', taskId] });
      setNewTitle('');
    },
  });

  const done = subtasks.filter((s) => s.is_done).length;
  const total = subtasks.length;

  return (
    <div className="border-t border-gray-100 pt-4 mt-4">
      <div className="flex items-center justify-between mb-2">
        <h3 className="text-sm font-medium text-gray-700">Subtasks</h3>
        {total > 0 && <span className="text-xs text-gray-500">{done}/{total} done</span>}
      </div>

      {total > 0 && (
        <div className="w-full bg-gray-200 rounded-full h-1 mb-3">
          <div
            className="bg-green-500 h-1 rounded-full transition-all"
            style={{ width: `${Math.round((done / total) * 100)}%` }}
          />
        </div>
      )}

      <div className="space-y-1">
        {subtasks.map((sub) => (
          <div key={sub.id} className="flex items-center gap-2 group">
            <input
              type="checkbox"
              checked={sub.is_done}
              onChange={() => toggleMut.mutate({ subId: sub.id, isDone: !sub.is_done })}
              className="w-4 h-4 rounded accent-green-600 cursor-pointer"
            />
            <span className={`text-sm flex-1 ${sub.is_done ? 'line-through text-gray-400' : 'text-gray-700'}`}>
              {sub.title}
            </span>
            <button
              onClick={() => deleteMut.mutate(sub.id)}
              className="opacity-0 group-hover:opacity-100 text-gray-400 hover:text-red-500 text-xs px-1"
              title="Remove subtask"
            >
              ✕
            </button>
          </div>
        ))}
      </div>

      <div className="flex gap-2 mt-2">
        <input
          type="text"
          value={newTitle}
          onChange={(e) => setNewTitle(e.target.value)}
          onKeyDown={(e) => {
            if (e.key === 'Enter' && newTitle.trim()) {
              e.preventDefault();
              addMut.mutate(newTitle.trim());
            }
          }}
          placeholder="+ Add subtask…"
          className="flex-1 border border-gray-200 rounded px-2 py-1 text-sm focus:outline-none focus:border-green-400"
        />
        <button
          onClick={() => newTitle.trim() && addMut.mutate(newTitle.trim())}
          disabled={!newTitle.trim() || addMut.isPending}
          className="px-3 py-1 text-xs bg-green-600 text-white rounded hover:bg-green-700 disabled:opacity-50"
        >
          Add
        </button>
      </div>
    </div>
  );
}

// ── Comments section (Step 14) ───────────────────────────────────────────────

function relativeTime(isoStr: string): string {
  const diff = (Date.now() - new Date(isoStr).getTime()) / 1000;
  if (diff < 60) return 'just now';
  if (diff < 3600) return `${Math.floor(diff / 60)}m ago`;
  if (diff < 86400) return `${Math.floor(diff / 3600)}h ago`;
  return `${Math.floor(diff / 86400)}d ago`;
}

function initials(name: string): string {
  return name
    .split(' ')
    .slice(0, 2)
    .map((w) => w[0]?.toUpperCase() ?? '')
    .join('');
}

function CommentsSection({ taskId }: { taskId: string }) {
  const queryClient = useQueryClient();
  const currentUserId = useAuthStore((s) => s.user?.id);
  const [body, setBody] = useState('');
  const [editingId, setEditingId] = useState<string | null>(null);
  const [editBody, setEditBody] = useState('');

  const { data: comments = [] } = useQuery({
    queryKey: ['task-comments', taskId],
    queryFn: async () => {
      const response = await getApiClient().get<TaskCommentsResponse>(
        `/api/v1/tasks/${taskId}/comments?limit=50&offset=0`,
      );
      if (response.error) throw new Error(response.error.message);
      return response.data?.comments ?? [];
    },
  });

  const postMut = useMutation({
    mutationFn: (text: string) =>
      getApiClient().post(`/api/v1/tasks/${taskId}/comments`, { body: text }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['task-comments', taskId] });
      setBody('');
    },
  });

  const editMut = useMutation({
    mutationFn: ({ id, text }: { id: string; text: string }) =>
      getApiClient().patch(`/api/v1/tasks/${taskId}/comments/${id}`, { body: text }),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['task-comments', taskId] });
      setEditingId(null);
    },
  });

  const deleteMut = useMutation({
    mutationFn: (id: string) => getApiClient().delete(`/api/v1/tasks/${taskId}/comments/${id}`),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['task-comments', taskId] }),
  });

  return (
    <div className="border-t border-gray-100 pt-4 mt-4">
      <h3 className="text-sm font-medium text-gray-700 mb-3">Comments</h3>

      {comments.length === 0 && (
        <p className="text-xs text-gray-400 mb-3">No comments yet.</p>
      )}

      <div className="space-y-3 mb-3 max-h-64 overflow-y-auto">
        {comments.map((c) => (
          <div key={c.id} className="flex gap-2">
            <div className="w-7 h-7 rounded-full bg-green-200 text-green-800 text-xs flex items-center justify-center font-medium shrink-0">
              {initials(c.author_display_name ?? 'U')}
            </div>
            <div className="flex-1">
              <div className="flex items-baseline gap-2 flex-wrap">
                <span className="text-xs font-medium text-gray-800">{c.author_display_name ?? 'User'}</span>
                <span className="text-xs text-gray-400">{relativeTime(c.created_at)}</span>
                {c.created_by === currentUserId && (
                  <span className="ml-auto flex gap-1">
                    <button
                      onClick={() => { setEditingId(c.id); setEditBody(c.body); }}
                      className="text-xs text-gray-400 hover:text-blue-600"
                    >
                      Edit
                    </button>
                    <button
                      onClick={() => deleteMut.mutate(c.id)}
                      className="text-xs text-gray-400 hover:text-red-600"
                    >
                      Delete
                    </button>
                  </span>
                )}
              </div>
              {editingId === c.id ? (
                <div className="mt-1">
                  <textarea
                    value={editBody}
                    onChange={(e) => setEditBody(e.target.value)}
                    rows={2}
                    className="w-full border border-gray-300 rounded px-2 py-1 text-sm"
                  />
                  <div className="flex gap-2 mt-1">
                    <button
                      onClick={() => editMut.mutate({ id: c.id, text: editBody })}
                      disabled={!editBody.trim() || editMut.isPending}
                      className="text-xs px-2 py-0.5 bg-blue-600 text-white rounded disabled:opacity-50"
                    >
                      Save
                    </button>
                    <button onClick={() => setEditingId(null)} className="text-xs text-gray-500 hover:text-gray-700">
                      Cancel
                    </button>
                  </div>
                </div>
              ) : (
                <p className="text-sm text-gray-700 mt-0.5 whitespace-pre-wrap">{c.body}</p>
              )}
            </div>
          </div>
        ))}
      </div>

      <div className="flex gap-2">
        <textarea
          value={body}
          onChange={(e) => setBody(e.target.value)}
          rows={2}
          placeholder="Write a comment… (Ctrl+Enter to post)"
          className="flex-1 border border-gray-300 rounded px-2 py-1 text-sm resize-none"
          onKeyDown={(e) => {
            if (e.key === 'Enter' && (e.ctrlKey || e.metaKey) && body.trim()) {
              e.preventDefault();
              postMut.mutate(body.trim());
            }
          }}
        />
        <button
          onClick={() => body.trim() && postMut.mutate(body.trim())}
          disabled={!body.trim() || postMut.isPending}
          className="px-3 py-1 text-xs bg-green-600 text-white rounded hover:bg-green-700 disabled:opacity-50 self-end"
        >
          Post
        </button>
      </div>
    </div>
  );
}



export function TaskEditorDialog({ task, onClose }: Props) {
  const queryClient = useQueryClient();
  const user = useAuthStore((state) => state.user);
  const prefs = usePreferences();
  const isEdit = !!task;

  const [title, setTitle] = useState(task?.title ?? '');
  const [description, setDescription] = useState(task?.description ?? '');
  const [priority, setPriority] = useState<'low' | 'medium' | 'high' | 'urgent'>(task?.priority ?? 'medium');
  const [status, setStatus] = useState(task?.status ?? 'open');
  const [dueDate, setDueDate] = useState(task?.due_date?.slice(0, 10) ?? '');
  const [dueTime, setDueTime] = useState(task?.due_time ?? '');
  const [calendarId, setCalendarId] = useState(task?.calendar_id ?? user?.default_task_calendar_id ?? '');
  const [assigneeIds, setAssigneeIds] = useState(
    task?.assignee_ids ?? (task?.assigned_to ? [task.assigned_to] : []),
  );
  const [assignmentNotice, setAssignmentNotice] = useState<string | null>(null);
  const assignmentInitialized = useRef(false);
  const assignmentTouched = useRef(false);
  const [recurrenceRule, setRecurrenceRule] = useState<string | null>(task?.recurrence_rule ?? null);
  const [showRecurrence, setShowRecurrence] = useState(!!task?.recurrence_rule);
  const [error, setError] = useState<string | null>(null);
  const [conflictData, setConflictData] = useState<{
    your_changes: Record<string, unknown>;
    current_server_state: Record<string, unknown>;
  } | null>(null);
  const [showScopePrompt, setShowScopePrompt] = useState(false);
  const [scopeMode, setScopeMode] = useState<'save' | 'delete'>('save');
  const recurring = !!(task?.recurrence_rule || task?.parent_task_id);
  const pendingScopePayload = useRef<Record<string, unknown>>({});

  // Fetch calendars (always needed)
  const { data: calRes } = useQuery({
    queryKey: ['calendars'],
    queryFn: () => getApiClient().get<Calendar[]>('/api/v1/calendars'),
  });
  const calendars = calRes?.data ?? [];

  const { data: inviteesRes, isFetching: loadingInvitees, error: inviteesError } = useQuery({
    queryKey: ['event-invitees', calendarId],
    queryFn: async () => {
      const response = await getApiClient().get<Person[]>(`/api/v1/events/invitees?calendar_id=${calendarId}`);
      if (response.error) throw new Error(response.error.message);
      return response;
    },
    enabled: !!calendarId,
  });
  const invitees = inviteesRes?.data ?? [];

  useEffect(() => {
    if (!isEdit && !calendarId && calendars.length > 0) setCalendarId(user?.default_task_calendar_id ?? calendars[0].id);
  }, [calendarId, calendars, isEdit, user?.default_task_calendar_id]);

  useEffect(() => {
    if (!calendarId || !inviteesRes?.data) return;
    const selectedCalendar = calendars.find((calendar) => calendar.id === calendarId);
    if (!selectedCalendar) return;
    const eligibleIds = new Set(invitees.map((person) => person.id));
    if (isEdit || assignmentTouched.current) {
      const expandGroup = !assignmentInitialized.current && task?.assignee_group_id && task.assignee_group_id === selectedCalendar.group_id;
      setAssigneeIds((current) => {
        const selected = expandGroup ? [...eligibleIds] : current;
        if (selected.some((id) => !eligibleIds.has(id))) setAssignmentNotice('People outside the selected calendar were removed.');
        return selected.filter((id) => eligibleIds.has(id));
      });
      assignmentInitialized.current = true;
      return;
    }
    switch (selectedCalendar?.default_task_assignment ?? (selectedCalendar?.group_id ? 'all' : 'creator')) {
      case 'creator':
        setAssigneeIds(invitees.find((person) => person.user_id === user?.id)?.id
          ? [invitees.find((person) => person.user_id === user?.id)!.id]
          : []);
        break;
      case 'all':
        setAssigneeIds([...eligibleIds]);
        break;
      case 'none':
        setAssigneeIds([]);
        break;
    }
  }, [calendarId, calendars, inviteesRes, isEdit, user?.id, task?.assignee_group_id]);

  // RecurrenceEditor needs a wall-clock start datetime
  const recurrenceStartAt = dueDate
    ? `${dueDate}T${dueTime || '00:00'}`
    : new Date().toISOString().slice(0, 16);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => { if (e.key === 'Escape') onClose(); };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);

  // ── Save mutation ────────────────────────────────────────────────────────

  const saveMut = useMutation({
    mutationFn: async (extraFields: Record<string, unknown> = {}) => {
      const payload: Record<string, unknown> = {
        title,
        description: description || null,
        priority,
        due_date: dueDate || null,
        due_time: dueTime || null,
        calendar_id: calendarId,
        assignee_ids: assigneeIds,
        assignee_group_id: null,
        recurrence_rule: showRecurrence ? recurrenceRule : null,
      };

      if (isEdit) {
        Object.assign(payload, { status, version: task!.version, ...extraFields });
        const res = await getApiClient().patch<Task>(`/api/v1/tasks/${task!.id}`, payload);
        if (res.error?.code === 'CONFLICT') {
          setConflictData(res.error.details as {
            your_changes: Record<string, unknown>;
            current_server_state: Record<string, unknown>;
          });
          throw new Error('Conflict');
        }
        if (res.error) throw new Error(res.error.message);
        return res;
      } else {
        Object.assign(payload, { calendar_id: calendarId });
        const res = await getApiClient().post<Task>('/api/v1/tasks', payload);
        if (res.error) throw new Error(res.error.message);
        return res;
      }
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['tasks'] });
      onClose();
    },
    onError: (e: Error) => {
      if (e.message !== 'Conflict') setError(e.message);
    },
  });

  function handleSave() {
    setError(null);
    if (showRecurrence && recurrenceRule && !dueDate) {
      setError('A recurring task needs a due date.');
      return;
    }
    if (status === 'done' && task?.can_complete === false && task.status !== 'done') {
      setError('Only the earliest unfinished occurrence can be completed.');
      return;
    }
    if (isEdit && recurring && status !== 'done') {
      setScopeMode('save');
      pendingScopePayload.current = {};
      setShowScopePrompt(true);
    } else {
      saveMut.mutate(recurring ? { scope: 'this', occurrence_due_date: task?.occurrence_due_date ?? task?.due_date } : {});
    }
  }

  function handleScopeSelect(scope: RecurringScope) {
    setShowScopePrompt(false);
    if (scopeMode === 'delete') { deleteMut.mutate(scope); return; }
    pendingScopePayload.current = { scope, occurrence_due_date: task?.occurrence_due_date ?? task?.due_date ?? undefined };
    saveMut.mutate(pendingScopePayload.current);
  }

  function handleConflictKeepYours() {
    if (!conflictData) { setConflictData(null); return; }
    const serverVersion = (conflictData.current_server_state as { version?: number }).version;
    setConflictData(null);
    saveMut.mutate({ ...pendingScopePayload.current, version: serverVersion });
  }

  function handleConflictAcceptServer() {
    setConflictData(null);
    queryClient.invalidateQueries({ queryKey: ['tasks'] });
    onClose();
  }

  const deleteMut = useMutation({
    mutationFn: async (scope: RecurringScope = 'all') => {
      const query = new URLSearchParams({ scope, version: String(task?.version) });
      const occurrence = task?.occurrence_due_date ?? task?.due_date;
      if (occurrence) query.set('occurrence_due_date', occurrence);
      const res = await getApiClient().delete(`/api/v1/tasks/${task?.id}?${query}`);
      if (res.error) throw new Error(res.error.message);
      return res;
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['tasks'] });
      onClose();
    },
    onError: () => setError('Failed to delete task'),
  });

  return (
    <>
      {conflictData && (
        <ConflictDialog
          yourChanges={conflictData.your_changes}
          serverState={conflictData.current_server_state}
          onAcceptServer={handleConflictAcceptServer}
          onKeepYours={handleConflictKeepYours}
          onClose={() => setConflictData(null)}
        />
      )}
      {showScopePrompt && (
        <RecurringScopePrompt
          mode={scopeMode}
          onSelect={handleScopeSelect}
          onCancel={() => setShowScopePrompt(false)}
        />
      )}

      <div className="fixed inset-0 z-50 overflow-y-auto bg-black/40" onClick={onClose}>
        <div className="flex min-h-full items-start justify-center p-4">
          <div
            role="dialog"
            aria-modal="true"
            aria-labelledby="task-editor-title"
            data-notification-navigation-guard="true"
            className="bg-white rounded-xl shadow-2xl w-full max-w-xl p-6 my-8"
            onClick={(e) => e.stopPropagation()}
          >
            <h2 id="task-editor-title" className="text-lg font-semibold text-gray-800 mb-4">{isEdit ? 'Edit task' : 'New task'}</h2>

            {error && <p className="text-red-500 text-sm bg-red-50 p-2 rounded mb-3">{error}</p>}

            <div className="space-y-3">
              {/* Title */}
              <div>
                <label className="block text-sm font-medium text-gray-700 mb-1">Title *</label>
                <input
                  value={title}
                  onChange={(e) => setTitle(e.target.value)}
                  className="w-full border border-gray-300 rounded px-3 py-2 text-sm"
                  placeholder="Task title"
                />
              </div>

              {/* Calendar */}
              <div>
                <label className="block text-sm font-medium text-gray-700 mb-1">Calendar</label>
                <select
                  value={calendarId}
                  onChange={(e) => {
                    setCalendarId(e.target.value);
                  }}
                  required
                  className="w-full border border-gray-300 rounded px-3 py-2 text-sm disabled:bg-gray-50"
                >
                  {calendars.map((c) => (
                    <option key={c.id} value={c.id}>{c.name}</option>
                  ))}
                </select>
              </div>

              {/* Assignees are person profiles, whether or not they have a login. */}
              <div>
                <p className="block text-sm font-medium text-gray-700 mb-1">Assign people</p>
                <div className="max-h-36 space-y-1 overflow-y-auto rounded border border-gray-300 p-2">
                  <button type="button" disabled={loadingInvitees || !!inviteesError || !inviteesRes?.data} className="text-sm text-green-700 disabled:opacity-50" onClick={() => {
                    assignmentTouched.current = true;
                    setAssigneeIds(invitees.map((person) => person.id));
                  }}>
                    {calendars.find((calendar) => calendar.id === calendarId)?.group_id ? 'Add all current group members' : 'Add all calendar members'}
                  </button>
                  {assignmentNotice && <p role="status" className="text-sm text-amber-700">{assignmentNotice}</p>}
                  {inviteesError && <p role="alert" className="text-sm text-red-700">{inviteesError.message}</p>}
                  {loadingInvitees && <p role="status" className="text-sm text-gray-500">Loading people...</p>}
                      {invitees.length === 0 && <p className="text-sm text-gray-500">No people available for this calendar</p>}
                      {invitees.map((person) => (
                        <label key={person.id} className="flex items-center gap-2 py-1 text-sm text-gray-700">
                          <input
                            type="checkbox"
                            disabled={loadingInvitees || !!inviteesError}
                            checked={assigneeIds.includes(person.id)}
                            onChange={(event) => {
                              assignmentTouched.current = true;
                              const checked = event.target.checked;
                              setAssigneeIds((current) => checked
                                ? [...current, person.id]
                                : current.filter((id) => id !== person.id));
                            }}
                            className="rounded accent-green-600"
                          />
                          <span>{person.display_name}</span>
                        </label>
                      ))}
                </div>
              </div>

              {/* Priority + Status */}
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
                      <option value="done" disabled={task?.can_complete === false && task.status !== 'done'}>Done</option>
                      <option value="cancelled">Cancelled</option>
                    </select>
                  </div>
                )}
              </div>

              {/* Due date + time */}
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

              {/* Description */}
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

              {/* Recurrence */}
              <div className="border border-gray-200 rounded-lg p-3">
                <label className="flex items-center gap-2 cursor-pointer">
                  <input
                    type="checkbox"
                    checked={showRecurrence}
                    onChange={(e) => {
                      setShowRecurrence(e.target.checked);
                      if (!e.target.checked) setRecurrenceRule(null);
                    }}
                    className="w-4 h-4 accent-green-600"
                  />
                  <span className="text-sm font-medium text-gray-700">Repeat</span>
                </label>
                {showRecurrence && (
                  <div className="mt-3">
                    <RecurrenceEditor
                      value={recurrenceRule}
                      onChange={setRecurrenceRule}
                      startAt={recurrenceStartAt}
                      prefs={prefs}
                    />
                  </div>
                )}
              </div>
            </div>

            {/* Subtasks — edit mode only (Step 13) */}
            {isEdit && task?.id && <SubtasksSection taskId={task.id} />}

            {/* Comments — edit mode only (Step 14) */}
            {isEdit && task?.id && <CommentsSection taskId={task.id} />}

            {/* Footer */}
            <div className="flex justify-between mt-6">
              {isEdit ? (
                <button
                  onClick={() => {
                    if (recurring) { setScopeMode('delete'); setShowScopePrompt(true); }
                    else deleteMut.mutate('all');
                  }}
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
                  onClick={handleSave}
                  disabled={!title || !calendarId || saveMut.isPending || loadingInvitees || !!inviteesError || !inviteesRes?.data}
                  className="px-4 py-2 bg-green-600 text-white rounded text-sm hover:bg-green-700 disabled:opacity-50"
                >
                  {saveMut.isPending ? 'Saving…' : isEdit ? 'Save' : 'Create'}
                </button>
              </div>
            </div>
          </div>
        </div>
      </div>
    </>
  );
}
