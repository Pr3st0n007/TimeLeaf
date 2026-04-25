'use client';
import { useForm } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { LoginSchema } from '@timeleaf/shared';
import type { Login } from '@timeleaf/shared';
import { useRouter } from 'next/navigation';
import { getApiClient } from '@/lib/api';
import { useAuthStore } from '@/store/auth.store';
import type { User } from '@timeleaf/shared';

export default function LoginPage() {
  const router = useRouter();
  const setUser = useAuthStore((s) => s.setUser);
  const setToken = useAuthStore((s) => s.setAccessToken);
  const { register, handleSubmit, formState: { errors, isSubmitting }, setError } = useForm<Login>({
    resolver: zodResolver(LoginSchema),
  });

  const onSubmit = async (data: Login) => {
    const res = await getApiClient().post<{ user: User; access_token: string; expires_in: number }>('/api/v1/auth/login', data);
    if (res.error) {
      setError('root', { message: res.error.message });
      return;
    }
    if (res.data) {
      setUser(res.data.user);
      setToken(res.data.access_token);
      document.cookie = `access_token=${encodeURIComponent(res.data.access_token)}; path=/; max-age=${res.data.expires_in}`;
      router.push('/calendar');
    }
  };

  return (
    <div className="min-h-screen flex items-center justify-center bg-gray-50">
      <div className="max-w-md w-full space-y-8 p-8 bg-white rounded-lg shadow">
        <h2 className="text-3xl font-bold text-center text-gray-900">Sign in to TimeLeaf</h2>
        <form className="space-y-4" onSubmit={handleSubmit(onSubmit)}>
          <div>
            <label className="block text-sm font-medium text-gray-700">Email</label>
            <input {...register('email')} type="email" className="mt-1 block w-full border rounded-md px-3 py-2" />
            {errors.email && <p className="text-red-500 text-sm">{errors.email.message}</p>}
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
          <p className="text-center text-sm text-gray-600">
            No account? <a href="/register" className="text-green-600 hover:underline">Register</a>
          </p>
        </form>
      </div>
    </div>
  );
}
