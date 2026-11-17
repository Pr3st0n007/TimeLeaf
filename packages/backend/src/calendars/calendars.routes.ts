import type { FastifyPluginAsync } from 'fastify';
import { z } from 'zod';
import { CreateCalendarSchema, UpdateCalendarSchema, InviteUserSchema, RespondToInviteSchema, ErrorCodes } from '@timeleaf/shared';
import { authenticate } from '../middleware/authenticate.js';
import { authorizeCalendarOwner } from '../middleware/authorize.js';
import * as service from './calendars.service.js';
import { listCalendarMembers } from './calendars.repo.js';
import { AppError } from '@timeleaf/shared';
import { broadcastToUser } from '../sync/sse.js';
import { notifyCalendarMembershipChange } from '../notifications/notification-activity.service.js';

async function broadcastCalendarUpdated(calendarId: string, calendar: unknown): Promise<void> {
  try {
    const members = await listCalendarMembers(calendarId);
    for (const member of members) {
      if (member.accepted_at) {
        broadcastToUser(member.user_id, { type: 'calendar_updated', payload: { calendar } });
      }
    }
  } catch {
    // broadcast failure must not crash the request
  }
}

async function broadcastMembershipChanged(calendarId: string, extraUserIds: string[] = []): Promise<void> {
  try {
    const userIds = new Set(extraUserIds);
    const members = await listCalendarMembers(calendarId);
    for (const member of members) {
      if (member.accepted_at) {
        userIds.add(member.user_id);
      }
    }
    for (const userId of userIds) {
      broadcastToUser(userId, { type: 'membership_changed', payload: { calendar_id: calendarId } });
    }
  } catch {
    // broadcast failure must not crash the request
  }
}

export const calendarsRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.addHook('preHandler', authenticate);

  fastify.get('/api/v1/calendars', async (request, reply) => {
    const data = await service.listCalendars(request.user.sub);
    return reply.send({ data, error: null });
  });

  fastify.post('/api/v1/calendars', async (request, reply) => {
    const parsed = CreateCalendarSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    try {
      const calendar = await service.createCalendar(request.user.sub, parsed.data);
      await broadcastCalendarUpdated(calendar.id, calendar);
      return reply.status(201).send({ data: calendar, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.get<{ Params: { id: string } }>('/api/v1/calendars/:id', async (request, reply) => {
    try {
      const calendar = await service.getCalendar(request.params.id, request.user.sub);
      return reply.send({ data: calendar, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.patch<{ Params: { id: string } }>('/api/v1/calendars/:id', {
    preHandler: [authorizeCalendarOwner],
  }, async (request, reply) => {
    const parsed = UpdateCalendarSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    try {
      const updated = await service.updateCalendar(request.params.id, parsed.data);
      await broadcastCalendarUpdated(updated.id, updated);
      return reply.send({ data: updated, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.delete<{ Params: { id: string } }>('/api/v1/calendars/:id', {
    preHandler: [authorizeCalendarOwner],
  }, async (request, reply) => {
    let members: Awaited<ReturnType<typeof listCalendarMembers>> = [];
    try {
      members = await listCalendarMembers(request.params.id);
      await service.deleteCalendar(request.params.id, request.user.sub);
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
    for (const member of members) {
      if (member.accepted_at) {
        await notifyCalendarMembershipChange(request.params.id, request.user.sub, member.user_id, true)
          .catch(() => undefined);
        broadcastToUser(member.user_id, { type: 'calendar_deleted', payload: { calendar_id: request.params.id } });
      }
    }
    return reply.send({ data: { message: 'Calendar deleted' }, error: null });
  });

  fastify.post<{ Params: { id: string } }>('/api/v1/calendars/:id/invites', {
    preHandler: [authorizeCalendarOwner],
  }, async (request, reply) => {
    const parsed = InviteUserSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    try {
      const member = await service.inviteUserWithNotification(request.params.id, parsed.data.username, request.user.sub, parsed.data.role ?? 'member');
      // Notify invited user via SSE
      broadcastToUser(member.user_id, { type: 'notification_created', payload: { type: 'invite', calendar_id: request.params.id } });
      return reply.status(201).send({ data: member, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  fastify.patch<{ Params: { id: string; inviteId: string } }>('/api/v1/calendars/:id/invites/:inviteId', async (request, reply) => {
    const parsed = RespondToInviteSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    try {
      const result = await service.respondToInvite(request.params.id, request.params.inviteId, request.user.sub, parsed.data.action);
      await broadcastMembershipChanged(request.params.id, [request.user.sub]);
      return reply.send({ data: result, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  // GET /api/v1/calendars/invites/pending — list pending invites for current user
  fastify.get('/api/v1/calendars/invites/pending', async (request, reply) => {
    const invites = await service.listPendingInvites(request.user.sub);
    return reply.send({ data: { items: invites }, error: null });
  });

  // GET /api/v1/calendars/:id/members
  fastify.get<{ Params: { id: string } }>('/api/v1/calendars/:id/members', async (request, reply) => {
    try {
      const result = await service.listMembers(request.params.id, request.user.sub);
      return reply.send({ data: result, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  // PATCH /api/v1/calendars/:id/members/:memberId (owner only)
  fastify.patch<{ Params: { id: string; memberId: string } }>('/api/v1/calendars/:id/members/:memberId', {
    preHandler: [authorizeCalendarOwner],
  }, async (request, reply) => {
    const UpdateRoleSchema = z.object({ role: z.enum(['owner', 'member']) });
    const parsed = UpdateRoleSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(422).send({ data: null, error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Validation failed', details: parsed.error.flatten() } });
    }
    try {
      const member = await service.updateMemberRole(request.params.id, request.params.memberId, parsed.data.role, request.user.sub);
      if (member) {
        await notifyCalendarMembershipChange(request.params.id, request.user.sub, member.user_id)
          .catch(() => undefined);
      }
      return reply.send({ data: member, error: null });
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  // DELETE /api/v1/calendars/:id/members/:memberId (owner only)
  fastify.delete<{ Params: { id: string; memberId: string } }>('/api/v1/calendars/:id/members/:memberId', {
    preHandler: [authorizeCalendarOwner],
  }, async (request, reply) => {
    try {
      const removedMember = await service.removeMember(request.params.id, request.params.memberId, request.user.sub);
      await notifyCalendarMembershipChange(request.params.id, request.user.sub, removedMember.user_id, true)
        .catch(() => undefined);
      // A route parameter is a calendar_members row id; SSE subscribers are keyed by user id.
      broadcastToUser(removedMember.user_id, { type: 'membership_changed', payload: { calendar_id: request.params.id, action: 'removed' } });
      // Notify remaining members
      const members = await listCalendarMembers(request.params.id);
      for (const member of members) {
        if (member.accepted_at && member.user_id !== removedMember.user_id) {
          broadcastToUser(member.user_id, { type: 'membership_changed', payload: { calendar_id: request.params.id, action: 'member_removed' } });
        }
      }
      return reply.status(204).send();
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });

  // DELETE /api/v1/calendars/:id/members/me
  fastify.delete<{ Params: { id: string } }>('/api/v1/calendars/:id/members/me', async (request, reply) => {
    try {
      const leavingMember = await service.leaveCalendar(request.params.id, request.user.sub);
      // Notify leaving user to refresh their membership state.
      broadcastToUser(leavingMember.user_id, { type: 'membership_changed', payload: { calendar_id: request.params.id, action: 'left' } });
      // Notify remaining accepted members.
      const members = await listCalendarMembers(request.params.id);
      for (const member of members) {
        if (member.accepted_at) {
          broadcastToUser(member.user_id, { type: 'membership_changed', payload: { calendar_id: request.params.id, action: 'member_left' } });
        }
      }
      return reply.status(204).send();
    } catch (err) {
      if (err instanceof AppError) return reply.status(err.statusCode).send({ data: null, error: { code: err.code, message: err.message } });
      throw err;
    }
  });
};
