import type { FastifyRequest, FastifyReply } from 'fastify';
import { findMemberByCalendarAndUser } from '../calendars/calendars.repo.js';
import { ErrorCodes } from '@timeleaf/shared';

export async function authorizeCalendarMember(
  request: FastifyRequest<{ Params: { id: string } }>,
  reply: FastifyReply,
): Promise<void> {
  const userId = request.user.sub;
  const calendarId = request.params.id;

  const member = await findMemberByCalendarAndUser(calendarId, userId);
  if (!member?.accepted_at) {
    return reply.status(403).send({ data: null, error: { code: ErrorCodes.FORBIDDEN, message: 'Not a member of this calendar' } });
  }
  (request as FastifyRequest & { calendarRole: string }).calendarRole = member.role;
}

export async function authorizeCalendarOwner(
  request: FastifyRequest<{ Params: { id: string } }>,
  reply: FastifyReply,
): Promise<void> {
  const userId = request.user.sub;
  const calendarId = request.params.id;

  const member = await findMemberByCalendarAndUser(calendarId, userId);
  if (!member?.accepted_at || member.role !== 'owner') {
    return reply.status(403).send({ data: null, error: { code: ErrorCodes.FORBIDDEN, message: 'Only calendar owner can perform this action' } });
  }
}
