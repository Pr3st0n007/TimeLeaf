'use client';
import { useEffect, useState } from 'react';
import { useAuthStore } from '@/store/auth.store';
import { getApiClient } from '@/lib/api';
import type { User } from '@timeleaf/shared';

export function BootstrapProvider({ children }: { children: React.ReactNode }) {
  const setUser = useAuthStore((s) => s.setUser);
  const accessToken = useAuthStore((s) => s.accessToken);
  // Skip the bootstrap gate if we already have an in-memory access token
  // (e.g. immediately after login on the same tab).
  const [ready, setReady] = useState<boolean>(() => Boolean(accessToken));

  useEffect(() => {
    let cancelled = false;
    if (ready) return;

    (async () => {
      const client = getApiClient();
      // Page reload: in-memory access token is gone but the httpOnly
      // refresh-token cookie is still present — exchange it once up front
      // so child components never fire requests with a missing token.
      const token = await client.refreshAccessToken();
      if (cancelled) return;

      if (token) {
        const res = await client.get<User>('/api/v1/users/me');
        if (!cancelled && res.data) setUser(res.data);
      }
      // If refresh failed the next protected request will trigger
      // onUnauthorized and redirect to /login.
      if (!cancelled) setReady(true);
    })();

    return () => {
      cancelled = true;
    };
  }, [ready, setUser]);

  if (!ready) return null;
  return <>{children}</>;
}
