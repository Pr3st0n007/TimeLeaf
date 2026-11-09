import { describe, expect, it } from '@jest/globals';
import {
  BootstrapSetupSchema,
  CreateCalendarSchema,
  CreateEventSchema,
  HexColorSchema,
  UpdateCalendarSchema,
  UpdateEventSchema,
} from '@timeleaf/shared';

const validColors = ['#FF0000', '#FF000080', '#00FF0000'];
const invalidColors = ['#12345', '#1234567', '#123456789', '#GGGGGG', 'red'];

describe('shared color format', () => {
  it.each(validColors)('accepts %s as #RRGGBB or #RRGGBBAA', (color) => {
    expect(HexColorSchema.safeParse(color).success).toBe(true);
    expect(CreateCalendarSchema.safeParse({ name: 'Color calendar', color }).success).toBe(true);
    expect(UpdateCalendarSchema.safeParse({ color }).success).toBe(true);
    expect(BootstrapSetupSchema.safeParse({
      username: 'admin', password: 'Password123!', display_name: 'Admin', calendar_color: color,
    }).success).toBe(true);
    expect(CreateEventSchema.safeParse({
      title: 'Color event', start_at: '2026-01-01T10:00:00Z', end_at: '2026-01-01T11:00:00Z', label_color: color,
    }).success).toBe(true);
    expect(UpdateEventSchema.safeParse({ version: 1, label_color: color }).success).toBe(true);
  });

  it.each(invalidColors)('rejects malformed color %s across input schemas', (color) => {
    expect(HexColorSchema.safeParse(color).success).toBe(false);
    expect(CreateCalendarSchema.safeParse({ name: 'Color calendar', color }).success).toBe(false);
    expect(UpdateCalendarSchema.safeParse({ color }).success).toBe(false);
    expect(BootstrapSetupSchema.safeParse({
      username: 'admin', password: 'Password123!', display_name: 'Admin', calendar_color: color,
    }).success).toBe(false);
    expect(CreateEventSchema.safeParse({
      title: 'Color event', start_at: '2026-01-01T10:00:00Z', end_at: '2026-01-01T11:00:00Z', label_color: color,
    }).success).toBe(false);
    expect(UpdateEventSchema.safeParse({ version: 1, label_color: color }).success).toBe(false);
  });
});