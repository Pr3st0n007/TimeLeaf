'use client';
import Link from 'next/link';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { useState } from 'react';
import { CalendarAdminSheet } from './CalendarAdminSheet';
import { InviteInbox } from '../members/InviteInbox';
import { useCalendarVisibilityStore } from "@/store/calendar-visibility.store";
import { useI18n } from '@/lib/useI18n';
import { colorForDisplay } from '@/lib/colors';
import { useEffect, useRef } from 'react';
import { useAuthStore } from '@/store/auth.store';
import { isNotificationUuid, NOTIFICATION_OPENED_EVENT } from '@/lib/notification-navigation';

interface Calendar {
  id: string;
  name: string;
  color: string;
  owner_id: string;
  role?: 'owner' | 'member' | 'reader';
}

export function CalendarSidebar() {
  const { tr } = useI18n();
  const queryClient = useQueryClient();
  const user = useAuthStore((state) => state.user);
  const visibility = useCalendarVisibilityStore((state) => state.visibility);
  const toggleVisibility = useCalendarVisibilityStore((state) => state.toggle);
  const [adminCalendar, setAdminCalendar] = useState<Calendar | null>(null);
  const [showInvites, setShowInvites] = useState(false);
  const [notificationError, setNotificationError] = useState<string | null>(null);
  const [inviteNotification, setInviteNotification] = useState<{ id: string; ownerUserId: string; inviteId: string } | null>(null);
  const openedNotifications = useRef(new Set<string>());

  const { data: calRes } = useQuery({
    queryKey: ['calendars'],
    queryFn: () => getApiClient().get<Calendar[]>('/api/v1/calendars'),
  });

  const { data: invitesRes, isLoading: invitesLoading } = useQuery({
    queryKey: ['calendars', 'invites', 'pending'],
    queryFn: () =>
       getApiClient().get<{ items: { id: string; calendar_id: string; calendar_name: string; calendar_color: string }[] }>(
        '/api/v1/calendars/invites/pending',
      ),
  });

  const calendars = calRes?.data ?? [];
  const pendingCount = invitesRes?.data?.items?.length ?? 0;
  const pendingInvites = invitesRes?.data?.items ?? [];

  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    const inviteId = params.get('notificationInvite');
    const calendarId = params.get('notificationCalendar');
    const notificationId = params.get('notificationId');
    const ownerUserId = params.get('notificationUser');
    if (!notificationId || !ownerUserId || !user?.id) return;
    if (ownerUserId !== user.id) {
      setNotificationError(tr('notifications.accountMismatch'));
      window.history.replaceState(null, '', '/calendar');
      return;
    }

    if (inviteId) {
      if (!calendarId || ![inviteId, calendarId, notificationId, ownerUserId].every(isNotificationUuid)) {
        setNotificationError(tr('notifications.targetUnavailable'));
        window.history.replaceState(null, '', '/calendar');
        return;
      }
      if (invitesLoading) return;
      const invite = pendingInvites.find((item) => item.id === inviteId && item.calendar_id === calendarId);
      if (!invite) {
        setNotificationError(tr('notifications.targetUnavailable'));
        window.history.replaceState(null, '', '/calendar');
        try {
          sessionStorage.removeItem('timeleaf.pending-notification-navigation');
        } catch {
          // Ignore unavailable browser storage.
        }
        return;
      }
      setInviteNotification({ id: notificationId, ownerUserId, inviteId });
      setShowInvites(true);
      window.history.replaceState(null, '', '/calendar');
      return;
    }

    if (calendarId) {
      if (![calendarId, notificationId, ownerUserId].every(isNotificationUuid)) {
        setNotificationError(tr('notifications.targetUnavailable'));
        window.history.replaceState(null, '', '/calendar');
        return;
      }
      if (!calRes) return;
      if (!calendars.some((calendar) => calendar.id === calendarId)) {
        setNotificationError(tr('notifications.targetUnavailable'));
        window.history.replaceState(null, '', '/calendar');
        return;
      }
      const key = `calendar:${notificationId}`;
      if (!openedNotifications.current.has(key)) {
        openedNotifications.current.add(key);
        window.dispatchEvent(new CustomEvent(NOTIFICATION_OPENED_EVENT, {
          detail: { notificationId, ownerUserId },
        }));
      }
      window.history.replaceState(null, '', '/calendar');
    }
  }, [calRes, calendars, invitesLoading, pendingInvites, tr, user?.id]);

  useEffect(() => {
    if (!inviteNotification || !showInvites ||
        !pendingInvites.some((invite) => invite.id === inviteNotification.inviteId) ||
        useAuthStore.getState().user?.id !== inviteNotification.ownerUserId ||
        openedNotifications.current.has(inviteNotification.id)) return;
    openedNotifications.current.add(inviteNotification.id);
    window.dispatchEvent(new CustomEvent(NOTIFICATION_OPENED_EVENT, {
      detail: { notificationId: inviteNotification.id, ownerUserId: inviteNotification.ownerUserId },
    }));
    setInviteNotification(null);
  }, [inviteNotification, pendingInvites, showInvites]);

  function isVisible(id: string) {
    return visibility[id] !== false;
  }


  return (
    <>
      <aside className="w-56 border-r border-gray-200 bg-white flex flex-col overflow-y-auto shrink-0">
        <div className="p-4">
          <div className="flex items-center justify-between mb-2">
            <span className="text-xs font-semibold text-gray-500 uppercase tracking-wider">{tr('calendarSidebar.myCalendars')}</span>
            <Link href="/settings" className="text-green-600 hover:text-green-700 text-lg leading-none" title={tr('calendarSidebar.newCalendar')}>+</Link>
          </div>

          <ul className="space-y-0.5">
            {calendars.map((cal) => (
              <li key={cal.id} className="flex items-center gap-2 group">
                <button
                  onClick={() => toggleVisibility(cal.id)}
                  className="flex items-center gap-2 flex-1 text-left px-2 py-1.5 rounded hover:bg-gray-50 text-sm"
                >
                  <span
                    className="w-3 h-3 rounded-full shrink-0 border"
                    style={{
                      backgroundColor: isVisible(cal.id) ? colorForDisplay(cal.color) : 'transparent',
                      borderColor: cal.color,
                    }}
                  />
                  <span className="truncate text-gray-700">{cal.name}</span>
                </button>
                <button
                  onClick={() => setAdminCalendar(cal)}
                  className="opacity-0 group-hover:opacity-100 p-1 text-gray-400 hover:text-gray-600 transition-opacity"
                  title={tr('calendarSidebar.calendarSettings')}
                >
                  ⚙️
                </button>
              </li>
            ))}
          </ul>
          {notificationError && <p role="alert" className="mt-3 text-xs text-amber-800">{notificationError}</p>}

          {pendingCount > 0 && (
            <button
              onClick={() => setShowInvites(true)}
              className="mt-4 w-full flex items-center justify-between px-2 py-1.5 rounded bg-amber-50 border border-amber-200 hover:bg-amber-100 text-sm"
            >
              <span className="text-amber-800">{tr('calendarSidebar.pendingInvites')}</span>
              <span className="bg-amber-500 text-white text-xs rounded-full w-5 h-5 flex items-center justify-center">
                {pendingCount}
              </span>
            </button>
          )}
        </div>
      </aside>

      {adminCalendar && (
        <CalendarAdminSheet
          calendar={adminCalendar}
          onClose={() => {
            setAdminCalendar(null);
            queryClient.invalidateQueries({ queryKey: ['calendars'] });
          }}
        />
      )}

      {showInvites && (
        <InviteInbox
          invites={invitesRes?.data?.items ?? []}
          onClose={() => {
            setShowInvites(false);
            queryClient.invalidateQueries({ queryKey: ['calendars'] });
            queryClient.invalidateQueries({ queryKey: ['calendars', 'invites', 'pending'] });
          }}
        />
      )}
    </>
  );
}
