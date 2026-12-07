import { z } from 'zod';

export const REMINDER_OFFSETS = [5, 15, 30, 60, 1440, 10080] as const;
export type ReminderOffset = typeof REMINDER_OFFSETS[number];

export function closestReminderOffset(minutes: number): ReminderOffset {
  return REMINDER_OFFSETS.reduce<ReminderOffset>((nearest, offset) =>
    Math.abs(offset - minutes) < Math.abs(nearest - minutes) ? offset : nearest, REMINDER_OFFSETS[0]);
}

export const ReminderOffsetsSchema = z.array(z.union([
  z.literal(5),
  z.literal(15),
  z.literal(30),
  z.literal(60),
  z.literal(1440),
  z.literal(10080),
])).max(3).refine((offsets) => new Set(offsets).size === offsets.length, {
  message: 'Reminder offsets must be unique',
}).transform((offsets) => [...offsets].sort((left, right) => left - right));

export const ReminderTimeOfDaySchema = z.string().regex(/^([01]\d|2[0-3]):[0-5]\d$/);

export const ReminderRuleSchema = z.object({
  mode: z.enum(['inherit', 'off', 'custom']),
  reminder_offsets: ReminderOffsetsSchema,
  time_of_day: ReminderTimeOfDaySchema,
  repeat_minutes: z.number().int().min(15).max(10080).nullable(),
}).superRefine((rule, ctx) => {
  if (rule.mode === 'custom' && rule.reminder_offsets.length === 0) {
    ctx.addIssue({ code: z.ZodIssueCode.custom, path: ['reminder_offsets'], message: 'Custom reminders need at least one offset' });
  }
  if (rule.mode !== 'custom' && rule.reminder_offsets.length > 0) {
    ctx.addIssue({ code: z.ZodIssueCode.custom, path: ['reminder_offsets'], message: 'Only custom reminders can have offsets' });
  }
});

export const PersonalReminderOverrideSchema = z.object({
  mode: z.enum(['off', 'custom']),
  reminder_offsets: ReminderOffsetsSchema,
  time_of_day: ReminderTimeOfDaySchema,
  repeat_minutes: z.number().int().min(15).max(10080).nullable(),
}).superRefine((rule, ctx) => {
  if (rule.mode === 'custom' && rule.reminder_offsets.length === 0) {
    ctx.addIssue({ code: z.ZodIssueCode.custom, path: ['reminder_offsets'], message: 'Custom reminders need at least one offset' });
  }
  if (rule.mode === 'off' && rule.reminder_offsets.length > 0) {
    ctx.addIssue({ code: z.ZodIssueCode.custom, path: ['reminder_offsets'], message: 'Disabled reminders cannot have offsets' });
  }
});

export type ReminderRule = z.infer<typeof ReminderRuleSchema>;
export type PersonalReminderOverride = z.infer<typeof PersonalReminderOverrideSchema>;
