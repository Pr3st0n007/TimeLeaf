'use client';
import Link from 'next/link';
import { usePathname, useRouter } from 'next/navigation';
import { useQueryClient } from '@tanstack/react-query';
import { useAuthStore } from '@/store/auth.store';
import { CalendarSidebar } from '@/components/calendar/CalendarSidebar';
import { NotificationBell } from '@/components/notifications/NotificationBell';
import { useState } from 'react';
import { useI18n } from '@/lib/useI18n';

export function AppShell({ children }: { children: React.ReactNode }) {
  const pathname = usePathname();
  const router = useRouter();
  const queryClient = useQueryClient();
  const user = useAuthStore((s) => s.user);
  const logout = useAuthStore((s) => s.logout);
  const { tr } = useI18n();
  const [profileOpen, setProfileOpen] = useState(false);

  async function handleLogout() {
    try {
      await fetch('/api/auth/logout', { method: 'POST' });
    } catch {
      // ignore
    }
    logout();
    queryClient.clear();
    router.push('/login');
  }

  function isActive(path: string) {
    return pathname.startsWith(path);
  }

  return (
    <div className="min-h-screen bg-gray-50 flex flex-col">
      {/* Top nav */}
      <nav className="bg-white border-b border-gray-200 px-4 py-3 flex flex-wrap items-center justify-between gap-2 z-10">
        <div className="flex min-w-0 flex-wrap items-center gap-2 sm:gap-6">
          <Link href="/calendar" className="text-xl font-bold text-green-700 flex items-center gap-1">
            🌿 <span>TimeLeaf</span>
          </Link>
          <div className="flex gap-1">
            <Link
              href="/calendar"
              className={`px-3 py-1.5 rounded text-sm font-medium transition-colors ${isActive('/calendar') ? 'bg-green-100 text-green-700' : 'text-gray-600 hover:text-green-600 hover:bg-gray-100'}`}
            >
              {tr('app.nav.calendar')}
            </Link>
            <Link
              href="/tasks"
              className={`px-3 py-1.5 rounded text-sm font-medium transition-colors ${isActive('/tasks') ? 'bg-green-100 text-green-700' : 'text-gray-600 hover:text-green-600 hover:bg-gray-100'}`}
            >
              {tr('app.nav.tasks')}
            </Link>
            <Link
              href="/keep"
              className={`px-3 py-1.5 rounded text-sm font-medium transition-colors ${isActive('/keep') ? 'bg-green-100 text-green-700' : 'text-gray-600 hover:text-green-600 hover:bg-gray-100'}`}
            >
              {tr('app.nav.keep')}
            </Link>
          </div>
        </div>

        <div className="ml-auto flex shrink-0 items-center gap-3">
          <NotificationBell />
          {/* Profile menu */}
          <div className="relative">
            <button
              onClick={() => setProfileOpen((o) => !o)}
              className="flex items-center gap-2 text-sm text-gray-700 hover:text-gray-900 focus:outline-none"
            >
              <div className="w-8 h-8 rounded-full bg-green-600 flex items-center justify-center text-white text-xs font-bold">
                {user?.display_name?.charAt(0)?.toUpperCase() ?? '?'}
              </div>
              <span className="hidden sm:block max-w-32 truncate">{user?.display_name ?? tr('app.account')}</span>
            </button>
            {profileOpen && (
              <div className="absolute right-0 mt-2 w-52 bg-white border border-gray-200 rounded-lg shadow-lg py-1 z-50">
                <div className="px-4 py-2 border-b border-gray-100">
                  <p className="text-sm font-medium text-gray-900 truncate">{user?.display_name}</p>
                  <p className="text-xs text-gray-500 truncate">@{user?.username}</p>
                  {user?.email && <p className="text-xs text-gray-500 truncate">{user.email}</p>}
                </div>
                <Link
                  href="/settings"
                  className="block px-4 py-2 text-sm text-gray-700 hover:bg-gray-50"
                  onClick={() => setProfileOpen(false)}
                >
                  {tr('app.profileSettings')}
                </Link>
                <button
                  onClick={handleLogout}
                  className="w-full text-left px-4 py-2 text-sm text-red-600 hover:bg-red-50"
                >
                  {tr('app.signOut')}
                </button>
              </div>
            )}
          </div>
        </div>
      </nav>

      {/* Content with sidebar */}
      <div className="flex flex-1 overflow-hidden">
        <div className="hidden shrink-0 md:block"><CalendarSidebar /></div>
        <main className="min-w-0 flex-1 overflow-auto p-3 sm:p-6">{children}</main>
      </div>
    </div>
  );
}
