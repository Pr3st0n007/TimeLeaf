'use client';

import { useEffect } from 'react';
import { useRouter } from 'next/navigation';
import { Controller, useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import {
  BootstrapSetupSchema,
  type BootstrapSetup,
  type ApiResponse,
  type User,
} from '@timeleaf/shared';
import { useAuthStore } from '@/store/auth.store';
import { fetchSetupStatus } from '@/lib/setup-status';
import { TimezonePicker } from '@/components/timezone/TimezonePicker';

type BootstrapResponse = { user: User; access_token: string; expires_in: number };

export default function SetupPage() {
  const router = useRouter();
  const setUser = useAuthStore((s) => s.setUser);
  const setToken = useAuthStore((s) => s.setAccessToken);

  const {
    register,
    control,
    handleSubmit,
    formState: { errors, isSubmitting },
    setError,
  } = useForm<BootstrapSetup>({
    resolver: zodResolver(BootstrapSetupSchema),
    defaultValues: {
      timezone: 'UTC',
      calendar_color: '#2E6F40',
      allow_self_registration: false,
    },
  });

  useEffect(() => {
    let cancelled = false;
    (async () => {
      const status = await fetchSetupStatus();
      if (cancelled || !status) return;
      if (!status.needs_setup) {
        router.replace('/login');
      }
    })();

    return () => {
      cancelled = true;
    };
  }, [router]);

  const onSubmit = async (data: BootstrapSetup) => {
    let body: ApiResponse<BootstrapResponse>;
    try {
      const res = await fetch('/api/auth/bootstrap', {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify(data),
        credentials: 'include',
      });
      body = await res.json() as ApiResponse<BootstrapResponse>;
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
    <div className="min-h-screen flex items-center justify-center bg-gray-50 px-4 py-10">
      <div className="max-w-2xl w-full space-y-8 p-8 bg-white rounded-xl shadow border border-gray-200">
        <div>
          <h1 className="text-3xl font-bold text-gray-900">Initial TimeLeaf Setup</h1>
          <p className="mt-2 text-sm text-gray-600">
            Create the first admin account and default calendar. This can only be done once.
          </p>
        </div>

        <form className="space-y-5" onSubmit={handleSubmit(onSubmit)}>
          <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
            <label className="text-sm text-gray-700">
              Admin username
              <input {...register('username')} className="mt-1 block w-full border rounded-md px-3 py-2" />
              {errors.username && <p className="text-red-500 text-xs mt-1">{errors.username.message}</p>}
            </label>

            <label className="text-sm text-gray-700">
              Admin display name
              <input {...register('display_name')} className="mt-1 block w-full border rounded-md px-3 py-2" />
              {errors.display_name && <p className="text-red-500 text-xs mt-1">{errors.display_name.message}</p>}
            </label>

            <label className="text-sm text-gray-700">
              Admin email (optional)
              <input {...register('email')} type="email" className="mt-1 block w-full border rounded-md px-3 py-2" />
              {errors.email && <p className="text-red-500 text-xs mt-1">{errors.email.message}</p>}
            </label>

            <label className="text-sm text-gray-700">
              Admin password
              <input {...register('password')} type="password" className="mt-1 block w-full border rounded-md px-3 py-2" />
              {errors.password && <p className="text-red-500 text-xs mt-1">{errors.password.message}</p>}
            </label>

            <label className="text-sm text-gray-700">
              Timezone
              <Controller
                control={control}
                name="timezone"
                render={({ field }) => (
                  <TimezonePicker
                    value={field.value}
                    onChange={field.onChange}
                    error={errors.timezone?.message}
                  />
                )}
              />
            </label>

            <label className="text-sm text-gray-700">
              Initial calendar name
              <input {...register('calendar_name')} className="mt-1 block w-full border rounded-md px-3 py-2" />
              {errors.calendar_name && <p className="text-red-500 text-xs mt-1">{errors.calendar_name.message}</p>}
            </label>

            <label className="text-sm text-gray-700">
              Initial calendar color
              <input type="color" {...register('calendar_color')} className="mt-1 block h-10 w-full border rounded-md" />
              {errors.calendar_color && <p className="text-red-500 text-xs mt-1">{errors.calendar_color.message}</p>}
            </label>
          </div>

          <label className="flex items-start gap-2 text-sm text-gray-700">
            <input type="checkbox" {...register('allow_self_registration')} className="mt-0.5 h-4 w-4" />
            <span>Allow users to self-register after setup (can be changed later in Admin Settings).</span>
          </label>

          {errors.root && <p className="text-red-500 text-sm">{errors.root.message}</p>}

          <button
            type="submit"
            disabled={isSubmitting}
            className="w-full bg-green-600 text-white py-2 rounded-md hover:bg-green-700 disabled:opacity-50"
          >
            {isSubmitting ? 'Setting up...' : 'Complete setup'}
          </button>
        </form>
      </div>
    </div>
  );
}
