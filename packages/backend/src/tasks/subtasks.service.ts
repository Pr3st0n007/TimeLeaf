import { AppError, ErrorCodes } from '@timeleaf/shared';
import * as repo from './subtasks.repo.js';
import { getTask } from './tasks.service.js';

export async function listSubtasks(taskId: string, userId: string) {
  await getTask(taskId, userId); // auth check
  return repo.listSubtasks(taskId);
}

export async function createSubtask(
  taskId: string,
  userId: string,
  params: { title: string; position?: number },
) {
  await getTask(taskId, userId); // auth check
  return repo.createSubtask({ task_id: taskId, created_by: userId, ...params });
}

export async function updateSubtask(
  taskId: string,
  subId: string,
  userId: string,
  params: { title?: string; is_done?: boolean; position?: number },
) {
  await getTask(taskId, userId); // auth check
  const updated = await repo.updateSubtask(subId, taskId, params);
  if (!updated) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Subtask not found', 404);
  return updated;
}

export async function deleteSubtask(taskId: string, subId: string, userId: string) {
  await getTask(taskId, userId); // auth check
  const deleted = await repo.deleteSubtask(subId, taskId);
  if (!deleted) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Subtask not found', 404);
}
