import { z } from "zod";
import { HexColorSchema } from "./color.schema.js";

export const EventStatusSchema = z.enum(["confirmed", "tentative", "cancelled"]);
const ReminderOffsetsSchema = z.array(z.number().int().min(0)).max(3);

function addEndAfterStartIssue(
  value: { start_at?: string; end_at?: string },
  ctx: z.RefinementCtx,
): void {
  if (!value.start_at || !value.end_at) return;
  if (new Date(value.end_at).getTime() <= new Date(value.start_at).getTime()) {
    ctx.addIssue({
      code: z.ZodIssueCode.custom,
      path: ["end_at"],
      message: "end_at must be after start_at",
    });
  }
}

export const EventSchema = z.object({
  id: z.string().uuid(),
  calendar_id: z.string().uuid(),
  attendee_group_id: z.string().uuid().nullable().optional(),
  created_by: z.string().uuid(),
  title: z.string().min(1).max(200),
  description: z.string().nullable(),
  start_at: z.string().datetime(),
  end_at: z.string().datetime(),
  all_day: z.boolean().default(false),
  location: z.string().nullable(),
  label_color: HexColorSchema.nullable().default(null),
  url: z.string().nullable().default(null),
  recurrence_rule: z.string().nullable(),
  recurrence_until: z.string().datetime().nullable(),
  recurrence_exceptions: z.array(z.string().datetime()).nullable().optional(),
  parent_event_id: z.string().uuid().nullable(),
  recurrence_series_id: z.string().uuid().nullable().optional(),
  occurrence_start: z.string().datetime().nullable().optional(),
  series_version: z.number().int().positive().optional(),
  status: EventStatusSchema.default("confirmed"),
  pinned: z.boolean().default(false),
  can_edit: z.boolean().optional(),
  can_manage_permissions: z.boolean().optional(),
  visibility: z.enum(['busy', 'title', 'full']).optional(),
  response_status: z.enum(['accepted', 'declined', 'tentative', 'pending']).nullable().optional(),
  private_note: z.string().optional(),
  reminder_offsets: ReminderOffsetsSchema.default([]),
  filter_person_ids: z.array(z.string().uuid()).optional(),
  version: z.number().int().positive(),
  created_at: z.string().datetime(),
  updated_at: z.string().datetime(),
  deleted_at: z.string().datetime().nullable(),
});

export const CreateEventSchema = z.object({
  client_request_id: z.string().uuid().optional(),
  participant_ids: z.array(z.string().uuid()).max(100).optional(),
  optional_participant_ids: z.array(z.string().uuid()).max(100).optional(),
  attendee_group_id: z.string().uuid().optional().nullable(),
  calendar_id: z.string().uuid().optional(),
  title: z.string().min(1).max(200),
  description: z.string().optional().nullable(),
  start_at: z.string().datetime(),
  end_at: z.string().datetime(),
  all_day: z.boolean().optional().default(false),
  location: z.string().optional().nullable(),
  label_color: HexColorSchema.optional().nullable(),
  url: z.string().optional().nullable(),
  recurrence_rule: z.string().optional().nullable(),
  recurrence_until: z.string().datetime().optional().nullable(),
  status: EventStatusSchema.optional().default("confirmed"),
  pinned: z.boolean().optional(),
  reminder_offsets: ReminderOffsetsSchema.optional().default([]),
}).superRefine((value, ctx) => {
  addEndAfterStartIssue(value, ctx);
  if (value.attendee_group_id && value.participant_ids?.length) {
    ctx.addIssue({ code: z.ZodIssueCode.custom, path: ['participant_ids'], message: 'Choose a group or individual participants' });
  }
  if (value.optional_participant_ids?.some((id) => !value.participant_ids?.includes(id))) {
    ctx.addIssue({ code: z.ZodIssueCode.custom, path: ['optional_participant_ids'], message: 'Optional participants must also be selected participants' });
  }
});

const EventUpdateFieldsSchema = z.object({
  /** When provided and different from the current value, moves the event
   *  to a different calendar. The user must be an accepted member of both
   *  the source and the target calendar. */
  calendar_id: z.string().uuid().optional(),
  attendee_group_id: z.string().uuid().nullable().optional(),
  optional_attendee_ids: z.array(z.string().uuid()).max(100).optional(),
  title: z.string().min(1).max(200).optional(),
  description: z.string().nullable().optional(),
  start_at: z.string().datetime().optional(),
  end_at: z.string().datetime().optional(),
  all_day: z.boolean().optional(),
  location: z.string().nullable().optional(),
  label_color: HexColorSchema.nullable().optional(),
  url: z.string().nullable().optional(),
  recurrence_rule: z.string().nullable().optional(),
  recurrence_until: z.string().datetime().nullable().optional(),
  status: EventStatusSchema.optional(),
  pinned: z.boolean().optional(),
  reminder_offsets: ReminderOffsetsSchema.optional(),
});

export const UpdateEventSchema = EventUpdateFieldsSchema.extend({
  version: z.number().int().positive(),
  base_values: EventUpdateFieldsSchema.optional(),
}).superRefine(addEndAfterStartIssue);

export const EventScopeSchema = z.enum(["this", "this_and_future", "all"]);

export const EventAttendeeSchema = z.object({
  id: z.string().uuid(),
  event_id: z.string().uuid(),
  user_id: z.string().uuid(),
  display_name: z.string(),
  response_status: z.enum(["accepted", "declined", "tentative", "pending"]).nullable().optional(),
  is_optional: z.boolean().default(false),
  created_at: z.string().datetime(),
  updated_at: z.string().datetime(),
});

export const EventAttendeeListSchema = z.array(EventAttendeeSchema);

export const AddAttendeeSchema = z.object({
  user_id: z.string().uuid(),
  is_optional: z.boolean().optional().default(false),
});

export const UpdateEventAttendeeSchema = z.object({
  response_status: z.enum(["accepted", "declined", "tentative"]).optional(),
  is_optional: z.boolean().optional(),
}).refine((value) => value.response_status !== undefined || value.is_optional !== undefined);

export const UpdateAttendeeResponseSchema = z.object({
  response_status: z.enum(["accepted", "declined", "tentative"]),
});
