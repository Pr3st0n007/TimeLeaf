import { redirect } from 'next/navigation';
import { cookies } from 'next/headers';

export default async function ProtectedLayout({ children }: { children: React.ReactNode }) {
  const cookieStore = await cookies();
  const token = cookieStore.get('access_token');
  if (!token) {
    redirect('/login');
  }
  return (
    <div className="min-h-screen bg-gray-100">
      <nav className="bg-white shadow-sm px-6 py-3 flex items-center justify-between">
        <a href="/calendar" className="text-xl font-bold text-green-700">🌿 TimeLeaf</a>
        <div className="flex gap-4">
          <a href="/calendar" className="text-gray-700 hover:text-green-600">Calendar</a>
          <a href="/tasks" className="text-gray-700 hover:text-green-600">Tasks</a>
        </div>
      </nav>
      <main className="p-6">{children}</main>
    </div>
  );
}
