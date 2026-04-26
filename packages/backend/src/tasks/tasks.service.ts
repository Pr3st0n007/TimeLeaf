import { AppError, ErrorCodes, ConflictError } from '@timeleaf/shared';
import * as repo from './tasks.repo.js';
import { findMemberByCalendarAndUser } from '../calendars/calendars.repo.js';

export async function listTasks(userId: string, query: {
  status?: string;
  assignee?: string;
  calendar_id?: string;
  due?: string;
}) {
  return repo.listTasks({
    userId,
    status: query.status,
    assignee: query.assignee,
    calendarId: query.calendar_id,
    due: query.due,
  });
}

export async function getTask(id: string, userId: string) {
  const task = await repo.findTaskById(id);
  if (!task) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Task not found', 404);
  if (task.calendar_id) {
    const member = await findMemberByCalendarAndUser(task.calendar_id, userId);
    if (!member || !member.accepted_at) {
      if (task.created_by !== userId && task.assigned_to !== userId) {
        throw new AppError(ErrorCodes.FORBIDDEN, 'Access denied', 403);
      }
    }
  } else if (task.created_by !== userId && task.assigned_to !== userId) {
    throw new AppError(ErrorCodes.FORBIDDEN, 'Access denied', 403);
  }
  return task;
}

export async function createTask(userId: string, params: {
  calendar_id?: string | null;
  assigned_to?: string | null;
  title: string;
  description?: string | null;
  priority?: string;
  due_date?: string | null;
  due_time?: string | null;
  linked_event_id?: string | null;
}) {
  if (params.calendar_id) {
    const member = await findMemberByCalendarAndUser(params.calendar_id, userId);
    if (!member || !member.accepted_at) throw new AppError(ErrorCodes.FORBIDDEN, 'Not a member of this calendar', 403);
  }
  return repo.createTask({ ...params, created_by: userId });
}

export async function updateTask(id: string, userId: string, version: number, params: Record<string, unknown>) {
  const existing = await repo.findTaskById(id);
  if (!existing) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Task not found', 404);

  // Authorization check — same logic as getTask
  if (existing.calendar_id) {
    const member = await findMemberByCalendarAndUser(existing.calendar_id, userId);
    if (!member || !member.accepted_at) {
      if (existing.created_by !== userId && existing.assigned_to !== userId) {
        throw new AppError(ErrorCodes.FORBIDDEN, 'Access denied', 403);
      }
    }
  } else if (existing.created_by !== userId && existing.assigned_to !== userId) {
    throw new AppError(ErrorCodes.FORBIDDEN, 'Access denied', 403);
  }

  const updateParams: Parameters<typeof repo.updateTaskWithVersionCheck>[2] = {};
  if (params.assigned_to !== undefined) updateParams.assigned_to = params.assigned_to as string | null;
  if (params.title !== undefined) updateParams.title = params.title as string;
  if (params.description !== undefined) updateParams.description = params.description as string | null;
  if (params.priority !== undefined) updateParams.priority = params.priority as string;
  if (params.due_date !== undefined) updateParams.due_date = params.due_date as string | null;
  if (params.due_time !== undefined) updateParams.due_time = params.due_time as string | null;
  if (params.status !== undefined) updateParams.status = params.status as string;
  if (params.linked_event_id !== undefined) updateParams.linked_event_id = params.linked_event_id as string | null;

  const updated = await repo.updateTaskWithVersionCheck(id, version, updateParams);
  if (!updated) {
    const current = await repo.findTaskById(id);
    throw new ConflictError('Version conflict', {
      your_changes: params,
      current_server_state: current as unknown as Record<string, unknown>,
    });
  }
  return updated;
}

export async function deleteTask(id: string, userId: string) {
  const task = await repo.findTaskById(id);
  if (!task) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Task not found', 404);
  if (task.created_by !== userId) {
    if (task.calendar_id) {
      const member = await findMemberByCalendarAndUser(task.calendar_id, userId);
      if (!member || member.role !== 'owner') throw new AppError(ErrorCodes.FORBIDDEN, 'Access denied', 403);
    } else {
      throw new AppError(ErrorCodes.FORBIDDEN, 'Access denied', 403);
    }
  }
  await repo.softDeleteTask(id);
  return task;
}
