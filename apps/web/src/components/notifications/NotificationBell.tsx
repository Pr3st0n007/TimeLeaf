'use client';
import { useCallback, useEffect, useState } from 'react';
import { useInfiniteQuery, useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { formatDateTime } from '@/lib/formatting';
import { usePreferences } from '@/lib/usePreferences';
import { useI18n } from '@/lib/useI18n';
import { useAuthStore } from '@/store/auth.store';
import {
  NOTIFICATION_OPENED_EVENT,
  resolveNotificationDestination,
  type NotificationNavigationInput,
} from '@/lib/notification-navigation';
import { Bell, Check, Clock } from 'lucide-react';

interface Notification extends NotificationNavigationInput {
  read_at: string | null;
  created_at: string;
  calendar_reminder?: boolean;
  confirmed_at?: string | null;
  next_reminder_at?: string | null;
}

interface NotificationPage {
  items: Notification[];
  next_cursor: string | null;
}

interface PendingInvite {
  id: string;
  calendar_id: string;
}

interface PendingNavigation {
  ownerUserId: string;
  notificationId: string;
  url: string;
}

const PENDING_READS_KEY = 'timeleaf.pending-notification-reads';
const PENDING_NAVIGATION_KEY = 'timeleaf.pending-notification-navigation';

function readPendingReads(ownerUserId: string): string[] {
  try {
    const stored = JSON.parse(sessionStorage.getItem(PENDING_READS_KEY) ?? '{}') as Record<string, unknown>;
    const ids = stored[ownerUserId];
    return Array.isArray(ids) ? ids.filter((id): id is string => typeof id === 'string') : [];
  } catch {
    return [];
  }
}

function savePendingReads(ownerUserId: string, ids: string[]) {
  try {
    const stored = JSON.parse(sessionStorage.getItem(PENDING_READS_KEY) ?? '{}') as Record<string, unknown>;
    if (ids.length) stored[ownerUserId] = [...new Set(ids)];
    else delete stored[ownerUserId];
    sessionStorage.setItem(PENDING_READS_KEY, JSON.stringify(stored));
  } catch {
    // The visible retry action remains available if browser storage is disabled.
  }
}

function responseData<T>(response: { data?: T | null; error?: { message: string } | null }): NonNullable<T> {
  const data = response.data;
  if (response.error || data == null) {
    throw new Error(response.error?.message ?? 'Notification target unavailable');
  }
  return data as NonNullable<T>;
}

function isRecurringEvent(event: { recurrence_rule?: string | null; parent_event_id?: string | null }) {
  return Boolean(event.recurrence_rule || event.parent_event_id);
}

export function NotificationBell() {
  const [open, setOpen] = useState(false);
  const [openingId, setOpeningId] = useState<string | null>(null);
  const [openError, setOpenError] = useState<string | null>(null);
  const [readError, setReadError] = useState(false);
  const queryClient = useQueryClient();
  const prefs = usePreferences();
  const user = useAuthStore((state) => state.user);
  const { tr } = useI18n();

  const { data: countRes } = useQuery({
    queryKey: ['notifications', 'unread-count'],
    queryFn: () => getApiClient().get<{ count: number }>('/api/v1/notifications/unread-count'),
    refetchInterval: 30_000,
  });

  const notificationQuery = useInfiniteQuery({
    queryKey: ['notifications', 'history'],
    queryFn: ({ pageParam }) => {
      const params = new URLSearchParams({ limit: '50' });
      if (pageParam) params.set('cursor', pageParam);
      return getApiClient().get<NotificationPage>(`/api/v1/notifications?${params.toString()}`);
    },
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (lastPage) => lastPage.data?.next_cursor ?? undefined,
    enabled: open,
    refetchInterval: open ? 30_000 : false,
  });

  const markReadMut = useMutation({
    mutationFn: async ({ id, ownerUserId }: { id: string; ownerUserId: string }) => {
      if (useAuthStore.getState().user?.id !== ownerUserId) throw new Error('Account changed');
      const response = await getApiClient().patch(`/api/v1/notifications/${id}/read`, {});
      if (response.error) throw new Error(response.error.message);
      return { id, ownerUserId };
    },
    retry: 2,
    onSuccess: ({ id, ownerUserId }) => {
      savePendingReads(ownerUserId, readPendingReads(ownerUserId).filter((pendingId) => pendingId !== id));
      setReadError(false);
      queryClient.invalidateQueries({ queryKey: ['notifications'] });
      queryClient.invalidateQueries({ queryKey: ['notifications', 'unread-count'] });
    },
    onError: () => setReadError(true),
  });

  const retryPendingReads = useCallback(() => {
    if (!user?.id) return;
    for (const id of readPendingReads(user.id)) markReadMut.mutate({ id, ownerUserId: user.id });
  }, [markReadMut.mutate, user?.id]);

  useEffect(() => {
    retryPendingReads();
    window.addEventListener('online', retryPendingReads);
    return () => window.removeEventListener('online', retryPendingReads);
  }, [retryPendingReads]);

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
  const notifications = notificationQuery.data?.pages.flatMap((page) => page.data?.items ?? []) ?? [];

  const onOpened = useCallback((event: Event) => {
    const detail = (event as CustomEvent<{ notificationId: string; ownerUserId: string }>).detail;
    if (!detail || detail.ownerUserId !== useAuthStore.getState().user?.id) return;
    savePendingReads(detail.ownerUserId, [...readPendingReads(detail.ownerUserId), detail.notificationId]);
    markReadMut.mutate({ id: detail.notificationId, ownerUserId: detail.ownerUserId });
    try {
      const pending = JSON.parse(sessionStorage.getItem(PENDING_NAVIGATION_KEY) ?? 'null') as PendingNavigation | null;
      if (pending?.notificationId === detail.notificationId) sessionStorage.removeItem(PENDING_NAVIGATION_KEY);
    } catch {
      // Ignore unavailable browser storage.
    }
    setOpen(false);
  }, [markReadMut.mutate]);

  useEffect(() => {
    window.addEventListener(NOTIFICATION_OPENED_EVENT, onOpened);
    return () => window.removeEventListener(NOTIFICATION_OPENED_EVENT, onOpened);
  }, [onOpened]);

  async function openNotification(notification: Notification) {
    if (document.querySelector('[data-notification-navigation-guard="true"]') &&
        !window.confirm(tr('notifications.discardChanges'))) return;
    setOpenError(null);
    const destination = resolveNotificationDestination(notification, user?.id);
    if (!destination) {
      setOpenError(notification.user_id !== user?.id ? tr('notifications.accountMismatch') : tr('notifications.targetUnavailable'));
      return;
    }
    setOpeningId(notification.id);
    const pending: PendingNavigation = {
      ownerUserId: user!.id,
      notificationId: notification.id,
      url: destination.url,
    };
    try {
      sessionStorage.setItem(PENDING_NAVIGATION_KEY, JSON.stringify(pending));
      if (destination.kind === 'event') {
        const event = responseData(await getApiClient().get<{
          id: string;
          calendar_id: string;
          start_at: string;
          end_at: string;
          recurrence_rule?: string | null;
          parent_event_id?: string | null;
        }>(`/api/v1/events/${destination.targetId}`));
        if (destination.occurrenceStart) {
          const end = new Date(new Date(destination.occurrenceStart).getTime() + 24 * 60 * 60_000).toISOString();
          const params = new URLSearchParams({
            calendar_id: event.calendar_id,
            start: destination.occurrenceStart,
            end,
          });
          const occurrences = responseData(await getApiClient().get<{ id: string; start_at: string }[]>(
            `/api/v1/events?${params.toString()}`,
          ));
          const exact = occurrences.some((item) =>
            item.id === destination.targetId && new Date(item.start_at).toISOString() === destination.occurrenceStart);
          if (!exact) {
            if (!isRecurringEvent(event)) throw new Error('Event occurrence unavailable');
            const paramsForSeries = new URL(destination.url, window.location.origin);
            paramsForSeries.searchParams.set('seriesFallback', '1');
            destination.url = `${paramsForSeries.pathname}${paramsForSeries.search}`;
            pending.url = destination.url;
            sessionStorage.setItem(PENDING_NAVIGATION_KEY, JSON.stringify(pending));
          }
        }
      } else if (destination.kind === 'task') {
        responseData(await getApiClient().get(`/api/v1/tasks/${destination.targetId}`));
      } else if (destination.kind === 'invite') {
        const invites = responseData(await getApiClient().get<{ items: PendingInvite[] }>('/api/v1/calendars/invites/pending'));
        if (!invites.items.some((invite) => invite.id === destination.inviteId && invite.calendar_id === destination.targetId)) {
          throw new Error('Invitation is no longer pending');
        }
      } else {
        const calendars = responseData(await getApiClient().get<{ id: string }[]>('/api/v1/calendars'));
        if (!calendars.some((calendar) => calendar.id === destination.targetId)) throw new Error('Calendar unavailable');
      }

      if (useAuthStore.getState().user?.id !== pending.ownerUserId) throw new Error('Account changed');
      window.location.assign(destination.url);
    } catch {
      if (useAuthStore.getState().user?.id === pending.ownerUserId) {
        setOpenError(tr('notifications.targetUnavailable'));
        try {
          sessionStorage.removeItem(PENDING_NAVIGATION_KEY);
        } catch {
          // Ignore unavailable browser storage.
        }
      }
    } finally {
      setOpeningId(null);
    }
  }

  function getLabel(n: Notification) {
    switch (n.type) {
      case 'invite':
      case 'calendar_invite': return tr('notifications.invite');
      case 'reminder': return tr('notifications.reminder');
      case 'new_event': return tr('notifications.newEvent');
      case 'event_update':
      case 'update': return tr('notifications.eventUpdate');
      case 'task_assignment': return tr('notifications.taskAssignment');
      case 'event_activity': return tr('notifications.eventActivity');
      case 'calendar_membership': return tr('notifications.membershipChange');
      case 'event_unavailable': return tr('notifications.unavailable');
      default: return tr('notifications.update');
    }
  }

  return (
    <div className="relative">
      <button
        onClick={() => setOpen((o) => !o)}
        className="relative p-2 text-gray-500 hover:text-gray-700 focus:outline-none"
        aria-label={tr('notifications.label')}
        aria-describedby={unread > 0 ? 'notification-unread-description' : undefined}
      >
        <Bell size={20} />
        {unread > 0 && (
          <span
            data-testid="notification-unread-dot"
            aria-hidden="true"
            className="absolute top-0.5 right-0.5 h-2.5 w-2.5 rounded-full bg-red-600 ring-2 ring-white"
          />
        )}
      </button>
      {unread > 0 && (
        <span id="notification-unread-description" className="sr-only">
          {tr('notifications.unreadLabel')}
        </span>
      )}

      {open && (
        <div className="absolute right-0 mt-2 w-80 max-w-[calc(100vw-1rem)] bg-white border border-gray-200 rounded-lg shadow-xl z-50 overflow-hidden">
          <div className="px-4 py-3 border-b border-gray-100 flex items-center justify-between">
            <span className="font-semibold text-gray-800 text-sm">{tr('notifications.label')}</span>
            {unread > 0 && (
              <button onClick={() => markAllMut.mutate()} className="text-xs text-green-600 hover:text-green-700">
                {tr('notifications.markAllRead')}
              </button>
            )}
          </div>

          <div className="max-h-72 overflow-y-auto">
            {(openError || readError || action.isError) && (
              <div role="alert" className="px-4 py-2 text-sm text-red-600">
                <p>{openError ?? (readError ? tr('notifications.readSyncFailed') : tr('reminders.failed'))}</p>
                {readError && user?.id && (
                  <button onClick={retryPendingReads} className="mt-1 underline">{tr('notifications.retry')}</button>
                )}
              </div>
            )}
            {notifications.length === 0 && (
              <p className="text-gray-400 text-sm text-center py-8">{tr('notifications.none')}</p>
            )}
            {notifications.map((n) => (
              <div key={n.id} className={`px-4 py-3 border-b border-gray-50 ${!n.read_at ? 'bg-green-50' : ''}`}>
                {n.type === 'event_unavailable' ? (
                  <div className="flex items-start gap-2">
                    <span aria-hidden="true" className="text-base">🔔</span>
                    <span className="min-w-0 flex-1 text-sm text-gray-700">
                      <span className="block">{tr('notifications.unavailable')}</span>
                      {(n.payload.recurrence_scope === 'series' || n.payload.recurrence_scope === 'occurrence') && (
                        <span className="mt-1 block text-xs text-gray-500">
                          {tr(n.payload.recurrence_scope === 'series' ? 'notifications.series' : 'notifications.occurrence')}
                        </span>
                      )}
                      {n.payload.recurrence_scope === 'this_and_future' && (
                        <span className="mt-1 block text-xs text-gray-500">{tr('notifications.thisAndFuture')}</span>
                      )}
                    </span>
                    {!n.read_at && (
                      <button
                        type="button"
                        onClick={() => user?.id && markReadMut.mutate({ id: n.id, ownerUserId: user.id })}
                        className="min-h-11 px-2 text-xs text-green-800 underline"
                      >{tr('notifications.markRead')}</button>
                    )}
                  </div>
                ) : n.target_unavailable ? (
                  <div className="flex items-start gap-2">
                    <span aria-hidden="true" className="text-base">🔔</span>
                    <span className="min-w-0 flex-1 text-sm text-gray-700">
                      <span className="block font-medium">{getLabel(n)}</span>
                      <span className="mt-0.5 block text-xs text-gray-400">
                        {formatDateTime(n.created_at, prefs)}
                      </span>
                    </span>
                    {!n.read_at && (
                      <button
                        type="button"
                        onClick={() => user?.id && markReadMut.mutate({ id: n.id, ownerUserId: user.id })}
                        className="min-h-11 px-2 text-xs text-green-800 underline"
                      >{tr('notifications.markRead')}</button>
                    )}
                  </div>
                ) : (
                <button
                  type="button"
                  disabled={openingId === n.id}
                  onClick={() => void openNotification(n)}
                  className="flex w-full items-start gap-2 text-left hover:bg-gray-50 disabled:opacity-60"
                >
                  <span aria-hidden="true" className="text-base">{n.type === 'invite' || n.type === 'calendar_invite' ? '📨' : n.type === 'reminder' ? '⏰' : '🔔'}</span>
                  <span className="flex-1 min-w-0">
                    <span className="block text-sm font-medium text-gray-800">{getLabel(n)}</span>
                    {typeof n.payload.title === 'string' && <span className="block break-words text-sm text-gray-700">{n.payload.title}</span>}
                    <span className="mt-0.5 block text-xs text-gray-400">
                      {formatDateTime(
                        n.occurrence_start ?? (typeof n.payload.occurrence_start === 'string' ? n.payload.occurrence_start : n.created_at),
                        prefs,
                      )}
                    </span>
                    {(n.payload.recurrence_scope === 'series' || n.payload.recurrence_scope === 'occurrence') && (
                      <span className="mt-1 block text-xs text-gray-500">
                        {tr(n.payload.recurrence_scope === 'series' ? 'notifications.series' : 'notifications.occurrence')}
                      </span>
                    )}
                    {n.payload.recurrence_scope === 'this_and_future' && (
                      <span className="mt-1 block text-xs text-gray-500">{tr('notifications.thisAndFuture')}</span>
                    )}
                    {n.reference_type === 'event' && typeof n.payload.participant === 'boolean' && (
                      <span className="mt-1 block text-xs text-gray-500">
                        {n.payload.participant ? tr('notifications.participant') : tr('notifications.viewer')}
                        {typeof n.payload.response_status === 'string' && (
                          <> · {tr('notifications.responseStatus')}: {tr(`notifications.response.${n.payload.response_status}`)}</>
                        )}
                      </span>
                    )}
                  </span>
                  {!n.read_at && <span className="mt-1.5 h-2 w-2 shrink-0 rounded-full bg-green-500" />}
                </button>
                )}
                {n.calendar_reminder && !n.target_unavailable && (n.confirmed_at ? <p className="mt-2 text-xs text-green-700">{tr('reminders.confirmed')}</p> :
                  <div className="mt-2 flex flex-wrap items-center gap-2">
                    <button disabled={action.isPending} onClick={() => action.mutate({ id: n.id })} className="inline-flex items-center gap-1 rounded bg-green-700 px-2 py-1.5 text-xs text-white disabled:opacity-50"><Check size={14} />{tr('reminders.confirm')}</button>
                    <label className="flex items-center gap-1 text-xs text-gray-600"><Clock size={14} aria-hidden="true" />
                      <select aria-label={tr('reminders.snooze')} value="" disabled={action.isPending} onChange={(event) => { if (event.target.value) action.mutate({ id: n.id, minutes: Number(event.target.value) }); }} className="max-w-full rounded border border-gray-300 bg-white px-1 py-1.5">
                        <option value="">{tr('reminders.snooze')}</option><option value={60}>{tr('reminders.inHour')}</option><option value={1440}>{tr('reminders.inDay')}</option><option value={10080}>{tr('reminders.inWeek')}</option>
                      </select>
                    </label>
                    {n.next_reminder_at && <p className="w-full text-xs text-gray-500">{tr('reminders.next')} {formatDateTime(n.next_reminder_at, prefs)}</p>}
                  </div>)}
              </div>
            ))}
            {notificationQuery.hasNextPage && (
              <div className="p-3 text-center">
                <button
                  type="button"
                  onClick={() => void notificationQuery.fetchNextPage()}
                  disabled={notificationQuery.isFetchingNextPage}
                  className="min-h-11 px-3 text-sm text-green-800 underline disabled:opacity-60"
                >{notificationQuery.isFetchingNextPage ? tr('reminders.loading') : tr('notifications.loadMore')}</button>
              </div>
            )}
          </div>

          <div className="px-4 py-2 border-t border-gray-100">
            <button onClick={() => setOpen(false)} className="w-full text-center text-xs text-gray-500 hover:text-gray-700">
              {tr('notifications.close')}
            </button>
          </div>
        </div>
      )}
    </div>
  );
}
