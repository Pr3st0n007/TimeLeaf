'use client';

import { ProfileSettings } from '@/components/settings/ProfileSettings';
import { CalendarSettings } from '@/components/settings/CalendarSettings';
import { AdminSettingsSection } from '@/components/settings/AdminSettingsSection';
import { useI18n } from '@/lib/useI18n';
import { PeopleSettings } from '@/components/settings/PeopleSettings';

export default function SettingsPage() {
  const { tr } = useI18n();

  return (
    <div className="max-w-5xl mx-auto space-y-8">
      <h1 className="text-2xl font-bold text-gray-800">{tr('page.settings')}</h1>
      <ProfileSettings />
      <PeopleSettings />
      <CalendarSettings />
      <AdminSettingsSection />
    </div>
  );
}
