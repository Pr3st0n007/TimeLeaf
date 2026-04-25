import type { FastifyPluginAsync } from 'fastify';
import { getDb } from '../db/index.js';

export const healthPlugin: FastifyPluginAsync = async (fastify) => {
  fastify.get('/health', async (_req, reply) => {
    let dbStatus = 'ok';
    try {
      const sql = getDb();
      await sql`SELECT 1`;
    } catch {
      dbStatus = 'error';
    }
    return reply.send({ app: 'ok', db: dbStatus });
  });
};
