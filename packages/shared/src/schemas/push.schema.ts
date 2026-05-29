import { z } from 'zod';

/**
 * Body schema for upserting a push device registration.
 * Used by Android (UnifiedPush / ntfy distributor) and other clients.
 */
export const PushDeviceUpsertSchema = z.object({
  endpoint: z.string().url().max(2048),
  instanceId: z.string().min(1).max(200),
});

export type PushDeviceUpsert = z.infer<typeof PushDeviceUpsertSchema>;

/**
 * Response shape for a registered push device.
 */
export const PushDeviceSchema = z.object({
  id: z.string().uuid(),
  endpoint: z.string().url(),
  instanceId: z.string(),
  createdAt: z.string().datetime(),
  lastSeenAt: z.string().datetime(),
});

export type PushDevice = z.infer<typeof PushDeviceSchema>;
