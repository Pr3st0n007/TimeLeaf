import { z } from 'zod';

export const NotificationSchema = z.object({
  id: z.string().uuid(),
  user_id: z.string().uuid(),
  reference_type: z.enum(['event', 'task', 'calendar']),
  reference_id: z.string().uuid(),
  type: z.enum(['reminder', 'invite', 'update']),
  channel: z.enum(['push', 'browser', 'email']),
  payload: z.record(z.unknown()).default({}),
  trigger_at: z.string().datetime(),
  sent_at: z.string().datetime().nullable(),
  read_at: z.string().datetime().nullable(),
  created_at: z.string().datetime(),
  updated_at: z.string().datetime(),
});
