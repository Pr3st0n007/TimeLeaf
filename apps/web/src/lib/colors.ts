export const DEFAULT_CALENDAR_COLOR = '#2E6F40';

const HEX_COLOR = /^#(?:[\da-f]{6}|[\da-f]{8})$/i;

export function colorForDisplay(value: string | null | undefined, fallback = DEFAULT_CALENDAR_COLOR): string {
  const color = value?.trim();
  return color && HEX_COLOR.test(color) ? color : fallback;
}