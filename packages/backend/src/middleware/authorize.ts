import type { FastifyRequest, FastifyReply } from 'fastify';
import { getDb } from '../db/index.js';
import { ErrorCodes } from '@timeleaf/shared';

export async function authorizeCalendarMember(
  request: FastifyRequest<{ Params: { id: string } }>,
  reply: FastifyReply,
): Promise<void> {
  const sql = getDb();
  const userId = request.user.sub;
  const calendarId = request.params.id;

  const rows = await sql<{ role: string }[]>`
    SELECT role FROM calendar_members
    WHERE calendar_id = ${calendarId} AND user_id = ${userId} AND accepted_at IS NOT NULL
  `;
  if (rows.length === 0) {
    return reply.status(403).send({ data: null, error: { code: ErrorCodes.FORBIDDEN, message: 'Not a member of this calendar' } });
  }
  (request as FastifyRequest & { calendarRole: string }).calendarRole = rows[0].role;
}

export async function authorizeCalendarOwner(
  request: FastifyRequest<{ Params: { id: string } }>,
  reply: FastifyReply,
): Promise<void> {
  const sql = getDb();
  const userId = request.user.sub;
  const calendarId = request.params.id;

  const rows = await sql<{ role: string }[]>`
    SELECT role FROM calendar_members
    WHERE calendar_id = ${calendarId}
      AND user_id = ${userId}
      AND role = 'owner'
      AND accepted_at IS NOT NULL
  `;
  if (rows.length === 0) {
    return reply.status(403).send({ data: null, error: { code: ErrorCodes.FORBIDDEN, message: 'Only calendar owner can perform this action' } });
  }
}
