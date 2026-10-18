'use client';
import { useState } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { formatDateTime } from '@/lib/formatting';
import { usePreferences } from '@/lib/usePreferences';
import { useI18n } from '@/lib/useI18n';
import { Bell, Check, Clock } from 'lucide-react';

interface Notification {
  id: string;
  type: string;
  reference_type: string;
  read_at: string | null;
  created_at: string;
  payload: Record<string, unknown>;
  calendar_reminder?: boolean;
  confirmed_at?: string | null;
  next_reminder_at?: string | null;
  occurrence_start?: string | null;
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
    refetchInterval: open ? 30_000 : false,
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
  const action = useMutation({
    mutationFn: async ({ id, minutes }: { id: string; minutes?: number }) => {
      const response = await getApiClient().post(`/api/v1/notifications/${id}/${minutes ? 'snooze' : 'confirm'}`,
        minutes ? { until: new Date(Date.now() + minutes * 60_000).toISOString() } : undefined);
      if (response.error) throw new Error(response.error.message);
    },
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['notifications'] }),
  });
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
        <Bell size={20} />
        {unread > 0 && (
          <span className="absolute top-0.5 right-0.5 w-4 h-4 bg-red-500 text-white text-xs rounded-full flex items-center justify-center">
            {unread > 9 ? '9+' : unread}
          </span>
        )}
      </button>

      {open && (
        <div className="absolute right-0 mt-2 w-80 max-w-[calc(100vw-1rem)] bg-white border border-gray-200 rounded-lg shadow-xl z-50 overflow-hidden">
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
            {action.isError && <p role="alert" className="px-4 py-2 text-sm text-red-600">{tr('reminders.failed')}</p>}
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
                    {typeof n.payload.title === 'string' && <p className="break-words text-sm text-gray-700">{n.payload.title}</p>}
                    <p className="text-xs text-gray-400 mt-0.5">
                      {formatDateTime(n.occurrence_start ?? n.created_at, prefs)}
                    </p>
                    {n.calendar_reminder && (n.confirmed_at ? <p className="text-xs text-green-700">{tr('reminders.confirmed')}</p> :
                      <div className="mt-2 flex flex-wrap items-center gap-2" onClick={(event) => event.stopPropagation()}>
                        <button disabled={action.isPending} onClick={() => action.mutate({ id: n.id })} className="inline-flex items-center gap-1 rounded bg-green-700 px-2 py-1.5 text-xs text-white disabled:opacity-50"><Check size={14} />{tr('reminders.confirm')}</button>
                        <label className="flex items-center gap-1 text-xs text-gray-600"><Clock size={14} aria-hidden="true" />
                          <select aria-label={tr('reminders.snooze')} value="" disabled={action.isPending} onChange={(event) => { if (event.target.value) action.mutate({ id: n.id, minutes: Number(event.target.value) }); }} className="max-w-full rounded border border-gray-300 bg-white px-1 py-1.5">
                            <option value="">{tr('reminders.snooze')}</option><option value={60}>{tr('reminders.inHour')}</option><option value={1440}>{tr('reminders.inDay')}</option><option value={10080}>{tr('reminders.inWeek')}</option>
                          </select>
                        </label>
                        {n.next_reminder_at && <p className="w-full text-xs text-gray-500">{tr('reminders.next')} {formatDateTime(n.next_reminder_at, prefs)}</p>}
                      </div>)}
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
