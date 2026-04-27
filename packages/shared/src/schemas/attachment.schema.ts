import { z } from 'zod';

/**
 * Public-facing representation of an event attachment. The internal storage
 * path and the stored (random) filename are intentionally not exposed.
 */
export const EventAttachmentSchema = z.object({
  id: z.string().uuid(),
  event_id: z.string().uuid(),
  uploaded_by: z.string().uuid(),
  original_name: z.string().min(1).max(255),
  mime_type: z.string().min(1).max(120),
  size_bytes: z.number().int().positive(),
  checksum_sha256: z.string().length(64).nullable(),
  created_at: z.string().datetime(),
});

export type EventAttachment = z.infer<typeof EventAttachmentSchema>;

export const EventAttachmentListSchema = z.array(EventAttachmentSchema);
