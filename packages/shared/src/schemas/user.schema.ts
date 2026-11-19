import { z } from 'zod';

export const DateFormatSchema = z.enum(['auto', 'iso', 'eu_dot', 'eu_slash', 'us_slash', 'long']);
export const TimeFormatSchema = z.enum(['auto', 'h24', 'h12']);
export const WeekStartSchema = z.union([z.literal(0), z.literal(1), z.literal(6)]);
export const LanguageSchema = z.enum(['en', 'de', 'es']);
export const GermanStateSchema = z.enum([
  'BW', 'BY', 'BE', 'BB', 'HB', 'HH', 'HE', 'MV',
  'NI', 'NW', 'RP', 'SL', 'SN', 'ST', 'SH', 'TH',
]);

export type DateFormat = z.infer<typeof DateFormatSchema>;
export type TimeFormat = z.infer<typeof TimeFormatSchema>;
export type WeekStart = z.infer<typeof WeekStartSchema>;
export type Language = z.infer<typeof LanguageSchema>;
export type GermanState = z.infer<typeof GermanStateSchema>;

/**
 * Canonical form of a German state selection: unique codes, sorted ascending.
 * An empty array means "nationwide public holidays only" (never "all states").
 */
export function normalizeGermanStates(states: readonly GermanState[]): GermanState[] {
  return [...new Set(states)].sort();
}

/**
 * Legacy single-value `german_state` mirror of the canonical selection:
 * the first sorted code, or null when nothing is selected.
 */
export function legacyGermanStateFromStates(states: readonly GermanState[]): GermanState | null {
  return normalizeGermanStates(states)[0] ?? null;
}

export function germanStatesForProfile(input: {
  german_states?: readonly GermanState[];
  german_state?: GermanState | null;
}): GermanState[] {
  if (input.german_states !== undefined) {
    return normalizeGermanStates(input.german_states);
  }
  return input.german_state ? [input.german_state] : [];
}

export const GermanStatesSchema = z
  .array(GermanStateSchema)
  .max(64)
  .transform((states) => normalizeGermanStates(states))
  .pipe(z.array(GermanStateSchema).max(16));

export const UsernameSchema = z
  .string()
  .min(3)
  .max(40)
  .regex(/^[a-zA-Z0-9._-]+$/);

export const UserSchema = z.object({
  id: z.string().uuid(),
  username: UsernameSchema,
  email: z.string().email().max(255).nullable(),
  display_name: z.string().min(1).max(120),
  is_admin: z.boolean().default(false),
  avatar_url: z.string().max(512).nullable(),
  timezone: z.string().max(64).default('UTC'),
  use_browser_timezone: z.boolean().default(false),
  language: LanguageSchema.default('en'),
  date_format: DateFormatSchema.default('auto'),
  time_format: TimeFormatSchema.default('auto'),
  week_start: WeekStartSchema.default(1),
  german_states: GermanStatesSchema.default([]),
  german_state: GermanStateSchema.nullable().default(null),
  public_holidays_enabled: z.boolean().default(true),
  default_event_calendar_id: z.string().uuid(),
  default_task_calendar_id: z.string().uuid(),
  default_memo_calendar_id: z.string().uuid(),
  created_at: z.string().datetime(),
  updated_at: z.string().datetime(),
});

export const CreateUserSchema = z.object({
  username: UsernameSchema,
  email: z.string().email().max(255).optional().or(z.literal('')).transform((v) => v || undefined),
  password: z.string().min(8).max(128),
  display_name: z.string().min(1).max(120),
  timezone: z.string().max(64).optional().default('UTC'),
  language: LanguageSchema.optional().default('en'),
});

export const LoginSchema = z.object({
  username: z.string().trim().min(1).max(255),
  password: z.string().min(1),
});

export const UpdateUserSchema = z.object({
  display_name: z.string().min(1).max(120).optional(),
  timezone: z.string().max(64).optional(),
  use_browser_timezone: z.boolean().optional(),
  language: LanguageSchema.optional(),
  date_format: DateFormatSchema.optional(),
  time_format: TimeFormatSchema.optional(),
  week_start: WeekStartSchema.optional(),
  // Canonical multi-state selection. When present it is authoritative.
  german_states: GermanStatesSchema.optional(),
  // Legacy single-state field (pre-023 clients). Translated by toCanonicalGermanStatesPatch.
  german_state: z.union([GermanStateSchema, z.literal('')]).nullable().optional()
    .transform((value) => value === '' ? null : value),
  public_holidays_enabled: z.boolean().optional(),
  default_event_calendar_id: z.string().uuid().optional(),
  default_task_calendar_id: z.string().uuid().optional(),
  default_memo_calendar_id: z.string().uuid().optional(),
});

/**
 * Translates the holiday-state fields of a profile PATCH into the canonical `german_states` patch.
 *
 * Precedence (documented in docs/german-public-holiday-rules.md):
 * 1. `german_states` present → it wins; `german_state` is ignored.
 * 2. Only `german_state` present → replaces the whole selection with `[german_state]`
 *    (`null` or `''` clears it to `[]`). This preserves the pre-023 singular contract.
 * 3. Neither present → no change to the selection.
 */
export function toCanonicalGermanStatesPatch(input: {
  german_states?: readonly GermanState[];
  german_state?: GermanState | null;
}): { german_states?: GermanState[] } {
  if (input.german_states !== undefined) {
    return { german_states: normalizeGermanStates(input.german_states) };
  }
  if (input.german_state !== undefined) {
    return { german_states: input.german_state ? [input.german_state] : [] };
  }
  return {};
}
