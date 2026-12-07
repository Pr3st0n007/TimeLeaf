import { z } from 'zod';
import { closestReminderOffset, ReminderOffsetsSchema, ReminderTimeOfDaySchema } from '@timeleaf/shared';

export const CalendarReminderSettingsSchema = z.object({
  days_before: z.number().int().min(0).max(365).nullable().optional().default(null),
  reminder_offsets: ReminderOffsetsSchema.optional(),
  time_of_day: ReminderTimeOfDaySchema,
  repeat_minutes: z.number().int().min(15).max(10080).nullable().optional().default(null),
}).transform(({ days_before, reminder_offsets, time_of_day, repeat_minutes }) => ({
  days_before,
  reminder_offsets: reminder_offsets ?? (days_before === null ? [] : [closestReminderOffset(days_before * 1440)]),
  time_of_day,
  repeat_minutes,
}));
export type CalendarReminderSettings = z.infer<typeof CalendarReminderSettingsSchema>;

export const ReminderSubscriptionSchema = z.object({
  enabled: z.boolean(),
  timezone: z.string().max(64).refine((timezone) => {
    try { new Intl.DateTimeFormat('en', { timeZone: timezone }); return true; } catch { return false; }
  }),
});

export const EventReminderPreferenceSchema = z.object({
  mode: z.enum(['inherit', 'off', 'custom']),
  days_before: z.number().int().min(0).max(365).nullable().optional(),
  reminder_offsets: ReminderOffsetsSchema.optional(),
  time_of_day: ReminderTimeOfDaySchema.optional().default('09:00'),
  repeat_minutes: z.number().int().min(15).max(10080).nullable().optional().default(null),
}).superRefine((value, ctx) => {
  if (value.mode === 'custom' && value.reminder_offsets?.length === 0 && value.days_before == null) {
    ctx.addIssue({ code: z.ZodIssueCode.custom, path: ['reminder_offsets'], message: 'Custom reminders need at least one offset' });
  }
  if (value.mode === 'custom' && value.reminder_offsets === undefined && value.days_before == null) {
    ctx.addIssue({ code: z.ZodIssueCode.custom, path: ['reminder_offsets'], message: 'Custom reminders need at least one offset' });
  }
}).transform(({ mode, days_before, reminder_offsets, time_of_day, repeat_minutes }) => {
  const offsets = mode !== 'custom'
    ? []
    : reminder_offsets ?? (days_before == null ? [] : [closestReminderOffset(days_before * 1440)]);
  const legacyDays = days_before ?? (offsets[0] !== undefined && offsets[0] % 1440 === 0 ? offsets[0] / 1440 : null);
  return {
    mode,
    days_before: legacyDays,
    reminder_offsets: offsets,
    time_of_day,
    repeat_minutes,
  };
});
export type EventReminderPreference = z.infer<typeof EventReminderPreferenceSchema>;