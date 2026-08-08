import type { FastifyPluginAsync } from 'fastify';
import {
  BootstrapSetupSchema,
  ErrorCodes,
  AppError,
} from '@timeleaf/shared';
import { config } from '../config.js';
import * as service from './setup.service.js';

export const setupRoutes: FastifyPluginAsync = async (fastify) => {
  const refreshCookieOptions = {
    httpOnly: true,
    secure: config.NODE_ENV === 'production',
    sameSite: config.NODE_ENV === 'production' ? ('strict' as const) : ('lax' as const),
    path: '/',
    maxAge: config.JWT_REFRESH_EXPIRY,
  };

  fastify.get('/api/v1/setup/status', async (_request, reply) => {
    const status = await service.getSetupStatus();
    return reply.send({ data: status, error: null });
  });

  fastify.post('/api/v1/setup/bootstrap', async (request, reply) => {
    const parsed = BootstrapSetupSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({
        data: null,
        error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() },
      });
    }

    try {
      const userAgent = request.headers['user-agent'] ?? null;
      const ipAddr = request.ip ?? null;
      const { user, tokens } = await service.bootstrap({
        ...parsed.data,
        userAgent,
        ipAddr,
      });

      reply.setCookie('refresh_token', tokens.refresh_token, refreshCookieOptions);
      return reply.status(201).send({
        data: { user, access_token: tokens.access_token, expires_in: tokens.expires_in },
        error: null,
      });
    } catch (err) {
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      }
      throw err;
    }
  });
};
