'use client';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { taskOccurrenceKey, type Task } from '@timeleaf/shared';
import { useState, useRef, useEffect, useMemo, type ReactNode } from "react";
import {
  DndContext,
  DragOverlay,
  closestCorners,
  PointerSensor,
  useSensor,
  useSensors,
  useDroppable,
  type DragStartEvent,
  type DragEndEvent,
} from '@dnd-kit/core';
import {
  SortableContext,
  verticalListSortingStrategy,
  useSortable,
  arrayMove,
} from '@dnd-kit/sortable';
import { CSS } from '@dnd-kit/utilities';
import { ConflictDialog } from './ConflictDialog';
import { TaskEditorDialog } from './tasks/TaskEditorDialog';
import { TaskFilters, type TaskFiltersState } from './tasks/TaskFilters';
import { TaskListView } from './tasks/TaskListView';
import { formatDate, formatTime } from '@/lib/formatting';
import { usePreferences } from '@/lib/usePreferences';
import { useI18n } from '@/lib/useI18n';
import { useAuthStore } from '@/store/auth.store';
import { isNotificationUuid, NOTIFICATION_OPENED_EVENT } from '@/lib/notification-navigation';

const STATUS_COLUMNS = ['open', 'in_progress', 'done', 'cancelled'] as const;

const PRIORITY_CLASSES: Record<string, string> = {
  urgent: 'bg-red-100 text-red-700',
  high: 'bg-orange-100 text-orange-700',
  medium: 'bg-yellow-100 text-yellow-700',
  low: 'bg-gray-100 text-gray-600',
};

// ── Sortable task card ───────────────────────────────────────────────────────

interface SortableTaskCardProps {
  task: Task;
  onClick: () => void;
  prefs: ReturnType<typeof usePreferences>;
}

function SortableTaskCard({ task, onClick, prefs }: SortableTaskCardProps) {
  const { attributes, listeners, setNodeRef, transform, transition, isDragging } =
    useSortable({ id: taskOccurrenceKey(task) });

  const style = {
    transform: CSS.Transform.toString(transform),
    transition,
    opacity: isDragging ? 0.4 : 1,
  };

  return (
    <div
      ref={setNodeRef}
      style={style}
      {...attributes}
      {...listeners}
      className="p-3 bg-gray-50 rounded border border-gray-200 cursor-grab active:cursor-grabbing hover:bg-gray-100 touch-none"
      onClick={onClick}
    >
      <TaskCardContent task={task} prefs={prefs} />
    </div>
  );
}

function DroppableColumn({ status, children }: { status: string; children: ReactNode }) {
  const { isOver, setNodeRef } = useDroppable({ id: status });
  return (
    <div
      ref={setNodeRef}
      className={`min-h-32 rounded-lg bg-white p-4 shadow transition-colors ${
        isOver ? "ring-2 ring-green-400 ring-offset-2" : ""
      }`}
    >
      {children}
    </div>
  );
}

function TaskCardContent({ task, prefs }: { task: Task; prefs: ReturnType<typeof usePreferences> }) {
  const { tr } = useI18n();
  return (
    <>
      <p className="text-sm font-medium text-gray-800">{task.title}</p>
      {task.due_date && (
        <p className="text-xs text-gray-500 mt-1">
          {tr('task.due')} {formatDate(task.due_date, prefs)}
          {task.due_time ? ` ${formatTime(`${task.due_date.slice(0, 10)}T${task.due_time}`, prefs)}` : ''}
        </p>
      )}
      <span className={`text-xs px-2 py-0.5 rounded-full mt-1 inline-block ${PRIORITY_CLASSES[task.priority] ?? 'bg-gray-100 text-gray-600'}`}>
        {tr(`taskFilter.${task.priority}`)}
      </span>
    </>
  );
}

// ── Main board ───────────────────────────────────────────────────────────────

export function TaskBoard() {
  const queryClient = useQueryClient();
  const prefs = usePreferences();
  const { tr } = useI18n();
  const user = useAuthStore((state) => state.user);
  const [editingTask, setEditingTask] = useState<Task | null | 'new'>(null);
  const [notificationError, setNotificationError] = useState<string | null>(null);
  const [notificationContext, setNotificationContext] = useState<{ id: string; ownerUserId: string; taskId: string } | null>(null);
  const openedNotifications = useRef(new Set<string>());
  const [conflictData, setConflictData] = useState<{
    your_changes: Record<string, unknown>;
    current_server_state: Record<string, unknown>;
  } | null>(null);
  const pendingMutation = useRef<{ id: string; changes: Record<string, unknown> } | null>(null);
  const [activeTask, setActiveTask] = useState<Task | null>(null);
  const [localOrder, setLocalOrder] = useState<Record<string, string[]>>({});
  const [filters, setFilters] = useState<TaskFiltersState>({});
  const [viewMode, setViewMode] = useState<'kanban' | 'list'>(() => {
    if (typeof window !== 'undefined') {
      return (localStorage.getItem('task-view') as 'kanban' | 'list') ?? 'kanban';
    }
    return 'kanban';
  });

  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    if (params.get('notificationStatus') === 'accountMismatch') {
      setNotificationError(tr('notifications.accountMismatch'));
      window.history.replaceState(null, '', '/tasks');
      return;
    }
    const taskId = params.get('notificationTask');
    const notificationId = params.get('notificationId');
    const ownerUserId = params.get('notificationUser');
    if (!taskId || !notificationId || !ownerUserId || !user?.id) return;
    const clearTargetQuery = () => window.history.replaceState(null, '', '/tasks');
    if (ownerUserId !== user.id) {
      setNotificationError(tr('notifications.accountMismatch'));
      clearTargetQuery();
      return;
    }
    if (![taskId, notificationId, ownerUserId].every(isNotificationUuid)) {
      setNotificationError(tr('notifications.targetUnavailable'));
      clearTargetQuery();
      return;
    }
    let cancelled = false;
    (async () => {
      try {
        const response = await getApiClient().get<Task>(`/api/v1/tasks/${taskId}`);
        if (response.error || !response.data || response.data.id !== taskId) throw new Error('Task unavailable');
        if (!cancelled && useAuthStore.getState().user?.id === ownerUserId) {
          setNotificationError(null);
          setNotificationContext({ id: notificationId, ownerUserId, taskId });
          setEditingTask(response.data);
        }
      } catch {
        if (!cancelled) {
          setNotificationError(tr('notifications.targetUnavailable'));
          if (useAuthStore.getState().user?.id === ownerUserId) {
            try {
              sessionStorage.removeItem('timeleaf.pending-notification-navigation');
            } catch {
              // Ignore unavailable browser storage.
            }
          }
        }
      } finally {
        clearTargetQuery();
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [tr, user?.id]);

  useEffect(() => {
    if (!notificationContext || !editingTask || editingTask === 'new' ||
        editingTask.id !== notificationContext.taskId ||
        useAuthStore.getState().user?.id !== notificationContext.ownerUserId ||
        openedNotifications.current.has(notificationContext.id)) return;
    openedNotifications.current.add(notificationContext.id);
    window.dispatchEvent(new CustomEvent(NOTIFICATION_OPENED_EVENT, {
      detail: { notificationId: notificationContext.id, ownerUserId: notificationContext.ownerUserId },
    }));
    setNotificationContext(null);
  }, [editingTask, notificationContext]);

  const sensors = useSensors(
    useSensor(PointerSensor, { activationConstraint: { distance: 8 } }),
  );

  // Build query string from filters
  const queryParams = new URLSearchParams();
  if (filters.status) queryParams.set('status', filters.status);
  if (filters.priority) queryParams.set('priority', filters.priority);
  if (filters.calendar_id) queryParams.set('calendar_id', filters.calendar_id);
  if (filters.due === 'today') {
    const today = new Date().toISOString().slice(0, 10);
    queryParams.set('due_from', today);
    queryParams.set('due_to', today);
  } else if (filters.due === 'week') {
    const today = new Date();
    const endOfWeek = new Date(today);
    endOfWeek.setDate(today.getDate() + 7);
    queryParams.set('due_from', today.toISOString().slice(0, 10));
    queryParams.set('due_to', endOfWeek.toISOString().slice(0, 10));
  } else if (filters.due === 'overdue') {
    const yesterday = new Date();
    yesterday.setDate(yesterday.getDate() - 1);
    queryParams.set('due_to', yesterday.toISOString().slice(0, 10));
  }
  const qs = queryParams.toString();

  const { data: tasksRes } = useQuery({
    queryKey: ['tasks', filters],
    queryFn: () => getApiClient().get<Task[]>(`/api/v1/tasks${qs ? `?${qs}` : ''}`),
  });

  const allTasks = tasksRes?.data ?? [];

  // Client-side search filter — memoized to prevent infinite re-render loops
  const tasks = useMemo(() => {
    if (!filters.search) return allTasks;
    return allTasks.filter(
      (t) =>
        t.title.toLowerCase().includes(filters.search!.toLowerCase()) ||
        (t.description ?? '').toLowerCase().includes(filters.search!.toLowerCase()),
    );
  }, [allTasks, filters.search]);

  // Sync localOrder when tasks change
  useEffect(() => {
    const newOrder: Record<string, string[]> = {};
    for (const status of STATUS_COLUMNS) {
      newOrder[status] = tasks.filter((t) => t.status === status).map(taskOccurrenceKey);
    }
    setLocalOrder(newOrder);
  }, [tasks]);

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
      if (res.error) throw new Error(res.error.message);
      return res;
    },
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['tasks'] });
    },
  });

  function handleKeepYours() {
    if (!conflictData || !pendingMutation.current) { setConflictData(null); return; }
    const { id, changes } = pendingMutation.current;
    const serverVersion = (conflictData.current_server_state as { version?: number }).version;
    setConflictData(null);
    pendingMutation.current = null;
    updateMutation.mutate({ id, changes: { ...changes, version: serverVersion } });
  }

  function handleAcceptServer() {
    setConflictData(null);
    pendingMutation.current = null;
    queryClient.invalidateQueries({ queryKey: ['tasks'] });
  }

  function handleDragStart(event: DragStartEvent) {
    const found = tasks.find((t) => taskOccurrenceKey(t) === event.active.id);
    setActiveTask(found ?? null);
  }

  function handleDragEnd(event: DragEndEvent) {
    setActiveTask(null);
    const { active, over } = event;
    if (!over) return;

    const activeId = active.id as string;
    const overId = over.id as string;

    const activeTask = tasks.find((t) => taskOccurrenceKey(t) === activeId);
    if (!activeTask) return;

    // Determine target column: over might be a column id or a task id
    const targetStatus = STATUS_COLUMNS.find((s) => s === overId)
      ?? tasks.find((t) => taskOccurrenceKey(t) === overId)?.status;

    if (!targetStatus) return;

    if (targetStatus === 'done' && activeTask.can_complete === false) return;
    if (targetStatus !== activeTask.status) {
      // Cross-column move → update status via API
      updateMutation.mutate({
        id: activeTask.id,
        changes: {
          status: targetStatus,
          version: activeTask.version,
          ...(activeTask.recurrence_rule || activeTask.parent_task_id ? { scope: 'this', occurrence_due_date: activeTask.occurrence_due_date ?? activeTask.due_date } : {}),
        },
      });
    } else {
      // Same-column reorder → optimistic local reorder only (no position field on tasks)
      const columnIds = localOrder[targetStatus] ?? [];
      const oldIndex = columnIds.indexOf(activeId);
      const newIndex = columnIds.indexOf(overId);
      if (oldIndex !== -1 && newIndex !== -1 && oldIndex !== newIndex) {
        setLocalOrder((prev) => ({
          ...prev,
          [targetStatus]: arrayMove(columnIds, oldIndex, newIndex),
        }));
      }
    }
  }

  const taskMap = Object.fromEntries(tasks.map((t) => [taskOccurrenceKey(t), t]));

  function getOrderedTasks(status: string): Task[] {
    const ids = localOrder[status] ?? [];
    return ids.map((id) => taskMap[id]).filter(Boolean) as Task[];
  }

  function switchView(mode: 'kanban' | 'list') {
    setViewMode(mode);
    localStorage.setItem('task-view', mode);
  }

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
      {notificationError && <p role="alert" className="mb-3 text-sm text-amber-800">{notificationError}</p>}
      {editingTask !== null && (
        <TaskEditorDialog
          task={editingTask === 'new' ? null : editingTask}
          onClose={() => setEditingTask(null)}
        />
      )}

      {/* Filter bar */}
      <TaskFilters filters={filters} onChange={setFilters} />

      {/* View toggle + new task */}
      <div className="flex justify-between items-center mb-4">
        <div className="flex gap-1 bg-gray-100 rounded-lg p-1">
          <button
            onClick={() => switchView('kanban')}
            className={`px-3 py-1.5 rounded text-sm font-medium transition-colors ${viewMode === 'kanban' ? 'bg-white shadow text-gray-800' : 'text-gray-500 hover:text-gray-700'}`}
            title={tr('task.kanbanView')}
          >
            ⊞ {tr('task.board')}
          </button>
          <button
            onClick={() => switchView('list')}
            className={`px-3 py-1.5 rounded text-sm font-medium transition-colors ${viewMode === 'list' ? 'bg-white shadow text-gray-800' : 'text-gray-500 hover:text-gray-700'}`}
            title={tr('task.listView')}
          >
            ☰ {tr('task.list')}
          </button>
        </div>
        <button
          onClick={() => setEditingTask('new')}
          className="px-3 py-1.5 bg-green-600 text-white text-sm rounded hover:bg-green-700"
        >
          {tr('task.newTask')}
        </button>
      </div>

      {viewMode === 'list' ? (
        <TaskListView tasks={tasks} onEdit={(t) => setEditingTask(t)} />
      ) : (
        <DndContext
          sensors={sensors}
          collisionDetection={closestCorners}
          onDragStart={handleDragStart}
          onDragEnd={handleDragEnd}
        >
          <div className="grid grid-cols-4 gap-4">
            {STATUS_COLUMNS.map((status) => {
              const colTasks = getOrderedTasks(status);
              return (
                <DroppableColumn key={status} status={status}>
                  <h3 className="mb-3 flex items-center justify-between font-semibold capitalize text-gray-700">
                    {tr(`status.${status}`)}
                    <span className="text-xs font-normal text-gray-400">{colTasks.length}</span>
                  </h3>
                  <SortableContext items={colTasks.map(taskOccurrenceKey)} strategy={verticalListSortingStrategy}>
                    <div className="space-y-2">
                      {colTasks.map((task) => (
                        <SortableTaskCard
                          key={taskOccurrenceKey(task)}
                          task={task}
                          prefs={prefs}
                          onClick={() => setEditingTask(task)}
                        />
                      ))}
                    </div>
                  </SortableContext>
                </DroppableColumn>
              );
            })}
          </div>
          <DragOverlay>
            {activeTask && (
              <div className="p-3 bg-white rounded border border-gray-300 shadow-lg w-52 cursor-grabbing">
                <TaskCardContent task={activeTask} prefs={prefs} />
              </div>
            )}
          </DragOverlay>
        </DndContext>
      )}
    </>
  );
}
