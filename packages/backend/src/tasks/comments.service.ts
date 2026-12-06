import { AppError, ErrorCodes } from '@timeleaf/shared';
import * as repo from './comments.repo.js';
import { getTask } from './tasks.service.js';

export async function listComments(
  taskId: string,
  userId: string,
  limit: number,
  offset: number,
) {
  await getTask(taskId, userId); // auth check
  return repo.listComments(taskId, limit, offset);
}

export async function createComment(
  taskId: string,
  userId: string,
  body: string,
  clientRequestId?: string,
) {
  await getTask(taskId, userId); // auth check
  const { comment } = await repo.createComment({
    task_id: taskId,
    created_by: userId,
    body,
    client_request_id: clientRequestId,
  });
  return comment;
}

export async function updateComment(
  taskId: string,
  commentId: string,
  userId: string,
  body: string,
) {
  await getTask(taskId, userId); // auth check
  const updated = await repo.updateComment(commentId, taskId, userId, body);
  if (!updated) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Comment not found or not owned by you', 404);
  return updated;
}

export async function deleteComment(taskId: string, commentId: string, userId: string) {
  await getTask(taskId, userId); // auth check
  const deleted = await repo.deleteComment(commentId, taskId, userId);
  if (!deleted) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Comment not found or not owned by you', 404);
}
