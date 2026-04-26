'use client';
import Link from 'next/link';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { getApiClient } from '@/lib/api';
import { useState } from 'react';
import { CalendarAdminSheet } from './CalendarAdminSheet';
import { InviteInbox } from '../members/InviteInbox';

interface Calendar {
  id: string;
  name: string;
  color: string;
  owner_id: string;
  role?: string;
}

interface CalendarVisibility {
  [id: string]: boolean;
}

export function CalendarSidebar() {
  const queryClient = useQueryClient();
  const [visibility, setVisibility] = useState<CalendarVisibility>({});
  const [adminCalendar, setAdminCalendar] = useState<Calendar | null>(null);
  const [showInvites, setShowInvites] = useState(false);

  const { data: calRes } = useQuery({
    queryKey: ['calendars'],
    queryFn: () => getApiClient().get<Calendar[]>('/api/v1/calendars'),
  });

  const { data: invitesRes } = useQuery({
    queryKey: ['calendars', 'invites', 'pending'],
    queryFn: () =>
      getApiClient().get<{ items: { id: string; calendar_name: string; calendar_color: string }[] }>(
        '/api/v1/calendars/invites/pending',
      ),
  });

  const calendars = calRes?.data ?? [];
  const pendingCount = invitesRes?.data?.items?.length ?? 0;

  function toggleVisibility(id: string) {
    setVisibility((prev) => ({ ...prev, [id]: prev[id] === false }));
  }

  function isVisible(id: string) {
    return visibility[id] !== false;
  }

  return (
    <>
      <aside className="w-56 border-r border-gray-200 bg-white flex flex-col overflow-y-auto shrink-0">
        <div className="p-4">
          <div className="flex items-center justify-between mb-2">
            <span className="text-xs font-semibold text-gray-500 uppercase tracking-wider">My Calendars</span>
            <Link href="/settings" className="text-green-600 hover:text-green-700 text-lg leading-none" title="New calendar">+</Link>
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
                      backgroundColor: isVisible(cal.id) ? cal.color : 'transparent',
                      borderColor: cal.color,
                    }}
                  />
                  <span className="truncate text-gray-700">{cal.name}</span>
                </button>
                <button
                  onClick={() => setAdminCalendar(cal)}
                  className="opacity-0 group-hover:opacity-100 p-1 text-gray-400 hover:text-gray-600 transition-opacity"
                  title="Calendar settings"
                >
                  ⚙️
                </button>
              </li>
            ))}
          </ul>

          {pendingCount > 0 && (
            <button
              onClick={() => setShowInvites(true)}
              className="mt-4 w-full flex items-center justify-between px-2 py-1.5 rounded bg-amber-50 border border-amber-200 hover:bg-amber-100 text-sm"
            >
              <span className="text-amber-800">Pending invites</span>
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
