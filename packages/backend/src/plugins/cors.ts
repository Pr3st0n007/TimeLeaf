import type { FastifyPluginAsync } from 'fastify';
import cors from '@fastify/cors';
import { config } from '../config.js';

export const corsPlugin: FastifyPluginAsync = async (fastify) => {
  const origins = config.CORS_ORIGINS.split(',').map((o) => o.trim());
  await fastify.register(cors, {
    origin: origins,
    credentials: true,
    methods: ['GET', 'POST', 'PATCH', 'DELETE', 'OPTIONS'],
  });
};
