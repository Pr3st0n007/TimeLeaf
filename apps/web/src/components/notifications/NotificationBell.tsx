'use client';
import { useState } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { formatDateTime } from '@/lib/formatting';
import { usePreferences } from '@/lib/usePreferences';
import { useI18n } from '@/lib/useI18n';

interface Notification {
  id: string;
  type: string;
  reference_type: string;
  read_at: string | null;
  created_at: string;
  payload: Record<string, unknown>;
}

export function NotificationBell() {
  const [open, setOpen] = useState(false);
  const queryClient = useQueryClient();
  const prefs = usePreferences();
  const { tr } = useI18n();

  const { data: countRes } = useQuery({
    queryKey: ['notifications', 'unread-count'],
    queryFn: () => getApiClient().get<{ count: number }>('/api/v1/notifications/unread-count'),
    refetchInterval: 30_000,
  });

  const { data: notifRes } = useQuery({
    queryKey: ['notifications'],
    queryFn: () => getApiClient().get<Notification[]>('/api/v1/notifications'),
    enabled: open,
  });

  const markReadMut = useMutation({
    mutationFn: (id: string) => getApiClient().patch(`/api/v1/notifications/${id}/read`, {}),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['notifications'] });
      queryClient.invalidateQueries({ queryKey: ['notifications', 'unread-count'] });
    },
  });

  const markAllMut = useMutation({
    mutationFn: () => getApiClient().post('/api/v1/notifications/read-all', {}),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['notifications'] });
      queryClient.invalidateQueries({ queryKey: ['notifications', 'unread-count'] });
    },
  });

  const unread = countRes?.data?.count ?? 0;
  const notifications = notifRes?.data ?? [];

  function getLabel(n: Notification) {
    if (n.type === 'invite') return tr('notifications.invite');
    if (n.type === 'reminder') return tr('notifications.reminder');
    return tr('notifications.update');
  }

  return (
    <div className="relative">
      <button
        onClick={() => setOpen((o) => !o)}
        className="relative p-2 text-gray-500 hover:text-gray-700 focus:outline-none"
        aria-label={tr('notifications.label')}
      >
        🔔
        {unread > 0 && (
          <span className="absolute top-0.5 right-0.5 w-4 h-4 bg-red-500 text-white text-xs rounded-full flex items-center justify-center">
            {unread > 9 ? '9+' : unread}
          </span>
        )}
      </button>

      {open && (
        <div className="absolute right-0 mt-2 w-80 bg-white border border-gray-200 rounded-xl shadow-xl z-50 overflow-hidden">
          <div className="px-4 py-3 border-b border-gray-100 flex items-center justify-between">
            <span className="font-semibold text-gray-800 text-sm">{tr('notifications.label')}</span>
            {unread > 0 && (
              <button
                onClick={() => markAllMut.mutate()}
                className="text-xs text-green-600 hover:text-green-700"
              >
                {tr('notifications.markAllRead')}
              </button>
            )}
          </div>

          <div className="max-h-72 overflow-y-auto">
            {notifications.length === 0 && (
              <p className="text-gray-400 text-sm text-center py-8">{tr('notifications.none')}</p>
            )}
            {notifications.slice(0, 20).map((n) => (
              <div
                key={n.id}
                className={`px-4 py-3 border-b border-gray-50 hover:bg-gray-50 cursor-pointer ${!n.read_at ? 'bg-green-50' : ''}`}
                onClick={() => {
                  if (!n.read_at) markReadMut.mutate(n.id);
                }}
              >
                <div className="flex items-start gap-2">
                  <span className="text-base">{n.type === 'invite' ? '📨' : n.type === 'reminder' ? '⏰' : '🔔'}</span>
                  <div className="flex-1 min-w-0">
                    <p className="text-sm font-medium text-gray-800">{getLabel(n)}</p>
                    <p className="text-xs text-gray-400 mt-0.5">
                      {formatDateTime(n.created_at, prefs)}
                    </p>
                  </div>
                  {!n.read_at && <span className="w-2 h-2 bg-green-500 rounded-full mt-1.5 shrink-0" />}
                </div>
              </div>
            ))}
          </div>

          <div className="px-4 py-2 border-t border-gray-100">
            <button
              onClick={() => setOpen(false)}
              className="text-xs text-gray-500 hover:text-gray-700 w-full text-center"
            >
              {tr('notifications.close')}
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
