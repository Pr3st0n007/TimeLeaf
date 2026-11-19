import { z } from 'zod';

export const NotificationCategorySchema = z.enum([
  'new_event',
  'event_update',
  'calendar_invite',
  'reminder',
  'task_assignment',
  'event_activity',
  'calendar_membership',
]);

export const NotificationPushPreferencesSchema = z.object({
  new_event: z.boolean(),
  event_update: z.boolean(),
  calendar_invite: z.boolean(),
  reminder: z.boolean(),
  task_assignment: z.boolean(),
  event_activity: z.boolean(),
  calendar_membership: z.boolean(),
}).strict();

export const NotificationPreferencesSchema = z.object({
  push: NotificationPushPreferencesSchema,
}).strict();

export const NotificationPageQuerySchema = z.object({
  cursor: z.string().max(256).optional(),
  limit: z.coerce.number().int().min(1).max(100).default(50),
}).strict();

export const CalendarInvitationOutcomeSchema = z.enum([
  'pending',
  'accepted',
  'declined',
  'withdrawn',
  'deleted_calendar',
  'unknown',
]);

export const NotificationSchema = z.object({
  id: z.string().uuid(),
  user_id: z.string().uuid(),
  reference_type: z.enum(['event', 'task', 'calendar']),
  reference_id: z.string().uuid(),
  type: z.string().min(1).max(32),
  channel: z.enum(['push', 'browser', 'email']),
  payload: z.record(z.unknown()).default({}),
  trigger_at: z.string().datetime(),
  sent_at: z.string().datetime().nullable(),
  read_at: z.string().datetime().nullable(),
  target_unavailable: z.boolean().optional(),
  invitation_outcome: CalendarInvitationOutcomeSchema.optional(),
  created_at: z.string().datetime(),
  updated_at: z.string().datetime(),
});
