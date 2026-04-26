import type { FastifyInstance } from 'fastify';
import cors from '@fastify/cors';
import { config } from '../config.js';

export async function configureCors(fastify: FastifyInstance) {
  const allowedOrigins = config.CORS_ORIGINS.split(',').map((origin) => origin.trim());

  function resolveAllowedOrigin(originHeader?: string): string | null {
    if (!originHeader) {
      return null;
    }

    if (config.NODE_ENV === 'development') {
      return originHeader;
    }

    return allowedOrigins.includes(originHeader) ? originHeader : null;
  }

  // In development, reflect any incoming Origin so that different local ports
  // (e.g. devcontainer port-forwarding, changed Next.js port) never block auth
  // flows. In production we enforce the explicit allow-list.
  const origin =
    config.NODE_ENV === 'development'
      ? true
      : allowedOrigins;

  await fastify.register(cors, {
    origin,
    credentials: true,
    methods: ['GET', 'POST', 'PATCH', 'DELETE', 'OPTIONS'],
  });

  // Streaming responses (SSE) can bypass onSend in some code paths, so set
  // allowed origin headers as early as possible.
  fastify.addHook('onRequest', async (request, reply) => {
    const allowedOrigin = resolveAllowedOrigin(request.headers.origin);
    if (allowedOrigin) {
      reply.header('access-control-allow-origin', allowedOrigin);
      reply.header('access-control-allow-credentials', 'true');
      reply.header('vary', 'Origin');
    }
  });

  // Global hook to ensure CORS headers are set on ALL responses, including errors
  fastify.addHook('onSend', async (request, reply) => {
    const allowedOrigin = resolveAllowedOrigin(request.headers.origin);
    if (allowedOrigin) {
      reply.header('access-control-allow-origin', allowedOrigin);
      reply.header('access-control-allow-credentials', 'true');
    }
  });
}
