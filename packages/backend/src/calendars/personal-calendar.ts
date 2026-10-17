import type { Language } from '@timeleaf/shared';

export function personalCalendarName(displayName: string, language: Language): string {
  switch (language) {
    case 'de':
      return `${displayName}s Kalender`;
    case 'es':
      return `${displayName} - Calendario`;
    default:
      return `${displayName}'s Calendar`;
  }
}