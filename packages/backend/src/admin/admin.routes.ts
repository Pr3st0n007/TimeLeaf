import type { FastifyPluginAsync } from 'fastify';
import {
  AdminCreateUserSchema,
  AdminResetPasswordSchema,
  AdminRegistrationSettingsSchema,
  AppError,
  ErrorCodes,
} from '@timeleaf/shared';
import { z } from 'zod';
import { authenticate } from '../middleware/authenticate.js';
import { requireAdmin } from '../middleware/require-admin.js';
import * as service from './admin.service.js';

const UserIdParamsSchema = z.object({
  id: z.string().uuid(),
});

export const adminRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.addHook('preHandler', authenticate);
  fastify.addHook('preHandler', requireAdmin);

  fastify.get('/api/v1/admin/settings', async (_request, reply) => {
    try {
      const settings = await service.getRegistrationSettings();
      return reply.send({ data: settings, error: null });
    } catch (err) {
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      }
      throw err;
    }
  });

  fastify.patch('/api/v1/admin/settings', async (request, reply) => {
    const parsed = AdminRegistrationSettingsSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(422).send({
        data: null,
        error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() },
      });
    }

    try {
      const settings = await service.updateRegistrationSettings(request.user.sub, parsed.data.allow_self_registration);
      return reply.send({ data: settings, error: null });
    } catch (err) {
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      }
      throw err;
    }
  });

  fastify.post('/api/v1/admin/users', async (request, reply) => {
    const parsed = AdminCreateUserSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(422).send({
        data: null,
        error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() },
      });
    }

    try {
      const user = await service.createUser(parsed.data);
      return reply.status(201).send({ data: user, error: null });
    } catch (err) {
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      }
      throw err;
    }
  });

  fastify.get('/api/v1/admin/users', async (_request, reply) => {
    try {
      const users = await service.listUsers();
      return reply.send({ data: { items: users }, error: null });
    } catch (err) {
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      }
      throw err;
    }
  });

  fastify.post('/api/v1/admin/users/:id/reset-password', async (request, reply) => {
    const parsedParams = UserIdParamsSchema.safeParse(request.params);
    if (!parsedParams.success) {
      return reply.status(422).send({
        data: null,
        error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsedParams.error.flatten() },
      });
    }

    const parsedBody = AdminResetPasswordSchema.safeParse(request.body);
    if (!parsedBody.success) {
      return reply.status(422).send({
        data: null,
        error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsedBody.error.flatten() },
      });
    }

    try {
      const result = await service.resetUserPassword(parsedParams.data.id, parsedBody.data.password);
      return reply.send({ data: result, error: null });
    } catch (err) {
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      }
      throw err;
    }
  });

  fastify.delete('/api/v1/admin/users/:id', async (request, reply) => {
    const parsedParams = UserIdParamsSchema.safeParse(request.params);
    if (!parsedParams.success) {
      return reply.status(422).send({
        data: null,
        error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsedParams.error.flatten() },
      });
    }

    try {
      const result = await service.deleteUser(parsedParams.data.id);
      return reply.send({ data: result, error: null });
    } catch (err) {
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      }
      throw err;
    }
  });
};
