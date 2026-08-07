'use client';

import type { AppLanguage } from '@/lib/i18n';
import { t } from '@/lib/i18n';

interface LanguageSelectProps {
  language: AppLanguage;
  onChange: (language: AppLanguage) => void;
  id?: string;
  className?: string;
}

export function LanguageSelect({ language, onChange, id = 'language', className = '' }: LanguageSelectProps) {
  return (
    <div className={className}>
      <label htmlFor={id} className="block text-sm font-medium text-gray-700 mb-1">
        {t(language, 'language.label')}
      </label>
      <select
        id={id}
        value={language}
        onChange={(e) => onChange(e.target.value as AppLanguage)}
        className="w-full border border-gray-300 rounded px-3 py-2 text-sm focus:outline-none focus:ring-2 focus:ring-green-500"
      >
        <option value="en">{t(language, 'language.en')}</option>
        <option value="de">{t(language, 'language.de')}</option>
        <option value="es">{t(language, 'language.es')}</option>
      </select>
    </div>
  );
}
