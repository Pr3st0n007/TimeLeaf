import { redirect } from 'next/navigation';
import { cookies } from 'next/headers';
import { AppShell } from '@/components/app-shell/AppShell';
import { SyncProvider } from '@/components/app-shell/SyncProvider';
import { BootstrapProvider } from '@/components/app-shell/BootstrapProvider';

export default async function ProtectedLayout({ children }: { children: React.ReactNode }) {
  const cookieStore = await cookies();
  const hasSession = cookieStore.has('refresh_token');
  if (!hasSession) {
    redirect('/login');
  }
  return (
    <BootstrapProvider>
      <SyncProvider>
        <AppShell>{children}</AppShell>
      </SyncProvider>
    </BootstrapProvider>
  );
}
