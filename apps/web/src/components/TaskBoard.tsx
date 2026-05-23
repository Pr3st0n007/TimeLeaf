'use client';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import type { Task } from '@timeleaf/shared';
import { useState, useRef } from 'react';
import { ConflictDialog } from './ConflictDialog';
import { TaskEditorDialog } from './tasks/TaskEditorDialog';
import { formatDate, formatTime } from '@/lib/formatting';
import { usePreferences } from '@/lib/usePreferences';

const STATUS_COLUMNS = ['open', 'in_progress', 'done', 'cancelled'] as const;

export function TaskBoard() {
  const queryClient = useQueryClient();
  const prefs = usePreferences();
  const [editingTask, setEditingTask] = useState<Task | null | 'new'>(null);
  const [conflictData, setConflictData] = useState<{
    your_changes: Record<string, unknown>;
    current_server_state: Record<string, unknown>;
  } | null>(null);
  // Keep a reference to the pending mutation so we can retry it on conflict resolution
  const pendingMutation = useRef<{ id: string; changes: Record<string, unknown> } | null>(null);

  const { data: tasksRes } = useQuery({
    queryKey: ['tasks'],
    queryFn: () => getApiClient().get<Task[]>('/api/v1/tasks'),
  });

  const tasks = tasksRes?.data ?? [];

  const updateMutation = useMutation({
    mutationFn: async ({ id, changes }: { id: string; changes: Record<string, unknown> }) => {
      const res = await getApiClient().patch<Task>(`/api/v1/tasks/${id}`, changes);
      if (res.error?.code === 'CONFLICT') {
        pendingMutation.current = { id, changes };
        setConflictData(res.error.details as {
          your_changes: Record<string, unknown>;
          current_server_state: Record<string, unknown>;
        });
        throw new Error('Conflict');
      }
      return res;
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['tasks'] });
    },
  });

  function handleKeepYours() {
    if (!conflictData || !pendingMutation.current) {
      setConflictData(null);
      return;
    }
    const { id, changes } = pendingMutation.current;
    const serverVersion = (conflictData.current_server_state as { version?: number }).version;
    setConflictData(null);
    pendingMutation.current = null;
    // Re-submit with the server's current version so optimistic lock succeeds
    updateMutation.mutate({ id, changes: { ...changes, version: serverVersion } });
  }

  function handleAcceptServer() {
    setConflictData(null);
    pendingMutation.current = null;
    queryClient.invalidateQueries({ queryKey: ['tasks'] });
  }

  const tasksByStatus = STATUS_COLUMNS.reduce((acc, status) => {
    acc[status] = tasks.filter((t) => t.status === status);
    return acc;
  }, {} as Record<string, Task[]>);

  return (
    <>
      {conflictData && (
        <ConflictDialog
          yourChanges={conflictData.your_changes}
          serverState={conflictData.current_server_state}
          onAcceptServer={handleAcceptServer}
          onKeepYours={handleKeepYours}
          onClose={() => { setConflictData(null); pendingMutation.current = null; }}
        />
      )}
      {editingTask !== null && (
        <TaskEditorDialog
          task={editingTask === 'new' ? null : editingTask}
          onClose={() => setEditingTask(null)}
        />
      )}
      <div className="grid grid-cols-4 gap-4">
        {STATUS_COLUMNS.map((status) => (
          <div key={status} className="bg-white rounded-lg shadow p-4">
            <h3 className="font-semibold text-gray-700 mb-3 capitalize flex justify-between items-center">
              {status.replace('_', ' ')}
              {status === 'open' && (
                <button
                  onClick={() => setEditingTask('new')}
                  className="text-green-600 hover:text-green-800 text-sm font-normal"
                  title="New task"
                >+</button>
              )}
            </h3>
            <div className="space-y-2">
              {tasksByStatus[status]?.map((task) => (
                <div
                  key={task.id}
                  className="p-3 bg-gray-50 rounded border border-gray-200 cursor-pointer hover:bg-gray-100"
                  onClick={() => setEditingTask(task)}
                >
                  <p className="text-sm font-medium text-gray-800">{task.title}</p>
                  {task.due_date && (
                    <p className="text-xs text-gray-500 mt-1">
                      Due: {formatDate(task.due_date, prefs)}
                      {task.due_time ? ` ${formatTime(`${task.due_date}T${task.due_time}`, prefs)}` : ''}
                    </p>
                  )}
                  <span className={`text-xs px-2 py-0.5 rounded-full mt-1 inline-block ${
                    task.priority === 'urgent' ? 'bg-red-100 text-red-700' :
                    task.priority === 'high' ? 'bg-orange-100 text-orange-700' :
                    task.priority === 'medium' ? 'bg-yellow-100 text-yellow-700' :
                    'bg-gray-100 text-gray-600'
                  }`}>{task.priority}</span>
                </div>
              ))}
            </div>
          </div>
        ))}
      </div>
    </>
  );
}