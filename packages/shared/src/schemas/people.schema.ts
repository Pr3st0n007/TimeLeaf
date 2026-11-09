import { z } from 'zod';

export const VisibilitySchema = z.enum(['none', 'busy', 'title', 'full']);
export type Visibility = z.infer<typeof VisibilitySchema>;
export const PersonSchema = z.object({
  id: z.string().uuid(),
  user_id: z.string().uuid().nullable(),
  display_name: z.string().min(1).max(120),
  can_manage: z.boolean(),
  can_release: z.boolean().optional(),
});
export type Person = z.infer<typeof PersonSchema>;
export const PersonManagerSchema = z.object({
  manager_id: z.string().uuid(),
  display_name: z.string().min(1).max(120),
  can_revoke: z.boolean(),
});
export type PersonManager = z.infer<typeof PersonManagerSchema>;
export const CreatePersonSchema = z.object({ display_name: z.string().trim().min(1).max(120) }).strict();
export const UpdatePersonSchema = CreatePersonSchema;
export const GroupSchema = z.object({
  id: z.string().uuid(),
  name: z.string().min(1).max(120),
  role: z.enum(['admin', 'member']),
  accepted_at: z.string().datetime().nullable(),
});
export type Group = z.infer<typeof GroupSchema>;
export const GroupMemberSchema = z.object({
  id: z.string().uuid(),
  person_id: z.string().uuid(),
  display_name: z.string(),
  role: z.enum(['admin', 'member']),
  calendar_role: z.enum(['editor', 'reader']).default('editor'),
  accepted_at: z.string().datetime().nullable(),
});
export type GroupMember = z.infer<typeof GroupMemberSchema>;
export const CreateGroupSchema = z.object({ name: z.string().trim().min(1).max(120) }).strict();
export const UpdateGroupSchema = CreateGroupSchema;
export const AddGroupMemberSchema = z.object({
  person_id: z.string().uuid().optional(),
  username: z.string().min(3).max(40).optional(),
  role: z.enum(['admin', 'member']).default('member'),
  calendar_role: z.enum(['editor', 'reader']).default('reader'),
}).strict().refine((value) => Boolean(value.person_id) !== Boolean(value.username), 'Provide person_id or username');
export const PersonShareSchema = z.object({
  recipient_id: z.string().uuid(), visibility: VisibilitySchema,
}).strict();
export const ActivatePersonSchema = z.object({
  username: z.string().min(3).max(40).regex(/^[a-zA-Z0-9._-]+$/),
  password: z.string().min(12).max(128),
}).strict();
export const EventPermissionSchema = z.object({
  person_id: z.string().uuid(),
  visibility: VisibilitySchema.nullable().default(null),
  can_edit: z.boolean().nullable().default(null),
}).strict();
export const PeopleEventsQuerySchema = z.object({
  person_ids: z.string().transform((value) => value.split(',')).pipe(z.array(z.string().uuid()).min(1).max(100)),
  start: z.string().datetime(),
  end: z.string().datetime(),
  match: z.enum(['any', 'all']).default('any'),
}).refine((value) => new Date(value.end) > new Date(value.start), 'end must be after start');