import type { FastifyPluginAsync } from 'fastify';
import { CreateTaskSchema, UpdateTaskSchema, ErrorCodes } from '@timeleaf/shared';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './tasks.service.js';
import { AppError, ConflictError } from '@timeleaf/shared';
import { broadcastToUser } from '../sync/sse.js';
import { listCalendarMembers } from '../calendars/calendars.repo.js';

async function broadcastTaskUpdate(calendarId: string | null | undefined, createdBy: string, assignedTo: string | null | undefined, payload: unknown) {
  const notified = new Set<string>();
  try {
    if (calendarId) {
      const members = await listCalendarMembers(calendarId);
      for (const m of members) {
        if (m.accepted_at) {
          broadcastToUser(m.user_id, { type: 'task_updated', payload });
          notified.add(m.user_id);
        }
      }
    }
    // Also notify creator and assignee if not covered by calendar members
    if (!notified.has(createdBy)) broadcastToUser(createdBy, { type: 'task_updated', payload });
    if (assignedTo && !notified.has(assignedTo)) broadcastToUser(assignedTo, { type: 'task_updated', payload });
  } catch {
    // broadcast failure must not crash the request
  }
}

export const tasksRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.addHook('preHandler', authenticate);

  fastify.get<{ Querystring: { status?: string; assignee?: string; calendar_id?: string; due?: string } }>('/api/v1/tasks', async (request, reply) => {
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

  fastify.patch<{ Params: { id: string } }>('/api/v1/tasks/:id', async (request, reply) => {
    const parsed = UpdateTaskSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    const { version, ...rest } = parsed.data;
    try {
      const updated = await service.updateTask(request.params.id, request.user.sub, version, rest);
      void broadcastTaskUpdate(updated.calendar_id, updated.created_by, updated.assigned_to, { action: 'updated', task: updated });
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
    try {
      const deleted = await service.deleteTask(request.params.id, request.user.sub);
      if (deleted) void broadcastTaskUpdate(deleted.calendar_id, deleted.created_by, deleted.assigned_to, { action: 'deleted', task_id: request.params.id });
      return reply.send({ data: { message: 'Task deleted' }, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });
};
