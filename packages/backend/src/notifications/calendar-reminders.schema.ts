import { z } from 'zod';

export const CalendarReminderSettingsSchema = z.object({
  days_before: z.number().int().min(0).max(365).nullable().default(null),
  time_of_day: z.string().regex(/^([01]\d|2[0-3]):[0-5]\d$/),
  repeat_minutes: z.number().int().min(15).max(10080).nullable().default(null),
});
export type CalendarReminderSettings = z.infer<typeof CalendarReminderSettingsSchema>;

export const ReminderSubscriptionSchema = z.object({
  enabled: z.boolean(),
  timezone: z.string().max(64).refine((timezone) => {
    try { new Intl.DateTimeFormat('en', { timeZone: timezone }); return true; } catch { return false; }
  }),
});

export const EventReminderPreferenceSchema = CalendarReminderSettingsSchema.extend({
  mode: z.enum(['inherit', 'off', 'custom']),
  days_before: z.number().int().min(0).max(365),
});
export type EventReminderPreference = z.infer<typeof EventReminderPreferenceSchema>;