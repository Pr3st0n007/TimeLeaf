import { z } from 'zod';
import { CreateUserSchema } from './user.schema.js';

export const SetupStatusSchema = z.object({
  needs_setup: z.boolean(),
  allow_self_registration: z.boolean(),
});

export const BootstrapSetupSchema = CreateUserSchema.extend({
  calendar_name: z.string().min(1).max(120),
  calendar_color: z
    .string()
    .regex(/^#[0-9A-Fa-f]{6}$/)
    .default('#2E6F40'),
  allow_self_registration: z.boolean().default(false),
});

export const AdminRegistrationSettingsSchema = z.object({
  allow_self_registration: z.boolean(),
});

export const AdminCreateUserSchema = CreateUserSchema.extend({
  is_admin: z.boolean().optional().default(false),
});

export const AdminUserListItemSchema = z.object({
  id: z.string().uuid(),
  username: z.string().min(3).max(40),
  email: z.string().email().max(255).nullable(),
  display_name: z.string().min(1).max(120),
  is_admin: z.boolean(),
  created_at: z.string().datetime(),
  updated_at: z.string().datetime(),
});

export const AdminResetPasswordSchema = z.object({
  password: z.string().min(8).max(128),
});
