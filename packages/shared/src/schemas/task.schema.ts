import { z } from 'zod';

export const TaskPrioritySchema = z.enum(['low', 'medium', 'high', 'urgent']);
export const TaskStatusSchema = z.enum(['open', 'in_progress', 'done', 'cancelled']);

export const TaskSchema = z.object({
  id: z.string().uuid(),
  calendar_id: z.string().uuid().nullable(),
  created_by: z.string().uuid(),
  assigned_to: z.string().uuid().nullable(),
  title: z.string().min(1).max(200),
  description: z.string().nullable(),
  priority: TaskPrioritySchema.default('medium'),
  due_date: z.string().nullable(),
  due_time: z.string().nullable(),
  status: TaskStatusSchema.default('open'),
  linked_event_id: z.string().uuid().nullable(),
  version: z.number().int().positive(),
  created_at: z.string().datetime(),
  updated_at: z.string().datetime(),
  deleted_at: z.string().datetime().nullable(),
});

export const CreateTaskSchema = z.object({
  calendar_id: z.string().uuid().optional().nullable(),
  assigned_to: z.string().uuid().optional().nullable(),
  title: z.string().min(1).max(200),
  description: z.string().optional().nullable(),
  priority: TaskPrioritySchema.optional().default('medium'),
  due_date: z.string().optional().nullable(),
  due_time: z.string().optional().nullable(),
  linked_event_id: z.string().uuid().optional().nullable(),
});

export const UpdateTaskSchema = z.object({
  assigned_to: z.string().uuid().nullable().optional(),
  title: z.string().min(1).max(200).optional(),
  description: z.string().nullable().optional(),
  priority: TaskPrioritySchema.optional(),
  due_date: z.string().nullable().optional(),
  due_time: z.string().nullable().optional(),
  status: TaskStatusSchema.optional(),
  linked_event_id: z.string().uuid().nullable().optional(),
  version: z.number().int().positive(),
});
