import { ProfileSettings } from '@/components/settings/ProfileSettings';
import { CalendarSettings } from '@/components/settings/CalendarSettings';
import { AdminSettingsSection } from '@/components/settings/AdminSettingsSection';

export default function SettingsPage() {
  return (
    <div className="max-w-2xl mx-auto space-y-8">
      <h1 className="text-2xl font-bold text-gray-800">Settings</h1>
      <ProfileSettings />
      <CalendarSettings />
      <AdminSettingsSection />
    </div>
  );
}
