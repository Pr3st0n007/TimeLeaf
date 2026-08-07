import type { FastifyReply, FastifyRequest } from 'fastify';
import { AppError, ErrorCodes } from '@timeleaf/shared';
import { isUserAdmin } from '../setup/setup.repo.js';

export async function requireAdmin(request: FastifyRequest, reply: FastifyReply): Promise<void> {
  const admin = await isUserAdmin(request.user.sub);
  if (!admin) {
    const err = new AppError(ErrorCodes.FORBIDDEN, 'Admin access required', 403);
    return reply.status(err.statusCode).send({
      data: null,
      error: { code: err.code, message: err.message },
    });
  }
}
