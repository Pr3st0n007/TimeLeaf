import { z } from "zod";
import { HexColorSchema } from "./color.schema.js";
import { GroupMemberSchema, GroupSchema, PersonManagerSchema, PersonSchema, PersonShareSchema } from "./people.schema.js";
import { PersonalReminderOverrideSchema, ReminderOffsetsSchema, ReminderRuleSchema, ReminderTimeOfDaySchema } from "./reminder.schema.js";

export const EventStatusSchema = z.enum(["confirmed", "tentative", "cancelled"]);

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
  event_reminder_default: ReminderRuleSchema.optional(),
  personal_reminder_override: PersonalReminderOverrideSchema.nullable().optional(),
  effective_reminder: z.object({
    mode: z.enum(['off', 'custom']),
    reminder_offsets: ReminderOffsetsSchema,
    time_of_day: ReminderTimeOfDaySchema,
    repeat_minutes: z.number().int().min(15).max(10080).nullable(),
    subscription_enabled: z.boolean(),
  }).optional(),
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
  reminder_offsets: ReminderOffsetsSchema.optional(),
  event_reminder_default: ReminderRuleSchema.optional(),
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
  event_reminder_default: ReminderRuleSchema.optional(),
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

/**
 * A snapshot request is intentionally capped to the same request-shape bound
 * used by existing person/event selection APIs. The bound is a contract, not a
 * performance estimate.
 */
export const OFFLINE_COLLABORATION_EVENT_IDS_MAX = 100;

export const OfflineCollaborationSnapshotRequestSchema = z.object({
  event_ids: z.array(z.string().uuid()).max(OFFLINE_COLLABORATION_EVENT_IDS_MAX),
  include_metadata: z.boolean(),
}).strict().superRefine((value, ctx) => {
  if (new Set(value.event_ids).size !== value.event_ids.length) {
    ctx.addIssue({
      code: z.ZodIssueCode.custom,
      path: ["event_ids"],
      message: "event_ids must not contain duplicates",
    });
  }
});

export const EventAttendeeRosterEntrySchema = z.object({
  user_id: z.string().uuid(),
  response_status: z.enum(["accepted", "declined", "tentative", "pending"]).nullable(),
  is_optional: z.boolean(),
}).strict();

export const OfflineCollaborationGroupMemberSchema = z.object({
  id: z.string().uuid(),
  group_id: z.string().uuid(),
  person_id: z.string().uuid(),
  display_name: z.string(),
  role: z.enum(["admin", "member"]),
  calendar_role: z.enum(["editor", "reader"]),
  accepted_at: z.string().datetime().nullable(),
}).strict();

export const OfflineCollaborationPersonShareSchema = z.object({
  person_id: z.string().uuid(),
  recipient_id: z.string().uuid(),
  visibility: z.enum(["none", "busy", "title", "full"]),
}).strict();

export const OfflineCollaborationPersonManagerSchema = z.object({
  person_id: z.string().uuid(),
  manager_id: z.string().uuid(),
  display_name: z.string(),
  can_revoke: z.boolean(),
}).strict();

export const OfflineCalendarInviteesSchema = z.object({
  calendar_id: z.string().uuid(),
  person_ids: z.array(z.string().uuid()),
}).strict();

export const OfflineCollaborationSnapshotSchema = z.object({
  people: z.array(PersonSchema),
  groups: z.array(GroupSchema),
  person_details: z.array(z.object({
    person_id: z.string().uuid(),
    shares: z.array(PersonShareSchema),
    managers: z.array(PersonManagerSchema),
  }).strict()),
  group_members: z.array(z.object({
    group_id: z.string().uuid(),
    members: z.array(GroupMemberSchema),
  }).strict()),
  calendar_invitees: z.array(z.object({
    calendar_id: z.string().uuid(),
    people: z.array(PersonSchema),
  }).strict()),
  event_attendees: z.array(z.object({
    event_id: z.string().uuid(),
    attendees: z.array(EventAttendeeSchema),
  }).strict()),
  unavailable_event_ids: z.array(z.string().uuid()),
}).strict();

export const EventAttendeeRosterReplaySchema = z.object({
  expected_attendees: z.array(EventAttendeeRosterEntrySchema),
  additions: z.array(AddAttendeeSchema),
  removals: z.array(z.string().uuid()),
}).strict().superRefine((value, ctx) => {
  const unique = (items: string[]) => new Set(items).size === items.length;
  const expectedIds = value.expected_attendees.map((attendee) => attendee.user_id);
  const additionIds = value.additions.map((attendee) => attendee.user_id);
  if (!unique(expectedIds)) {
    ctx.addIssue({ code: z.ZodIssueCode.custom, path: ["expected_attendees"], message: "Expected attendees must be unique" });
  }
  if (!unique(additionIds)) {
    ctx.addIssue({ code: z.ZodIssueCode.custom, path: ["additions"], message: "Additions must be unique" });
  }
  if (!unique(value.removals)) {
    ctx.addIssue({ code: z.ZodIssueCode.custom, path: ["removals"], message: "Removals must be unique" });
  }
  for (const additionId of additionIds) {
    if (expectedIds.includes(additionId)) {
      ctx.addIssue({ code: z.ZodIssueCode.custom, path: ["additions"], message: "Additions must not already exist in expected_attendees" });
    }
    if (value.removals.includes(additionId)) {
      ctx.addIssue({ code: z.ZodIssueCode.custom, path: ["additions"], message: "A person cannot be both added and removed" });
    }
  }
  for (const removalId of value.removals) {
    if (!expectedIds.includes(removalId)) {
      ctx.addIssue({ code: z.ZodIssueCode.custom, path: ["removals"], message: "Removals must exist in expected_attendees" });
    }
  }
});

export const EventAttendeeRosterReplayResultSchema = z.array(EventAttendeeSchema);

export type OfflineCollaborationSnapshotRequest = z.infer<typeof OfflineCollaborationSnapshotRequestSchema>;
export type OfflineCollaborationSnapshot = z.infer<typeof OfflineCollaborationSnapshotSchema>;
export type EventAttendeeRosterEntry = z.infer<typeof EventAttendeeRosterEntrySchema>;
export type EventAttendeeRosterReplay = z.infer<typeof EventAttendeeRosterReplaySchema>;
export type EventAttendeeRosterReplayResult = z.infer<typeof EventAttendeeRosterReplayResultSchema>;
