import { z } from 'zod';

export const TaskPrioritySchema = z.enum(['low', 'medium', 'high', 'urgent']);
export const TaskStatusSchema = z.enum(['open', 'in_progress', 'done', 'cancelled']);
export const TaskScopeSchema = z.enum(['this', 'this_and_future', 'all']);
export type TaskScope = z.infer<typeof TaskScopeSchema>;
export const DeleteTaskQuerySchema = z.object({
  scope: TaskScopeSchema.default('all'),
  occurrence_due_date: z.string().date().optional(),
  version: z.coerce.number().int().positive().optional(),
});

export const TaskSchema = z.object({
  id: z.string().uuid(),
  calendar_id: z.string().uuid(),
  assignee_group_id: z.string().uuid().nullable().default(null),
  created_by: z.string().uuid(),
  assigned_to: z.string().uuid().nullable(),
  assignee_ids: z.array(z.string().uuid()).default([]),
  title: z.string().min(1).max(200),
  description: z.string().nullable(),
  priority: TaskPrioritySchema.default('medium'),
  due_date: z.string().nullable(),
  due_time: z.string().nullable(),
  status: TaskStatusSchema.default('open'),
  linked_event_id: z.string().uuid().nullable(),
  recurrence_rule: z.string().nullable(),
  recurrence_until: z.string().datetime().nullable(),
  recurrence_exceptions: z.array(z.string().datetime()).optional(),
  parent_task_id: z.string().uuid().nullable(),
  recurrence_series_id: z.string().uuid().nullable().optional(),
  occurrence_due_date: z.string().nullable().optional(),
  can_complete: z.boolean().optional(),
  series_order_date: z.string().nullable().optional(),
  reminder_offsets: z.array(z.number().int().min(0)).optional(),
  version: z.number().int().positive(),
  created_at: z.string().datetime(),
  updated_at: z.string().datetime(),
  deleted_at: z.string().datetime().nullable(),
});

/** A virtual occurrence shares its mutation row ID, but never its UI identity. */
export function taskOccurrenceKey(task: Pick<z.infer<typeof TaskSchema>, 'id' | 'due_date' | 'occurrence_due_date'>): string {
  return `${task.id}:${task.occurrence_due_date ?? task.due_date ?? ''}`;
}

export const CreateTaskSchema = z.object({
  client_request_id: z.string().uuid().optional(),
  calendar_id: z.string().uuid().optional().nullable(),
  assignee_group_id: z.string().uuid().optional().nullable(),
  assigned_to: z.string().uuid().optional().nullable(),
  assignee_ids: z.array(z.string().uuid()).optional(),
  title: z.string().min(1).max(200),
  description: z.string().optional().nullable(),
  priority: TaskPrioritySchema.optional().default('medium'),
  due_date: z.string().optional().nullable(),
  due_time: z.string().optional().nullable(),
  linked_event_id: z.string().uuid().optional().nullable(),
  recurrence_rule: z.string().optional().nullable(),
  recurrence_until: z.string().datetime().optional().nullable(),
  recurrence_exceptions: z.array(z.string().datetime()).optional(),
  parent_task_id: z.string().uuid().optional().nullable(),
  reminder_offsets: z.array(z.number().int().min(0)).optional(),
}).refine((value) => !(value.assignee_group_id && value.assignee_ids?.length), 'Choose a group or individual assignees');

export const UpdateTaskSchema = z.object({
  calendar_id: z.string().uuid().optional(),
  assignee_group_id: z.string().uuid().nullable().optional(),
  assigned_to: z.string().uuid().nullable().optional(),
  assignee_ids: z.array(z.string().uuid()).optional(),
  title: z.string().min(1).max(200).optional(),
  description: z.string().nullable().optional(),
  priority: TaskPrioritySchema.optional(),
  due_date: z.string().nullable().optional(),
  due_time: z.string().nullable().optional(),
  status: TaskStatusSchema.optional(),
  linked_event_id: z.string().uuid().nullable().optional(),
  recurrence_rule: z.string().nullable().optional(),
  recurrence_until: z.string().datetime().nullable().optional(),
  recurrence_exceptions: z.array(z.string().datetime()).optional(),
  parent_task_id: z.string().uuid().nullable().optional(),
  reminder_offsets: z.array(z.number().int().min(0)).optional(),
  scope: TaskScopeSchema.optional(),
  occurrence_due_date: z.string().date().optional(),
  version: z.number().int().positive(),
}).refine((value) => !(value.assignee_group_id && value.assignee_ids?.length), 'Choose a group or individual assignees');

export const SubtaskSchema = z.object({
  id: z.string().uuid(),
  task_id: z.string().uuid(),
  created_by: z.string().uuid(),
  title: z.string().min(1).max(200),
  is_done: z.boolean(),
  position: z.number().int().min(0),
  created_at: z.string().datetime(),
  updated_at: z.string().datetime(),
});
export type Subtask = z.infer<typeof SubtaskSchema>;

export const CreateSubtaskSchema = z.object({
  title: z.string().min(1).max(200),
  position: z.number().int().min(0).optional(),
});

export const UpdateSubtaskSchema = z.object({
  title: z.string().min(1).max(200).optional(),
  is_done: z.boolean().optional(),
  position: z.number().int().min(0).optional(),
});

export const TaskCommentSchema = z.object({
  id: z.string().uuid(),
  task_id: z.string().uuid(),
  created_by: z.string().uuid(),
  body: z.string().min(1),
  created_at: z.string().datetime(),
  updated_at: z.string().datetime(),
  deleted_at: z.string().datetime().nullable(),
  author_display_name: z.string().optional(),
  author_avatar_url: z.string().nullable().optional(),
});
export type TaskComment = z.infer<typeof TaskCommentSchema>;

export const CreateTaskCommentSchema = z.object({
  client_request_id: z.string().uuid().optional(),
  body: z.string().min(1).max(10000),
});

export const UpdateTaskCommentSchema = z.object({
  body: z.string().min(1).max(10000),
});
