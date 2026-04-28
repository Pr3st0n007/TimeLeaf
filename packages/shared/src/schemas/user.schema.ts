import { z } from 'zod';

export const UserSchema = z.object({
  id: z.string().uuid(),
  email: z.string().email().max(255),
  display_name: z.string().min(1).max(120),
  avatar_url: z.string().url().nullable(),
  timezone: z.string().max(64).default('UTC'),
  use_browser_timezone: z.boolean().default(false),
  created_at: z.string().datetime(),
  updated_at: z.string().datetime(),
});

export const CreateUserSchema = z.object({
  email: z.string().email().max(255),
  password: z.string().min(8).max(128),
  display_name: z.string().min(1).max(120),
  timezone: z.string().max(64).optional().default('UTC'),
});

export const LoginSchema = z.object({
  email: z.string().email(),
  password: z.string().min(1),
});

export const UpdateUserSchema = z.object({
  display_name: z.string().min(1).max(120).optional(),
  avatar_url: z.string().url().nullable().optional(),
  timezone: z.string().max(64).optional(),
  use_browser_timezone: z.boolean().optional(),
});
