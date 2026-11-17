'use client';

import { useSyncExternalStore } from 'react';
import { Bell, CalendarDays, ShieldCheck, UserRound, UsersRound } from 'lucide-react';
import { ProfileSettings } from '@/components/settings/ProfileSettings';
import { CalendarSettings } from '@/components/settings/CalendarSettings';
import { AdminSettingsSection } from '@/components/settings/AdminSettingsSection';
import { useI18n } from '@/lib/useI18n';
import { PeopleSettings } from '@/components/settings/PeopleSettings';
import { useAuthStore } from '@/store/auth.store';
import { NotificationSettings } from '@/components/settings/NotificationSettings';

function subscribeToSection(onChange: () => void) {
  window.addEventListener('hashchange', onChange);
  window.addEventListener('popstate', onChange);
  return () => {
    window.removeEventListener('hashchange', onChange);
    window.removeEventListener('popstate', onChange);
  };
}

const getSection = () => window.location.hash.slice(1);
const getServerSection = () => 'account-settings';

export default function SettingsPage() {
  const { tr } = useI18n();
  const isAdmin = useAuthStore((state) => state.user?.is_admin);
  const section = useSyncExternalStore(subscribeToSection, getSection, getServerSection);
  const tabs = [
    { id: 'account-settings', label: 'Account', icon: UserRound, content: <ProfileSettings /> },
    { id: 'people-settings', label: 'People and groups', icon: UsersRound, content: <PeopleSettings /> },
    { id: 'calendar-settings', label: 'Calendars', icon: CalendarDays, content: <div role="region" aria-label="Calendar settings"><CalendarSettings /></div> },
    { id: 'notification-settings', label: tr('notifications.settingsTitle'), icon: Bell, content: <NotificationSettings /> },
    ...(isAdmin ? [{ id: 'admin-settings', label: 'Admin', icon: ShieldCheck, content: <AdminSettingsSection /> }] : []),
  ];
  const activeSection = tabs.some((tab) => tab.id === section) ? section : 'account-settings';
  const selectSection = (id: string) => {
    window.history.pushState(null, '', `#${id}`);
    window.dispatchEvent(new HashChangeEvent('hashchange'));
  };

  return (
    <div className="max-w-5xl mx-auto space-y-6">
      <h1 className="text-2xl font-bold text-gray-800">{tr('page.settings')}</h1>
      <div role="tablist" aria-label="Settings sections" className="flex flex-wrap gap-x-4 gap-y-1 border-b border-gray-200">
        {tabs.map((tab, index) => (
          <button key={tab.id} type="button" role="tab" id={`${tab.id}-tab`}
            aria-controls={`${tab.id}-panel`} aria-selected={activeSection === tab.id}
            tabIndex={activeSection === tab.id ? 0 : -1}
            className={`inline-flex min-h-11 items-center gap-2 border-b-2 px-1 py-3 text-sm font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-green-700 ${activeSection === tab.id ? 'border-green-700 text-green-800' : 'border-transparent text-gray-600 hover:text-gray-900'}`}
            onClick={() => selectSection(tab.id)}
            onKeyDown={(event) => {
              const nextIndex = event.key === 'ArrowRight' ? (index + 1) % tabs.length
                : event.key === 'ArrowLeft' ? (index - 1 + tabs.length) % tabs.length
                  : event.key === 'Home' ? 0 : event.key === 'End' ? tabs.length - 1 : null;
              if (nextIndex === null) return;
              event.preventDefault();
              selectSection(tabs[nextIndex].id);
              document.getElementById(`${tabs[nextIndex].id}-tab`)?.focus();
            }}
          ><tab.icon aria-hidden="true" className="size-4 shrink-0" />{tab.label}</button>
        ))}
      </div>
      {tabs.map((tab) => (
        <div key={tab.id} id={`${tab.id}-panel`} role="tabpanel" aria-labelledby={`${tab.id}-tab`}
          hidden={activeSection !== tab.id} tabIndex={0}>
          {tab.content}
        </div>
      ))}
    </div>
  );
}
