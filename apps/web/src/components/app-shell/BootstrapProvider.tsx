'use client';
import { useEffect } from 'react';
import { useAuthStore } from '@/store/auth.store';
import { getApiClient } from '@/lib/api';
import type { User } from '@timeleaf/shared';

export function BootstrapProvider({ children }: { children: React.ReactNode }) {
  const setUser = useAuthStore((s) => s.setUser);
  const user = useAuthStore((s) => s.user);

  useEffect(() => {
    if (user) return;
    getApiClient()
      .get<User>('/api/v1/users/me')
      .then((res) => {
        if (res.data) setUser(res.data);
      })
      .catch(() => {
        // Token may be expired — middleware will redirect to /login
      });
  }, [user, setUser]);

  return <>{children}</>;
}
