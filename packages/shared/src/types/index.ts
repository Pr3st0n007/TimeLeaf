import { z } from 'zod';
import {
  UserSchema, CreateUserSchema, LoginSchema, UpdateUserSchema,
} from '../schemas/user.schema.js';
import {
  CalendarSchema, CreateCalendarSchema, UpdateCalendarSchema,
  CalendarMemberSchema, InviteUserSchema, RespondToInviteSchema,
} from '../schemas/calendar.schema.js';
import {
  EventSchema, CreateEventSchema, UpdateEventSchema,
  EventAttendeeSchema, EventAttendeeListSchema, AddAttendeeSchema, UpdateAttendeeResponseSchema,
  UpdateEventAttendeeSchema,
  EventScopeSchema,
} from '../schemas/event.schema.js';
import {
  TaskSchema, CreateTaskSchema, UpdateTaskSchema,
  TaskPrioritySchema, TaskStatusSchema,
} from '../schemas/task.schema.js';
import { NotificationSchema } from '../schemas/notification.schema.js';
import { RefreshTokenSchema } from '../schemas/refresh-token.schema.js';
import {
  SetupStatusSchema,
  BootstrapSetupSchema,
  AdminRegistrationSettingsSchema,
  AdminCreateUserSchema,
  AdminUserListItemSchema,
  AdminResetPasswordSchema,
} from '../schemas/setup.schema.js';

export type User = z.infer<typeof UserSchema>;
export type CreateUser = z.infer<typeof CreateUserSchema>;
export type Login = z.infer<typeof LoginSchema>;
export type UpdateUser = z.infer<typeof UpdateUserSchema>;

export type Calendar = z.infer<typeof CalendarSchema>;
export type CreateCalendar = z.infer<typeof CreateCalendarSchema>;
export type UpdateCalendar = z.infer<typeof UpdateCalendarSchema>;
export type CalendarMember = z.infer<typeof CalendarMemberSchema>;
export type InviteUser = z.infer<typeof InviteUserSchema>;
export type RespondToInvite = z.infer<typeof RespondToInviteSchema>;

export type Event = z.infer<typeof EventSchema>;
export type CreateEvent = z.infer<typeof CreateEventSchema>;
export type UpdateEvent = z.infer<typeof UpdateEventSchema>;
export type EventAttendee = z.infer<typeof EventAttendeeSchema>;
export type EventAttendeeList = z.infer<typeof EventAttendeeListSchema>;
export type AddAttendee = z.infer<typeof AddAttendeeSchema>;
export type UpdateAttendeeResponse = z.infer<typeof UpdateAttendeeResponseSchema>;
export type UpdateEventAttendee = z.infer<typeof UpdateEventAttendeeSchema>;
export type EventScope = z.infer<typeof EventScopeSchema>;

export type Task = z.infer<typeof TaskSchema>;
export type CreateTask = z.infer<typeof CreateTaskSchema>;
export type UpdateTask = z.infer<typeof UpdateTaskSchema>;
export type TaskPriority = z.infer<typeof TaskPrioritySchema>;
export type TaskStatus = z.infer<typeof TaskStatusSchema>;

export type Notification = z.infer<typeof NotificationSchema>;
export type RefreshToken = z.infer<typeof RefreshTokenSchema>;

export type SetupStatus = z.infer<typeof SetupStatusSchema>;
export type BootstrapSetup = z.infer<typeof BootstrapSetupSchema>;
export type AdminRegistrationSettings = z.infer<typeof AdminRegistrationSettingsSchema>;
export type AdminCreateUser = z.infer<typeof AdminCreateUserSchema>;
export type AdminUserListItem = z.infer<typeof AdminUserListItemSchema>;
export type AdminResetPassword = z.infer<typeof AdminResetPasswordSchema>;
