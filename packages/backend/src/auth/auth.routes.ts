import type { FastifyPluginAsync } from 'fastify';
import rateLimit from '@fastify/rate-limit';
import { CreateUserSchema, LoginSchema } from '@timeleaf/shared';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './auth.service.js';
import { AppError, ErrorCodes } from '@timeleaf/shared';
import { config } from '../config.js';

export const authRoutes: FastifyPluginAsync = async (fastify) => {
  if (config.NODE_ENV !== 'development') {
    await fastify.register(rateLimit, {
      max: 5,
      timeWindow: '15 minutes',
      keyGenerator: (req) => req.ip,
    });
  }

  fastify.post('/api/v1/auth/register', async (request, reply) => {
    const parsed = CreateUserSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    try {
      const { user, tokens } = await service.register(parsed.data);
      reply.setCookie('refresh_token', tokens.refresh_token, {
        httpOnly: true, secure: true, sameSite: 'strict', path: '/api/v1/auth',
        maxAge: config.JWT_REFRESH_EXPIRY,
      });
      return reply.status(201).send({ data: { user, access_token: tokens.access_token, expires_in: tokens.expires_in }, error: null });
    } catch (err) {
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      }
      throw err;
    }
  });

  fastify.post('/api/v1/auth/login', async (request, reply) => {
    const parsed = LoginSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    try {
      const userAgent = request.headers['user-agent'] ?? null;
      const ipAddr = request.ip ?? null;
      const { user, tokens } = await service.login(parsed.data.email, parsed.data.password, userAgent, ipAddr);
      reply.setCookie('refresh_token', tokens.refresh_token, {
        httpOnly: true, secure: true, sameSite: 'strict', path: '/api/v1/auth',
        maxAge: config.JWT_REFRESH_EXPIRY,
      });
      return reply.send({ data: { user, access_token: tokens.access_token, expires_in: tokens.expires_in }, error: null });
    } catch (err) {
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      }
      throw err;
    }
  });

  fastify.post('/api/v1/auth/refresh', {
    config: { rateLimit: { max: 10, timeWindow: '15 minutes' } },
  }, async (request, reply) => {
    const rawToken = (request.cookies as Record<string, string>)?.refresh_token
      ?? (request.body as Record<string, string>)?.refresh_token;
    if (!rawToken) {
      return reply.status(401).send({ data: null, error: { code: ErrorCodes.UNAUTHORIZED, message: 'No refresh token' } });
    }
    try {
      const userAgent = request.headers['user-agent'] ?? null;
      const ipAddr = request.ip ?? null;
      const tokens = await service.refresh(rawToken, userAgent, ipAddr);
      reply.setCookie('refresh_token', tokens.refresh_token, {
        httpOnly: true, secure: true, sameSite: 'strict', path: '/api/v1/auth',
        maxAge: config.JWT_REFRESH_EXPIRY,
      });
      return reply.send({ data: { access_token: tokens.access_token, expires_in: tokens.expires_in }, error: null });
    } catch (err) {
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      }
      throw err;
    }
  });

  fastify.post('/api/v1/auth/logout', { preHandler: [authenticate] }, async (request, reply) => {
    const rawToken = (request.cookies as Record<string, string>)?.refresh_token
      ?? (request.body as Record<string, string>)?.refresh_token;
    if (rawToken) {
      await service.logout(rawToken);
    }
    reply.clearCookie('refresh_token', { path: '/api/v1/auth' });
    return reply.send({ data: { message: 'Logged out' }, error: null });
  });

  fastify.get('/api/v1/auth/me', { preHandler: [authenticate] }, async (request, reply) => {
    const { findUserById } = await import('./auth.repo.js');
    const user = await findUserById(request.user.sub);
    if (!user) {
      return reply.status(404).send({ data: null, error: { code: ErrorCodes.RESOURCE_NOT_FOUND, message: 'User not found' } });
    }
    const { password_hash: _, ...safeUser } = user;
    return reply.send({ data: safeUser, error: null });
  });
};
