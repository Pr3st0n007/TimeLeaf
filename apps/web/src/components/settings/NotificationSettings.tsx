'use client';

import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { useI18n } from '@/lib/useI18n';

type PushCategory =
  | 'new_event'
  | 'event_update'
  | 'calendar_invite'
  | 'reminder'
  | 'task_assignment'
  | 'event_activity'
  | 'calendar_membership';

interface NotificationPreferences {
  push: Record<PushCategory, boolean>;
}

const CATEGORIES: { key: PushCategory; label: string }[] = [
  { key: 'new_event', label: 'notifications.newEvents' },
  { key: 'event_update', label: 'notifications.eventChanges' },
  { key: 'calendar_invite', label: 'notifications.calendarInvites' },
  { key: 'reminder', label: 'notifications.reminders' },
  { key: 'task_assignment', label: 'notifications.taskAssignments' },
  { key: 'event_activity', label: 'notifications.eventActivitySettings' },
  { key: 'calendar_membership', label: 'notifications.membershipChanges' },
];

const queryKey = ['notifications', 'preferences'] as const;

export function NotificationSettings() {
  const { tr } = useI18n();
  const queryClient = useQueryClient();
  const { data, isLoading, isError } = useQuery({
    queryKey,
    queryFn: async () => {
      const response = await getApiClient().get<NotificationPreferences>('/api/v1/notifications/preferences');
      if (response.error || !response.data) throw new Error(response.error?.message ?? 'Unable to load preferences');
      return response.data;
    },
  });
  const save = useMutation({
    mutationFn: async (preferences: NotificationPreferences) => {
      const response = await getApiClient().put<NotificationPreferences>('/api/v1/notifications/preferences', preferences);
      if (response.error || !response.data) throw new Error(response.error?.message ?? 'Unable to save preferences');
      return response.data;
    },
    onSuccess: (preferences) => queryClient.setQueryData(queryKey, preferences),
  });

  const preferences = data?.push;
  return (
    <section aria-labelledby="notification-settings-title" className="max-w-3xl space-y-4">
      <div>
        <h2 id="notification-settings-title" className="text-lg font-semibold text-gray-800">
          {tr('notifications.settingsTitle')}
        </h2>
        <p className="mt-1 text-sm text-gray-600">{tr('notifications.settingsDescription')}</p>
      </div>
      {isLoading && <p role="status" className="text-sm text-gray-600">{tr('reminders.loading')}</p>}
      {isError && <p role="alert" className="text-sm text-red-700">{tr('notifications.settingsLoadError')}</p>}
      {preferences && (
        <div className="divide-y divide-gray-200 rounded-lg border border-gray-200 bg-white">
          {CATEGORIES.map(({ key, label }) => (
            <label key={key} className="flex min-h-12 cursor-pointer items-center justify-between gap-4 px-4 py-3">
              <span className="text-sm text-gray-800">{tr(label)}</span>
              <input
                type="checkbox"
                role="switch"
                checked={preferences[key]}
                disabled={save.isPending}
                aria-label={tr(label)}
                onChange={(event) => save.mutate({ push: { ...preferences, [key]: event.target.checked } })}
                className="size-5 accent-green-700"
              />
            </label>
          ))}
        </div>
      )}
      {save.isError && <p role="alert" className="text-sm text-red-700">{tr('notifications.settingsSaveError')}</p>}
      {save.isSuccess && <p role="status" className="text-sm text-green-800">{tr('notifications.settingsSaved')}</p>}
    </section>
  );
}
