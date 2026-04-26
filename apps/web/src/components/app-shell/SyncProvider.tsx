'use client';
import { useEffect, useRef } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { SseClient } from '@/lib/sse-client';

function getAccessTokenFromCookie(): string {
  if (typeof document === 'undefined') return '';
  const match = document.cookie.match(/(?:^|; )access_token=([^;]*)/);
  return match ? decodeURIComponent(match[1]) : '';
}

function setAccessTokenCookie(token: string): void {
  document.cookie = `access_token=${encodeURIComponent(token)}; path=/; max-age=900`;
}

async function refreshAccessToken(baseUrl: string): Promise<string | null> {
  try {
    const res = await fetch(`${baseUrl}/api/v1/auth/refresh`, {
      method: 'POST',
      credentials: 'include',
    });
    if (!res.ok) {
      return null;
    }

    const body = await res.json() as { data?: { access_token?: string } };
    const nextToken = body.data?.access_token;
    if (!nextToken) {
      return null;
    }

    setAccessTokenCookie(nextToken);
    return nextToken;
  } catch {
    return null;
  }
}

function resolveApiBase(): string {
  const env = process.env['NEXT_PUBLIC_API_URL'];
  if (env) return env;
  if (typeof window !== 'undefined') {
    return `${window.location.protocol}//${window.location.hostname}:3000`;
  }
  return 'http://localhost:3000';
}

export function SyncProvider({ children }: { children: React.ReactNode }) {
  const queryClient = useQueryClient();
  const sseRef = useRef<SseClient | null>(null);

  useEffect(() => {
    const apiBase = resolveApiBase();
    const client = new SseClient(apiBase, getAccessTokenFromCookie(), {
      refreshAccessToken: () => refreshAccessToken(apiBase),
    });
    sseRef.current = client;
    client.connect();

    const unsubscribe = client.onMessage((message) => {
      const { type, payload } = message as { type: string; payload: Record<string, unknown> };

      if (type === 'calendar_event_updated') {
        const calendarId = (payload as { event?: { calendar_id?: string }; calendar_id?: string })?.event?.calendar_id
          ?? (payload as { calendar_id?: string })?.calendar_id;
        if (calendarId) {
          queryClient.invalidateQueries({ queryKey: ['events', calendarId] });
        } else {
          queryClient.invalidateQueries({ queryKey: ['events'] });
        }
      } else if (type === 'task_updated') {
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
    };
  }, [queryClient]);

  return <>{children}</>;
}
