'use client';
import { useEffect, useState } from 'react';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { CreateUserSchema } from '@timeleaf/shared';
import type { CreateUser } from '@timeleaf/shared';
import { useRouter } from 'next/navigation';
import { useAuthStore } from '@/store/auth.store';
import type { User, ApiResponse } from '@timeleaf/shared';
import { fetchSetupStatus } from '@/lib/setup-status';

type RegisterResponse = { user: User; access_token: string; expires_in: number };

export default function RegisterPage() {
  const router = useRouter();
  const setUser = useAuthStore((s) => s.setUser);
  const setToken = useAuthStore((s) => s.setAccessToken);
  const [allowSelfRegistration, setAllowSelfRegistration] = useState<boolean | null>(null);
  const { register, handleSubmit, formState: { errors, isSubmitting }, setError } = useForm<CreateUser>({
    resolver: zodResolver(CreateUserSchema),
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

  const onSubmit = async (data: CreateUser) => {
    if (allowSelfRegistration === false) {
      setError('root', { message: 'Self-registration is disabled. Ask an admin to create your account.' });
      return;
    }

    // Same-origin proxy — see login/page.tsx for rationale.
    let body: ApiResponse<RegisterResponse>;
    try {
      const res = await fetch('/api/auth/register', {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify(data),
        credentials: 'include',
      });
      body = await res.json() as ApiResponse<RegisterResponse>;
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
        <h2 className="text-3xl font-bold text-center text-gray-900">Create your account</h2>
        {allowSelfRegistration === false && (
          <div className="rounded-md border border-amber-200 bg-amber-50 p-3 text-sm text-amber-800">
            Self-registration is disabled. Ask an admin to create your account in Settings.
          </div>
        )}
        <form className="space-y-4" onSubmit={handleSubmit(onSubmit)}>
          <div>
            <label className="block text-sm font-medium text-gray-700">Username</label>
            <input {...register('username')} className="mt-1 block w-full border rounded-md px-3 py-2" />
            {errors.username && <p className="text-red-500 text-sm">{errors.username.message}</p>}
          </div>
          <div>
            <label className="block text-sm font-medium text-gray-700">Display Name</label>
            <input {...register('display_name')} className="mt-1 block w-full border rounded-md px-3 py-2" />
            {errors.display_name && <p className="text-red-500 text-sm">{errors.display_name.message}</p>}
          </div>
          <div>
            <label className="block text-sm font-medium text-gray-700">Email (optional)</label>
            <input {...register('email')} type="email" className="mt-1 block w-full border rounded-md px-3 py-2" />
            {errors.email && <p className="text-red-500 text-sm">{errors.email.message}</p>}
          </div>
          <div>
            <label className="block text-sm font-medium text-gray-700">Password</label>
            <input {...register('password')} type="password" className="mt-1 block w-full border rounded-md px-3 py-2" />
            {errors.password && <p className="text-red-500 text-sm">{errors.password.message}</p>}
          </div>
          {errors.root && <p className="text-red-500 text-sm">{errors.root.message}</p>}
          <button type="submit" disabled={isSubmitting || allowSelfRegistration === false} className="w-full bg-green-600 text-white py-2 rounded-md hover:bg-green-700 disabled:opacity-50">
            {isSubmitting ? 'Creating account...' : 'Register'}
          </button>
          <p className="text-center text-sm text-gray-600">
            Have an account? <a href="/login" className="text-green-600 hover:underline">Sign in</a>
          </p>
        </form>
      </div>
    </div>
  );
}
