import type { FastifyPluginAsync } from 'fastify';
import {
  CreateTaskSchema,
  UpdateTaskSchema,
  DeleteTaskQuerySchema,
  CreateSubtaskSchema,
  UpdateSubtaskSchema,
  CreateTaskCommentSchema,
  UpdateTaskCommentSchema,
  ErrorCodes,
} from '@timeleaf/shared';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './tasks.service.js';
import * as subtasksService from './subtasks.service.js';
import * as commentsService from './comments.service.js';
import { AppError, ConflictError } from '@timeleaf/shared';
import { broadcastToUser } from '../sync/sse.js';
import { listCalendarMembers } from '../calendars/calendars.repo.js';
import { notifyTaskAssignmentChanges } from '../notifications/notification-activity.service.js';

async function broadcastTaskUpdate(calendarId: string | null | undefined, createdBy: string, assignedTo: string | null | undefined, payload: unknown) {
  try {
    if (calendarId) {
      const members = await listCalendarMembers(calendarId);
      for (const m of members) {
        if (m.accepted_at) {
          broadcastToUser(m.user_id, { type: 'task_updated', payload });
        }
      }
    } else {
      broadcastToUser(createdBy, { type: 'task_updated', payload });
      if (assignedTo && assignedTo !== createdBy) broadcastToUser(assignedTo, { type: 'task_updated', payload });
    }
  } catch {
    // broadcast failure must not crash the request
  }
}

export const tasksRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.addHook('preHandler', authenticate);

  fastify.get<{
    Querystring: {
      status?: string;
      assignee?: string;
      calendar_id?: string;
      due?: string;
      due_from?: string;
      due_to?: string;
    };
  }>('/api/v1/tasks', async (request, reply) => {
    const tasks = await service.listTasks(request.user.sub, request.query);
    return reply.send({ data: tasks, error: null });
  });

  fastify.post('/api/v1/tasks', async (request, reply) => {
    const parsed = CreateTaskSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    try {
      const task = await service.createTask(request.user.sub, parsed.data);
      await notifyTaskAssignmentChanges(task, request.user.sub).catch(() => undefined);
      void broadcastTaskUpdate(task.calendar_id, task.created_by, task.assigned_to, { action: 'created', task });
      return reply.status(201).send({ data: task, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.get<{ Params: { id: string } }>('/api/v1/tasks/:id', async (request, reply) => {
    try {
      const task = await service.getTask(request.params.id, request.user.sub);
      return reply.send({ data: task, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.patch<{ Params: { id: string }; Querystring: { occurrence_due_date?: string } }>('/api/v1/tasks/:id', async (request, reply) => {
    const parsed = UpdateTaskSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    const query = DeleteTaskQuerySchema.pick({ occurrence_due_date: true }).safeParse(request.query);
    if (!query.success) return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Invalid occurrence date' } });
    const { version, scope, occurrence_due_date, ...rest } = parsed.data;
    try {
      const before = await service.getTask(request.params.id, request.user.sub).catch(() => null);
      const updated = await service.updateTask(
        request.params.id,
        request.user.sub,
        version,
        rest,
        scope ?? 'all',
        occurrence_due_date ?? query.data.occurrence_due_date,
      );
      if (before) {
        await notifyTaskAssignmentChanges(updated, request.user.sub, before.assignee_ids).catch(() => undefined);
      }
      void broadcastTaskUpdate(updated.calendar_id, updated.created_by, updated.assigned_to, { action: updated.recurrence_series_id ? 'invalidate' : 'updated', task: updated });
      if (updated.next_task && !updated.recurrence_series_id) {
        const next = updated.next_task;
        void broadcastTaskUpdate(next.calendar_id, next.created_by, next.assigned_to, { action: 'created', task: next });
      }
      return reply.send({ data: updated, error: null });
    } catch (err) {
      if (err instanceof ConflictError) {
        return reply.status(409).send({ data: null, error: { code: ErrorCodes.CONFLICT, message: err.message, details: err.conflictDetails } });
      }
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.delete<{ Params: { id: string } }>('/api/v1/tasks/:id', async (request, reply) => {
    const parsed = DeleteTaskQuerySchema.safeParse(request.query);
    if (!parsed.success) return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Invalid delete scope or occurrence' } });
    try {
      const deleted = await service.deleteTask(request.params.id, request.user.sub, parsed.data.scope, parsed.data.occurrence_due_date, parsed.data.version);
      if (deleted) void broadcastTaskUpdate(deleted.calendar_id, deleted.created_by, deleted.assigned_to, { action: deleted.recurrence_series_id || deleted.recurrence_rule || deleted.parent_task_id ? 'invalidate' : 'deleted', task_id: request.params.id });
      return reply.send({ data: { message: 'Task deleted' }, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  // ── Subtask routes ─────────────────────────────────────────────────────────

  fastify.get<{ Params: { id: string } }>('/api/v1/tasks/:id/subtasks', async (request, reply) => {
    try {
      const subtasks = await subtasksService.listSubtasks(request.params.id, request.user.sub);
      return reply.send({ data: subtasks, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.post<{ Params: { id: string } }>('/api/v1/tasks/:id/subtasks', async (request, reply) => {
    const parsed = CreateSubtaskSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    try {
      const subtask = await subtasksService.createSubtask(request.params.id, request.user.sub, parsed.data);
      return reply.status(201).send({ data: subtask, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.patch<{ Params: { id: string; subId: string } }>('/api/v1/tasks/:id/subtasks/:subId', async (request, reply) => {
    const parsed = UpdateSubtaskSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    try {
      const updated = await subtasksService.updateSubtask(request.params.id, request.params.subId, request.user.sub, parsed.data);
      return reply.send({ data: updated, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.delete<{ Params: { id: string; subId: string } }>('/api/v1/tasks/:id/subtasks/:subId', async (request, reply) => {
    try {
      await subtasksService.deleteSubtask(request.params.id, request.params.subId, request.user.sub);
      return reply.send({ data: { message: 'Subtask deleted' }, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  // ── Comment routes ─────────────────────────────────────────────────────────

  fastify.get<{ Params: { id: string }; Querystring: { limit?: string; offset?: string } }>('/api/v1/tasks/:id/comments', async (request, reply) => {
    const limit = Math.min(Math.max(1, parseInt(request.query.limit ?? '20', 10)), 100);
    const offset = Math.max(0, parseInt(request.query.offset ?? '0', 10));
    try {
      const result = await commentsService.listComments(request.params.id, request.user.sub, limit, offset);
      return reply.send({ data: result, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.post<{ Params: { id: string } }>('/api/v1/tasks/:id/comments', async (request, reply) => {
    const parsed = CreateTaskCommentSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    try {
      const comment = await commentsService.createComment(
        request.params.id,
        request.user.sub,
        parsed.data.body,
        parsed.data.client_request_id,
      );
      return reply.status(201).send({ data: comment, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.patch<{ Params: { id: string; commentId: string } }>('/api/v1/tasks/:id/comments/:commentId', async (request, reply) => {
    const parsed = UpdateTaskCommentSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    try {
      const updated = await commentsService.updateComment(request.params.id, request.params.commentId, request.user.sub, parsed.data.body);
      return reply.send({ data: updated, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.delete<{ Params: { id: string; commentId: string } }>('/api/v1/tasks/:id/comments/:commentId', async (request, reply) => {
    try {
      await commentsService.deleteComment(request.params.id, request.params.commentId, request.user.sub);
      return reply.send({ data: { message: 'Comment deleted' }, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });
};
