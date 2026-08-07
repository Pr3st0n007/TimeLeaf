'use client';

import { useAuthStore } from '@/store/auth.store';
import { resolveLanguage, t } from '@/lib/i18n';

export function useI18n() {
  const preferred = useAuthStore((state) => state.user?.language);
  const language = resolveLanguage(preferred);

  return {
    language,
    tr: (key: string) => t(language, key),
  };
}
