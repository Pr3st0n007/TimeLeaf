'use client';
import { useEffect, useRef } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { SseClient } from '@/lib/sse-client';
import { useAuthStore } from '@/store/auth.store';

function resolveApiBase(): string {
  if (typeof window !== 'undefined') {
    return '';
  }
  return process.env.INTERNAL_API_URL || process.env.BACKEND_URL || process.env.NEXT_PUBLIC_API_URL || 'http://localhost:3000';
}

export function SyncProvider({ children }: { children: React.ReactNode }) {
  const queryClient = useQueryClient();
  const accessToken = useAuthStore((s) => s.accessToken);
  const setAccessToken = useAuthStore((s) => s.setAccessToken);
  const sseRef = useRef<SseClient | null>(null);

  const invalidateCalendarQueries = () => {
    queryClient.invalidateQueries({ queryKey: ['calendars'] });
    queryClient.invalidateQueries({ queryKey: ['calendars', 'invites', 'pending'] });
  };

  // Create the SSE client once and register message handlers
  useEffect(() => {
    const apiBase = resolveApiBase();

    const refreshFn = async (): Promise<string | null> => {
      try {
        const res = await fetch(`${apiBase}/api/v1/auth/refresh`, {
          method: 'POST',
          credentials: 'include',
        });
        if (!res.ok) return null;
        const body = await res.json() as { data?: { access_token?: string } };
        const token = body.data?.access_token ?? null;
        if (token) setAccessToken(token);
        return token;
      } catch {
        return null;
      }
    };

    const client = new SseClient(apiBase, '', { refreshAccessToken: refreshFn });
    sseRef.current = client;

    const unsubscribe = client.onMessage((message) => {
      const { type, payload } = message as { type: string; payload: Record<string, unknown> };

      if (type === 'calendar_event_updated') {
        // The events query key shape varies (e.g. ['events', 'all', startIso, endIso]),
        // so always invalidate by the top-level prefix to make sure all variants refetch.
        queryClient.invalidateQueries({ queryKey: ['events'] });
      } else if (type === 'task_updated') {
        queryClient.invalidateQueries({ queryKey: ['tasks'] });
      } else if (type === 'calendar_updated') {
        invalidateCalendarQueries();
        queryClient.invalidateQueries({ queryKey: ['events'] });
      } else if (type === 'calendar_deleted') {
        invalidateCalendarQueries();
        queryClient.invalidateQueries({ queryKey: ['events'] });
        queryClient.invalidateQueries({ queryKey: ['tasks'] });
      } else if (type === 'membership_changed') {
        invalidateCalendarQueries();
        queryClient.invalidateQueries({ queryKey: ['events'] });
        queryClient.invalidateQueries({ queryKey: ['tasks'] });
      } else if (type === 'notification_created') {
        queryClient.invalidateQueries({ queryKey: ['notifications'] });
        queryClient.invalidateQueries({ queryKey: ['notifications', 'unread-count'] });
        queryClient.invalidateQueries({ queryKey: ['calendars', 'invites', 'pending'] });
      }
    });

    return () => {
      unsubscribe();
      client.disconnect();
      sseRef.current = null;
    };
  }, [queryClient, setAccessToken]);

  // When the access token becomes available (or rotates), update the SSE connection
  useEffect(() => {
    if (!sseRef.current || !accessToken) return;
    sseRef.current.updateToken(accessToken);
  }, [accessToken]);

  return <>{children}</>;
}
