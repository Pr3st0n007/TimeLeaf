import { z } from 'zod';

export const CalendarSchema = z.object({
  id: z.string().uuid(),
  owner_id: z.string().uuid(),
  name: z.string().min(1).max(120),
  color: z.string().max(16).default('#2E6F40'),
  description: z.string().nullable(),
  is_default: z.boolean().default(false),
  created_at: z.string().datetime(),
  updated_at: z.string().datetime(),
  deleted_at: z.string().datetime().nullable(),
});

export const CreateCalendarSchema = z.object({
  name: z.string().min(1).max(120),
  color: z.string().max(16).optional().default('#2E6F40'),
  description: z.string().optional().nullable(),
  is_default: z.boolean().optional().default(false),
});

export const UpdateCalendarSchema = z.object({
  name: z.string().min(1).max(120).optional(),
  color: z.string().max(16).optional(),
  description: z.string().nullable().optional(),
});

export const CalendarMemberSchema = z.object({
  id: z.string().uuid(),
  calendar_id: z.string().uuid(),
  user_id: z.string().uuid(),
  role: z.enum(['owner', 'member']),
  invited_at: z.string().datetime(),
  accepted_at: z.string().datetime().nullable(),
  created_at: z.string().datetime(),
  updated_at: z.string().datetime(),
});

export const InviteUserSchema = z.object({
  email: z.string().email(),
});

export const RespondToInviteSchema = z.object({
  action: z.enum(['accept', 'decline']),
});
