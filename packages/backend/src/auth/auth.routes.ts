import type { FastifyPluginAsync, FastifyRequest } from 'fastify';
import { CreateUserSchema, LoginSchema } from '@timeleaf/shared';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './auth.service.js';
import { AppError, ErrorCodes } from '@timeleaf/shared';
import { config } from '../config.js';
import { assertSelfRegistrationAllowed } from '../setup/setup.service.js';

/**
 * Native clients (Android) cannot use httpOnly cookies; they identify
 * themselves via this header and receive the refresh token in the
 * response body instead of a Set-Cookie header.
 */
function isNativeClient(request: FastifyRequest): boolean {
  return request.headers['x-timeleaf-client'] === 'native';
}

export const authRoutes: FastifyPluginAsync = async (fastify) => {
  const refreshCookieOptions = {
    httpOnly: true,
    secure: config.NODE_ENV === 'production',
    sameSite: config.NODE_ENV === 'production' ? ('strict' as const) : ('lax' as const),
    path: '/',  // Set to '/' so the middleware can read it everywhere
    maxAge: config.JWT_REFRESH_EXPIRY,
  };

  fastify.post('/api/v1/auth/register', {
    config: {
      rateLimit: {
        max: config.NODE_ENV === 'production' ? 5 : 100,
        timeWindow: '15 minutes',
        groupId: 'auth-register',
      },
    },
  }, async (request, reply) => {
    const parsed = CreateUserSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    try {
      await assertSelfRegistrationAllowed();
      const userAgent = request.headers['user-agent'] ?? null;
      const ipAddr = request.ip ?? null;
      const { user, tokens } = await service.register({ ...parsed.data, userAgent, ipAddr });
      if (isNativeClient(request)) {
        return reply.status(201).send({ data: { user, access_token: tokens.access_token, refresh_token: tokens.refresh_token, expires_in: tokens.expires_in }, error: null });
      }
      reply.setCookie('refresh_token', tokens.refresh_token, refreshCookieOptions);
      return reply.status(201).send({ data: { user, access_token: tokens.access_token, expires_in: tokens.expires_in }, error: null });
    } catch (err) {
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      }
      throw err;
    }
  });

  fastify.post('/api/v1/auth/login', {
    config: {
      rateLimit: {
        max: config.NODE_ENV === 'production' ? 5 : 100,
        timeWindow: '15 minutes',
        groupId: 'auth-login',
      },
    },
  }, async (request, reply) => {
    const parsed = LoginSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    try {
      const userAgent = request.headers['user-agent'] ?? null;
      const ipAddr = request.ip ?? null;
      const { user, tokens } = await service.login(parsed.data.username, parsed.data.password, userAgent, ipAddr);
      if (isNativeClient(request)) {
        return reply.send({ data: { user, access_token: tokens.access_token, refresh_token: tokens.refresh_token, expires_in: tokens.expires_in }, error: null });
      }
      reply.setCookie('refresh_token', tokens.refresh_token, refreshCookieOptions);
      return reply.send({ data: { user, access_token: tokens.access_token, expires_in: tokens.expires_in }, error: null });
    } catch (err) {
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      }
      throw err;
    }
  });

  fastify.post('/api/v1/auth/refresh', {
    config: {
      rateLimit: {
        max: config.NODE_ENV === 'production' ? 10 : 100,
        timeWindow: '15 minutes',
        groupId: 'auth-refresh',
      },
    },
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
      if (isNativeClient(request)) {
        return reply.send({ data: { access_token: tokens.access_token, refresh_token: tokens.refresh_token, expires_in: tokens.expires_in }, error: null });
      }
      reply.setCookie('refresh_token', tokens.refresh_token, refreshCookieOptions);
      return reply.send({ data: { access_token: tokens.access_token, expires_in: tokens.expires_in }, error: null });
    } catch (err) {
      if (err instanceof AppError) {
        return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      }
      throw err;
    }
  });

  // No auth middleware: possession of the refresh token is the credential
  // being revoked, and users must be able to log out after their short-lived
  // access token has already expired.
  fastify.post('/api/v1/auth/logout', {
    config: {
      rateLimit: {
        max: config.NODE_ENV === 'production' ? 10 : 100,
        timeWindow: '15 minutes',
        groupId: 'auth-logout',
      },
    },
  }, async (request, reply) => {
    const rawToken = (request.cookies as Record<string, string>)?.refresh_token
      ?? (request.body as Record<string, string>)?.refresh_token;
    if (rawToken) {
      await service.logout(rawToken);
    }
    reply.clearCookie('refresh_token', { path: '/' });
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
