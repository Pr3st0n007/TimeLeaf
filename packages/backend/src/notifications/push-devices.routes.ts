import type { FastifyPluginAsync } from 'fastify';
import { authenticate } from '../middleware/authenticate.js';
import { PushDeviceUpsertSchema, ErrorCodes } from '@timeleaf/shared';
import * as repo from './push-devices.repo.js';
import type { DbPushDevice } from './push-devices.repo.js';

function serialize(d: DbPushDevice) {
  return {
    id: d.id,
    endpoint: d.endpoint,
    instanceId: d.instance_id,
    createdAt: d.created_at.toISOString(),
    lastSeenAt: d.last_seen_at.toISOString(),
  };
}

export const pushDevicesRoutes: FastifyPluginAsync = async (fastify) => {
  fastify.addHook('preHandler', authenticate);

  fastify.put('/api/v1/devices/push', async (request, reply) => {
    const parsed = PushDeviceUpsertSchema.safeParse(request.body);
    if (!parsed.success) {
      return reply.status(400).send({
        data: null,
        error: {
          code: ErrorCodes.VALIDATION_ERROR,
          message: 'Invalid push device payload',
          details: parsed.error.flatten(),
        },
      });
    }

    const device = await repo.upsertPushDevice({
      userId: request.user.sub,
      endpoint: parsed.data.endpoint,
      instanceId: parsed.data.instanceId,
    });
    return reply.status(200).send({ data: serialize(device), error: null });
  });

  fastify.delete<{ Params: { instanceId: string } }>(
    '/api/v1/devices/push/:instanceId',
    async (request, reply) => {
      const { instanceId } = request.params;
      if (!instanceId || instanceId.length > 200) {
        return reply.status(400).send({
          data: null,
          error: { code: ErrorCodes.VALIDATION_ERROR, message: 'Invalid instanceId' },
        });
      }
      await repo.deletePushDeviceByInstance(request.user.sub, instanceId);
      // 204 even if device was not present — idempotent unregister.
      return reply.status(204).send();
    },
  );
};
