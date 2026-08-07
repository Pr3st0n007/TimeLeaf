'use client';

import { useAuthStore } from '@/store/auth.store';
import { AdminSettings } from './AdminSettings';

export function AdminSettingsSection() {
  const user = useAuthStore((s) => s.user);
  if (!user?.is_admin) {
    return null;
  }

  return <AdminSettings />;
}
