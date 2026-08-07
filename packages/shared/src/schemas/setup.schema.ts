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
