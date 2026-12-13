import { z } from 'zod';
import { VisibilitySchema } from './people.schema.js';
import { HexColorSchema } from './color.schema.js';

const DurationMinutesSchema = z.number().int().min(1).max(1440);
const StartHourSchema = z.number().int().min(0).max(23);
export const CalendarAssignmentModeSchema = z.enum(['creator', 'all', 'none']);

export const CalendarSchema = z.object({
  id: z.string().uuid(),
  owner_id: z.string().uuid().nullable(),
  personal_user_id: z.string().uuid().nullable().default(null),
  group_id: z.string().uuid().nullable().default(null),
  default_visibility: VisibilitySchema.default('full'),
  name: z.string().min(1).max(120),
  // Keep reads tolerant of legacy stored values; create/update inputs are strict below.
  color: z.string().max(16).default('#2E6F40'),
  description: z.string().nullable(),
  is_default: z.boolean().default(false),
  default_event_duration_minutes: DurationMinutesSchema.default(60),
  default_event_start_hour: StartHourSchema.default(12),
  default_event_assignment: CalendarAssignmentModeSchema.default('all'),
  default_task_assignment: CalendarAssignmentModeSchema.default('all'),
  created_at: z.string().datetime(),
  updated_at: z.string().datetime(),
  deleted_at: z.string().datetime().nullable(),
});

export const CreateCalendarSchema = z.object({
  /** Lets an offline client retry a create without producing a duplicate calendar. */
  client_request_id: z.string().uuid().optional(),
  owner_id: z.string().uuid().optional(),
  group_id: z.string().uuid().optional(),
  default_visibility: VisibilitySchema.optional(),
  name: z.string().min(1).max(120),
  color: HexColorSchema.optional().default('#2E6F40'),
  description: z.string().optional().nullable(),
  is_default: z.boolean().optional().default(false),
  default_event_duration_minutes: DurationMinutesSchema.optional(),
  default_event_start_hour: StartHourSchema.optional(),
  default_event_assignment: CalendarAssignmentModeSchema.optional(),
  default_task_assignment: CalendarAssignmentModeSchema.optional(),
}).refine((value) => !(value.owner_id && value.group_id), 'A calendar belongs to a person or group, not both');

export const UpdateCalendarSchema = z.object({
  default_visibility: VisibilitySchema.optional(),
  name: z.string().min(1).max(120).optional(),
  color: HexColorSchema.optional(),
  description: z.string().nullable().optional(),
  default_event_duration_minutes: DurationMinutesSchema.optional(),
  default_event_start_hour: StartHourSchema.optional(),
  default_event_assignment: CalendarAssignmentModeSchema.optional(),
  default_task_assignment: CalendarAssignmentModeSchema.optional(),
});

export const CalendarMemberSchema = z.object({
  id: z.string().uuid(),
  calendar_id: z.string().uuid(),
  user_id: z.string().uuid(),
  role: z.enum(['owner', 'member', 'reader']),
  invited_at: z.string().datetime(),
  accepted_at: z.string().datetime().nullable(),
  created_at: z.string().datetime(),
  updated_at: z.string().datetime(),
});

export const InviteUserSchema = z.object({
  username: z
    .string()
    .min(3)
    .max(40)
    .regex(/^[a-zA-Z0-9._-]+$/),
  role: z.enum(['owner', 'member', 'reader']).optional().default('reader'),
});

export const RespondToInviteSchema = z.object({
  action: z.enum(['accept', 'decline']),
});
