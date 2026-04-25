import type { FastifyPluginAsync } from 'fastify';
import { CreateTaskSchema, UpdateTaskSchema, ErrorCodes } from '@timeleaf/shared';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './tasks.service.js';
import { AppError, ConflictError } from '@timeleaf/shared';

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
      await service.deleteTask(request.params.id, request.user.sub);
      return reply.send({ data: { message: 'Task deleted' }, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });
};
