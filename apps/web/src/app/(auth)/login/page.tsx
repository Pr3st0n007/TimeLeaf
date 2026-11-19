'use client';
import { useEffect, useState } from 'react';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { LoginSchema } from '@timeleaf/shared';
import type { Login } from '@timeleaf/shared';
import { useRouter } from 'next/navigation';
import { useAuthStore } from '@/store/auth.store';
import type { User, ApiResponse } from '@timeleaf/shared';
import { fetchSetupStatus } from '@/lib/setup-status';
import { LanguageSelect } from '@/components/i18n/LanguageSelect';
import { resolveLanguage, setStoredLanguage, t, type AppLanguage } from '@/lib/i18n';
import { isNotificationUuid } from '@/lib/notification-navigation';

type LoginResponse = { user: User; access_token: string; expires_in: number };

export default function LoginPage() {
  const router = useRouter();
  const setUser = useAuthStore((s) => s.setUser);
  const setToken = useAuthStore((s) => s.setAccessToken);
  const [allowSelfRegistration, setAllowSelfRegistration] = useState<boolean>(false);
  const [language, setLanguage] = useState<AppLanguage>('en');
  const { register, handleSubmit, formState: { errors, isSubmitting }, setError } = useForm<Login>({
    resolver: zodResolver(LoginSchema),
  });

  useEffect(() => {
    setLanguage(resolveLanguage());
  }, []);

  useEffect(() => {
    setStoredLanguage(language);
  }, [language]);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      const status = await fetchSetupStatus();
      if (cancelled || !status) return;
      if (status.needs_setup) {
        router.replace('/setup');
        return;
      }
      setAllowSelfRegistration(status.allow_self_registration);
    })();

    return () => {
      cancelled = true;
    };
  }, [router]);

  const onSubmit = async (data: Login) => {
    const normalized = {
      ...data,
      username: data.username.trim().toLowerCase(),
    };

    // Call the same-origin proxy so the refresh_token cookie is bound to the
    // Next.js host (the middleware reads it to gate protected routes).
    let body: ApiResponse<LoginResponse>;
    try {
      const res = await fetch('/api/auth/login', {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify(normalized),
        credentials: 'include',
      });
      body = await res.json() as ApiResponse<LoginResponse>;
    } catch {
      setError('root', { message: t(language, 'login.networkError') });
      return;
    }
    if (body.error) {
      setError('root', { message: body.error.message });
      return;
    }
    if (body.data) {
      setUser(body.data.user);
      setToken(body.data.access_token);
      try {
        const pending = JSON.parse(sessionStorage.getItem('timeleaf.pending-notification-navigation') ?? 'null') as {
          ownerUserId?: unknown;
          notificationId?: unknown;
          url?: unknown;
        } | null;
        if (pending && isNotificationUuid(pending.ownerUserId) && isNotificationUuid(pending.notificationId) &&
            typeof pending.url === 'string' && (pending.url.startsWith('/calendar?') || pending.url.startsWith('/tasks?'))) {
          const targetUrl = new URL(pending.url, window.location.origin);
          const params = targetUrl.searchParams;
          const hasTarget = ['notificationEvent', 'notificationTask', 'notificationInvite', 'notificationCalendar']
            .some((key) => isNotificationUuid(params.get(key)));
          if (targetUrl.origin === window.location.origin && params.get('notificationId') === pending.notificationId &&
              params.get('notificationUser') === pending.ownerUserId && hasTarget) {
            sessionStorage.removeItem('timeleaf.pending-notification-navigation');
            router.push(pending.ownerUserId === body.data.user.id
              ? `${targetUrl.pathname}${targetUrl.search}`
              : '/calendar?notificationStatus=accountMismatch');
            return;
          }
        }
        sessionStorage.removeItem('timeleaf.pending-notification-navigation');
      } catch {
        sessionStorage.removeItem('timeleaf.pending-notification-navigation');
      }
      router.push('/calendar');
    }
  };

  return (
    <div className="min-h-screen flex items-center justify-center bg-gray-50">
      <div className="max-w-md w-full space-y-8 p-8 bg-white rounded-lg shadow">
        <h2 className="text-3xl font-bold text-center text-gray-900">{t(language, 'login.title')}</h2>
        <form className="space-y-4" onSubmit={handleSubmit(onSubmit)}>
          <LanguageSelect language={language} onChange={setLanguage} id="login-language" />

          <div>
            <label className="block text-sm font-medium text-gray-700">{t(language, 'login.username')}</label>
            <input {...register('username')} className="mt-1 block w-full border rounded-md px-3 py-2" />
            {errors.username && <p className="text-red-500 text-sm">{errors.username.message}</p>}
          </div>
          <div>
            <label className="block text-sm font-medium text-gray-700">{t(language, 'login.password')}</label>
            <input {...register('password')} type="password" className="mt-1 block w-full border rounded-md px-3 py-2" />
            {errors.password && <p className="text-red-500 text-sm">{errors.password.message}</p>}
          </div>
          {errors.root && <p className="text-red-500 text-sm">{errors.root.message}</p>}
          <button type="submit" disabled={isSubmitting} className="w-full bg-green-600 text-white py-2 rounded-md hover:bg-green-700 disabled:opacity-50">
            {isSubmitting ? t(language, 'login.signingIn') : t(language, 'login.signIn')}
          </button>
          {allowSelfRegistration ? (
            <p className="text-center text-sm text-gray-600">
              {t(language, 'login.noAccount')} <a href="/register" className="text-green-600 hover:underline">{t(language, 'login.register')}</a>
            </p>
          ) : (
            <p className="text-center text-sm text-gray-600">
              {t(language, 'login.needAccess')}
            </p>
          )}
        </form>
      </div>
    </div>
  );
}
