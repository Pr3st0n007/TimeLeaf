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

type LoginResponse = { user: User; access_token: string; expires_in: number };

export default function LoginPage() {
  const router = useRouter();
  const setUser = useAuthStore((s) => s.setUser);
  const setToken = useAuthStore((s) => s.setAccessToken);
  const [allowSelfRegistration, setAllowSelfRegistration] = useState<boolean>(false);
  const { register, handleSubmit, formState: { errors, isSubmitting }, setError } = useForm<Login>({
    resolver: zodResolver(LoginSchema),
  });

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
      setError('root', { message: 'Network error. Please try again.' });
      return;
    }
    if (body.error) {
      setError('root', { message: body.error.message });
      return;
    }
    if (body.data) {
      setUser(body.data.user);
      setToken(body.data.access_token);
      router.push('/calendar');
    }
  };

  return (
    <div className="min-h-screen flex items-center justify-center bg-gray-50">
      <div className="max-w-md w-full space-y-8 p-8 bg-white rounded-lg shadow">
        <h2 className="text-3xl font-bold text-center text-gray-900">Sign in to TimeLeaf</h2>
        <form className="space-y-4" onSubmit={handleSubmit(onSubmit)}>
          <div>
            <label className="block text-sm font-medium text-gray-700">Username</label>
            <input {...register('username')} className="mt-1 block w-full border rounded-md px-3 py-2" />
            {errors.username && <p className="text-red-500 text-sm">{errors.username.message}</p>}
          </div>
          <div>
            <label className="block text-sm font-medium text-gray-700">Password</label>
            <input {...register('password')} type="password" className="mt-1 block w-full border rounded-md px-3 py-2" />
            {errors.password && <p className="text-red-500 text-sm">{errors.password.message}</p>}
          </div>
          {errors.root && <p className="text-red-500 text-sm">{errors.root.message}</p>}
          <button type="submit" disabled={isSubmitting} className="w-full bg-green-600 text-white py-2 rounded-md hover:bg-green-700 disabled:opacity-50">
            {isSubmitting ? 'Signing in...' : 'Sign In'}
          </button>
          {allowSelfRegistration ? (
            <p className="text-center text-sm text-gray-600">
              No account? <a href="/register" className="text-green-600 hover:underline">Register</a>
            </p>
          ) : (
            <p className="text-center text-sm text-gray-600">
              Need access? Ask an admin to add your account.
            </p>
          )}
        </form>
      </div>
    </div>
  );
}
