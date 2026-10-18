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
  const [error, setError] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let cancelled = false;
    if (ready) return;

    (async () => {
      setError(null);
      const client = getApiClient();
      const refreshResult = accessToken ? null : await client.refreshAccessTokenResult();
      const token = accessToken ?? (refreshResult?.status === 'success' ? refreshResult.token : null);
      if (cancelled) return;

      if (!token) {
        if (refreshResult?.status === 'unavailable') {
          setError('Unable to renew your session right now. Check your connection and try again.');
          return;
        }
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
      } else if (!cancelled) {
        setError(res.error?.message ?? 'Unable to load your account.');
      }
    })();

    return () => {
      cancelled = true;
    };
  }, [accessToken, attempt, logout, queryClient, ready, setUser]);

  if (error) {
    return (
      <main className="flex min-h-screen items-center justify-center p-6">
        <div className="text-center" role="alert">
          <p className="mb-4 text-gray-700">{error}</p>
          <button
            className="rounded bg-green-700 px-4 py-2 font-medium text-white hover:bg-green-800"
            onClick={() => setAttempt((current) => current + 1)}
            type="button"
          >
            Retry
          </button>
        </div>
      </main>
    );
  }

  if (!ready) {
    return <div className="flex min-h-screen items-center justify-center text-gray-600" role="status">Loading...</div>;
  }
  return <>{children}</>;
}
