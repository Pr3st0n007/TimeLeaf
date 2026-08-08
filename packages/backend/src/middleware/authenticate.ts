import type { FastifyRequest, FastifyReply } from 'fastify';
import jwt from 'jsonwebtoken';
import { config } from '../config.js';
import { AppError, ErrorCodes } from '@timeleaf/shared';

export interface JwtPayload {
  sub: string;
  username: string;
  iat: number;
  exp: number;
}

declare module 'fastify' {
  interface FastifyRequest {
    user: JwtPayload;
  }
}

export async function authenticate(request: FastifyRequest, reply: FastifyReply): Promise<void> {
  try {
    const authHeader = request.headers.authorization;
    const raw = authHeader?.startsWith('Bearer ') ? authHeader.slice(7) : null;
    if (!raw) {
      throw new AppError(ErrorCodes.UNAUTHORIZED, 'Missing authorization token', 401);
    }
    const payload = jwt.verify(raw, config.JWT_PUBLIC_KEY, { algorithms: ['RS256'] }) as JwtPayload;
    request.user = payload;
  } catch (err) {
    if (err instanceof AppError) {
      return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
    }
    return reply.status(401).send({ data: null, error: { code: ErrorCodes.UNAUTHORIZED, message: 'Invalid or expired token' } });
  }
}

/**
 * Authenticate for SSE connections, which may pass the token as a query parameter
 * because EventSource does not support custom headers in browsers.
 */
export async function authenticateSse(request: FastifyRequest, reply: FastifyReply): Promise<void> {
  try {
    const authHeader = request.headers.authorization;
    const tokenParam = (request.query as Record<string, string>)?.token;
    const raw = authHeader?.startsWith('Bearer ') ? authHeader.slice(7) : (tokenParam ?? null);
    if (!raw) {
      throw new AppError(ErrorCodes.UNAUTHORIZED, 'Missing authorization token', 401);
    }
    const payload = jwt.verify(raw, config.JWT_PUBLIC_KEY, { algorithms: ['RS256'] }) as JwtPayload;
    request.user = payload;
  } catch (err) {
    if (err instanceof AppError) {
      return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
    }
    return reply.status(401).send({ data: null, error: { code: ErrorCodes.UNAUTHORIZED, message: 'Invalid or expired token' } });
  }
}
