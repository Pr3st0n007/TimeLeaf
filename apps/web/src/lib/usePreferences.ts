'use client';
// Single source of truth for "what date/time/locale prefs should I render with?"
// Combines the auth store user with the per-view timezone override and browser
// locale fallback into one stable object usable by every component.

import { useEffect, useState } from 'react';
import type { DateFormat, TimeFormat, WeekStart } from '@timeleaf/shared';
import { useAuthStore } from '@/store/auth.store';
import { toLocaleFromLanguage } from '@/lib/i18n';
import {
  getEffectiveDisplayTz,
  getViewTimezoneOverride,
} from './timezones';

export interface UserDisplayPreferences {
  tz: string;
  dateFormat: DateFormat;
  timeFormat: TimeFormat;
  weekStart: WeekStart;
  locale: string | undefined;
}

export function usePreferences(): UserDisplayPreferences {
  const user = useAuthStore((s) => s.user);
  const [viewTz, setViewTz] = useState<string | null>(null);
  // Hydrate from LocalStorage on the client only to avoid SSR/CSR mismatch.
  useEffect(() => {
    setViewTz(getViewTimezoneOverride());
  }, []);
  return {
    tz: getEffectiveDisplayTz(user, viewTz),
    dateFormat: (user?.date_format ?? 'auto') as DateFormat,
    timeFormat: (user?.time_format ?? 'auto') as TimeFormat,
    weekStart: ((user?.week_start ?? 1) as WeekStart),
    locale: user?.language
      ? toLocaleFromLanguage(user.language)
      : (typeof navigator !== 'undefined' ? navigator.language : undefined),
  };
}
