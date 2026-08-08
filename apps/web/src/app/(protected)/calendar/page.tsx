'use client';

import { CalendarClient } from '@/components/CalendarClient';
import { useI18n } from '@/lib/useI18n';

export default function CalendarPage() {
  const { tr } = useI18n();

  return (
    <div>
      <h1 className="text-2xl font-bold mb-4 text-gray-800">{tr('page.calendar')}</h1>
      <CalendarClient />
    </div>
  );
}
