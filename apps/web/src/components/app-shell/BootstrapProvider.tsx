'use client';
import { useEffect, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { useAuthStore } from '@/store/auth.store';
import { getApiClient } from '@/lib/api';
import type { User } from '@timeleaf/shared';

export function BootstrapProvider({ children }: { children: React.ReactNode }) {
  const queryClient = useQueryClient();
  const user = useAuthStore((s) => s.user);
  const setUser = useAuthStore((s) => s.setUser);
  const accessToken = useAuthStore((s) => s.accessToken);
  const logout = useAuthStore((s) => s.logout);
  const [ready, setReady] = useState<boolean>(() => Boolean(accessToken && user));

  useEffect(() => {
    let cancelled = false;
    if (ready) return;

    (async () => {
      const client = getApiClient();
      const token = accessToken ?? await client.refreshAccessToken();
      if (cancelled) return;

      if (!token) {
        logout();
        queryClient.clear();
        await fetch('/api/auth/logout', { method: 'POST' }).catch(() => undefined);
        window.location.replace('/login');
        return;
      }

      const res = await client.get<User>('/api/v1/users/me');
      if (!cancelled && res.data) {
        setUser(res.data);
        setReady(true);
      }
    })();

    return () => {
      cancelled = true;
    };
  }, [accessToken, logout, queryClient, ready, setUser]);

  if (!ready) return null;
  return <>{children}</>;
}
