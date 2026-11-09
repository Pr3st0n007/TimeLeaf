import type { FastifyPluginAsync } from 'fastify';
import { z } from 'zod';
import { CreatePersonSchema, UpdatePersonSchema, CreateGroupSchema, UpdateGroupSchema, AddGroupMemberSchema, PersonShareSchema, ActivatePersonSchema } from '@timeleaf/shared';
import { authenticate } from '../middleware/authenticate.js';
import * as service from './people.service.js';

const IdSchema = z.object({ id: z.string().uuid() });

export const peopleRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.addHook('preHandler', authenticate);

  fastify.get('/api/v1/people', async (request) => ({ data: await service.listPeople(request.user.sub), error: null }));
  fastify.post('/api/v1/people', async (request, reply) => {
    const body = CreatePersonSchema.parse(request.body);
    return reply.code(201).send({ data: await service.createPerson(request.user.sub, body.display_name), error: null });
  });
  fastify.patch('/api/v1/people/:id', async (request) => {
    const { id } = IdSchema.parse(request.params);
    const body = UpdatePersonSchema.parse(request.body);
    return { data: await service.renamePerson(request.user.sub, id, body.display_name), error: null };
  });
  fastify.delete('/api/v1/people/:id', async (request) => {
    const { id } = IdSchema.parse(request.params);
    return { data: await service.deletePerson(request.user.sub, id), error: null };
  });
  fastify.get('/api/v1/people/:id/shares', async (request) => {
    const { id } = IdSchema.parse(request.params);
    return { data: await service.listShares(request.user.sub, id), error: null };
  });
  fastify.put('/api/v1/people/:id/shares', async (request) => {
    const { id } = IdSchema.parse(request.params);
    const body = PersonShareSchema.parse(request.body);
    return { data: await service.setShare(request.user.sub, id, body.recipient_id, body.visibility), error: null };
  });
  fastify.get('/api/v1/people/:id/managers', async (request) => {
    const { id } = IdSchema.parse(request.params);
    return { data: await service.listManagers(request.user.sub, id), error: null };
  });
  fastify.delete('/api/v1/people/:id/managers/:managerId', async (request) => {
    const { id, managerId } = z.object({ id: z.string().uuid(), managerId: z.string().uuid() }).parse(request.params);
    return { data: await service.removeManager(request.user.sub, id, managerId), error: null };
  });
  fastify.post('/api/v1/people/:id/managers', async (request) => {
    const { id } = IdSchema.parse(request.params);
    const body = z.object({ manager_id: z.string().uuid() }).strict().parse(request.body);
    return { data: await service.addManager(request.user.sub, id, body.manager_id), error: null };
  });
  fastify.post('/api/v1/people/:id/activate', { config: { rateLimit: { max: 5, timeWindow: '15 minutes' } } }, async (request, reply) => {
    const { id } = IdSchema.parse(request.params);
    const body = ActivatePersonSchema.parse(request.body);
    return reply.code(201).send({ data: await service.activatePerson(request.user.sub, id, body.username, body.password), error: null });
  });
  fastify.post('/api/v1/people/:id/release', async (request) => {
    const { id } = IdSchema.parse(request.params);
    return { data: await service.releasePerson(request.user.sub, id), error: null };
  });
  fastify.get('/api/v1/groups', async (request) => ({ data: await service.listGroups(request.user.sub), error: null }));
  fastify.post('/api/v1/groups', async (request, reply) => {
    const body = CreateGroupSchema.parse(request.body);
    return reply.code(201).send({ data: await service.createGroup(request.user.sub, body.name), error: null });
  });
  fastify.patch('/api/v1/groups/:id', async (request) => {
    const { id } = IdSchema.parse(request.params);
    const body = UpdateGroupSchema.parse(request.body);
    return { data: await service.renameGroup(request.user.sub, id, body.name), error: null };
  });
  fastify.delete('/api/v1/groups/:id', async (request) => {
    const { id } = IdSchema.parse(request.params);
    return { data: await service.deleteGroup(request.user.sub, id), error: null };
  });
  fastify.get('/api/v1/groups/:id/members', async (request) => {
    const { id } = IdSchema.parse(request.params);
    return { data: await service.groupMembers(request.user.sub, id), error: null };
  });
  fastify.post('/api/v1/groups/:id/members', async (request, reply) => {
    const { id } = IdSchema.parse(request.params);
    const body = AddGroupMemberSchema.parse(request.body);
    return reply.code(201).send({ data: await service.addGroupMember(request.user.sub, id, body), error: null });
  });
  fastify.patch('/api/v1/groups/:id/invitation', async (request) => {
    const { id } = IdSchema.parse(request.params);
    const body = z.object({ accept: z.boolean() }).strict().parse(request.body);
    return { data: await service.respondGroup(request.user.sub, id, body.accept), error: null };
  });
  fastify.patch('/api/v1/groups/:id/members/:memberId', async (request) => {
    const { id, memberId } = z.object({ id: z.string().uuid(), memberId: z.string().uuid() }).parse(request.params);
    const body = z.object({
      role: z.enum(['admin', 'member']).optional(),
      calendar_role: z.enum(['editor', 'reader']).optional(),
    }).strict().refine((value) => Number(value.role !== undefined) + Number(value.calendar_role !== undefined) === 1).parse(request.body);
    return { data: await service.changeGroupMember(request.user.sub, id, memberId, body.role ?? null, body.calendar_role), error: null };
  });
  fastify.delete('/api/v1/groups/:id/members/:memberId', async (request) => {
    const { id, memberId } = z.object({ id: z.string().uuid(), memberId: z.string().uuid() }).parse(request.params);
    return { data: await service.changeGroupMember(request.user.sub, id, memberId, null), error: null };
  });
};