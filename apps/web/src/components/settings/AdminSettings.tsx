'use client';

import { useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import {
  type AdminRegistrationSettings,
  type AdminCreateUser,
  type AdminUserListItem,
  type User,
} from '@timeleaf/shared';
import { getApiClient } from '@/lib/api';
import { TimezonePicker } from '@/components/timezone/TimezonePicker';

const DEFAULT_NEW_USER: AdminCreateUser = {
  username: '',
  email: undefined,
  password: '',
  display_name: '',
  timezone: 'UTC',
  language: 'en',
  is_admin: false,
};

export function AdminSettings() {
  const [newUser, setNewUser] = useState<AdminCreateUser>(DEFAULT_NEW_USER);
  const [resetPasswords, setResetPasswords] = useState<Record<string, string>>({});
  const [savedMessage, setSavedMessage] = useState<string | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const settingsQuery = useQuery({
    queryKey: ['admin', 'settings'],
    queryFn: () => getApiClient().get<AdminRegistrationSettings>('/api/v1/admin/settings'),
  });

  const usersQuery = useQuery({
    queryKey: ['admin', 'users'],
    queryFn: () => getApiClient().get<{ items: AdminUserListItem[] }>('/api/v1/admin/users'),
  });

  const updateSettingsMut = useMutation({
    mutationFn: (allow_self_registration: boolean) =>
      getApiClient().patch<AdminRegistrationSettings>('/api/v1/admin/settings', {
        allow_self_registration,
      }),
    onSuccess: (res) => {
      if (res.error) {
        setErrorMessage(res.error.message);
        setSavedMessage(null);
        return;
      }
      setErrorMessage(null);
      setSavedMessage('Registration policy updated.');
      settingsQuery.refetch();
    },
    onError: () => {
      setErrorMessage('Failed to update registration policy.');
      setSavedMessage(null);
    },
  });

  const createUserMut = useMutation({
    mutationFn: () => getApiClient().post<User>('/api/v1/admin/users', newUser),
    onSuccess: (res) => {
      if (res.error) {
        setErrorMessage(res.error.message);
        setSavedMessage(null);
        return;
      }
      setErrorMessage(null);
      setSavedMessage(`User ${newUser.username} created.`);
      setNewUser(DEFAULT_NEW_USER);
      usersQuery.refetch();
    },
    onError: () => {
      setErrorMessage('Failed to create user.');
      setSavedMessage(null);
    },
  });

  const resetPasswordMut = useMutation({
    mutationFn: ({ userId, password }: { userId: string; password: string }) =>
      getApiClient().post<{ message: string }>(`/api/v1/admin/users/${userId}/reset-password`, { password }),
    onSuccess: (res, variables) => {
      if (res.error) {
        setErrorMessage(res.error.message);
        setSavedMessage(null);
        return;
      }
      setErrorMessage(null);
      setSavedMessage('Password reset successfully. Existing sessions were revoked.');
      setResetPasswords((prev) => ({ ...prev, [variables.userId]: '' }));
    },
    onError: () => {
      setErrorMessage('Failed to reset password.');
      setSavedMessage(null);
    },
  });

  const settings = settingsQuery.data?.data;
  const loading = settingsQuery.isLoading;
  const users = usersQuery.data?.data?.items ?? [];

  return (
    <section className="bg-white rounded-xl shadow-sm border border-gray-200 p-6">
      <h2 className="text-lg font-semibold text-gray-800 mb-4">Admin</h2>

      {savedMessage && <p className="text-green-600 text-sm bg-green-50 p-2 rounded mb-3">{savedMessage}</p>}
      {errorMessage && <p className="text-red-500 text-sm bg-red-50 p-2 rounded mb-3">{errorMessage}</p>}

      <div className="space-y-4">
        <div className="rounded-lg border border-gray-200 p-4">
          <h3 className="text-sm font-semibold text-gray-800">User registration policy</h3>
          <p className="text-xs text-gray-600 mt-1 mb-3">
            Control whether users can self-register or must be created by an admin.
          </p>

          {loading && <p className="text-sm text-gray-500">Loading policy...</p>}
          {!loading && settings && (
            <label className="flex items-start gap-2 text-sm text-gray-700">
              <input
                type="checkbox"
                checked={settings.allow_self_registration}
                onChange={(e) => {
                  setSavedMessage(null);
                  setErrorMessage(null);
                  updateSettingsMut.mutate(e.target.checked);
                }}
                disabled={updateSettingsMut.isPending}
                className="mt-0.5 h-4 w-4"
              />
              <span>Allow new users to register themselves</span>
            </label>
          )}
        </div>

        <div className="rounded-lg border border-gray-200 p-4">
          <h3 className="text-sm font-semibold text-gray-800">Create user</h3>
          <p className="text-xs text-gray-600 mt-1 mb-3">
            Use this when self-registration is disabled.
          </p>

          <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
            <label className="text-xs text-gray-600">
              Username
              <input
                value={newUser.username}
                onChange={(e) => setNewUser((prev) => ({ ...prev, username: e.target.value }))}
                className="mt-1 block w-full border rounded-md px-3 py-2 text-sm"
              />
            </label>

            <label className="text-xs text-gray-600">
              Display name
              <input
                value={newUser.display_name}
                onChange={(e) => setNewUser((prev) => ({ ...prev, display_name: e.target.value }))}
                className="mt-1 block w-full border rounded-md px-3 py-2 text-sm"
              />
            </label>

            <label className="text-xs text-gray-600">
              Email (optional)
              <input
                type="email"
                value={newUser.email ?? ''}
                onChange={(e) => setNewUser((prev) => ({ ...prev, email: e.target.value || undefined }))}
                className="mt-1 block w-full border rounded-md px-3 py-2 text-sm"
              />
            </label>

            <label className="text-xs text-gray-600">
              Password
              <input
                type="password"
                value={newUser.password}
                onChange={(e) => setNewUser((prev) => ({ ...prev, password: e.target.value }))}
                className="mt-1 block w-full border rounded-md px-3 py-2 text-sm"
              />
            </label>

            <label className="text-xs text-gray-600">
              Timezone
              <div className="mt-1">
                <TimezonePicker
                  value={newUser.timezone ?? 'UTC'}
                  onChange={(timezone) => setNewUser((prev) => ({ ...prev, timezone }))}
                />
              </div>
            </label>
          </div>

          <label className="mt-3 flex items-start gap-2 text-sm text-gray-700">
            <input
              type="checkbox"
              checked={Boolean(newUser.is_admin)}
              onChange={(e) => setNewUser((prev) => ({ ...prev, is_admin: e.target.checked }))}
              className="mt-0.5 h-4 w-4"
            />
            <span>Grant global admin access</span>
          </label>

          <div className="mt-3 flex justify-end">
            <button
              onClick={() => {
                setSavedMessage(null);
                setErrorMessage(null);
                createUserMut.mutate();
              }}
              disabled={createUserMut.isPending || !newUser.display_name || !newUser.username || !newUser.password}
              className="bg-green-600 text-white px-4 py-2 rounded text-sm hover:bg-green-700 disabled:opacity-50"
            >
              {createUserMut.isPending ? 'Creating...' : 'Create user'}
            </button>
          </div>
        </div>

        <div className="rounded-lg border border-gray-200 p-4">
          <h3 className="text-sm font-semibold text-gray-800">Users</h3>
          <p className="text-xs text-gray-600 mt-1 mb-3">
            Admin-only lifecycle actions for existing users.
          </p>

          {usersQuery.isLoading && <p className="text-sm text-gray-500">Loading users...</p>}

          {!usersQuery.isLoading && (
            <div className="space-y-3">
              {users.length === 0 ? (
                <p className="text-sm text-gray-500">No users found.</p>
              ) : (
                users.map((user) => {
                  const pending = resetPasswordMut.isPending && resetPasswordMut.variables?.userId === user.id;
                  return (
                    <div key={user.id} className="rounded-md border border-gray-200 p-3">
                      <div className="flex flex-wrap items-center gap-2">
                        <p className="text-sm font-medium text-gray-800">{user.display_name}</p>
                        <span className="text-xs text-gray-500">@{user.username}</span>
                        {user.email && <span className="text-xs text-gray-500">{user.email}</span>}
                        {user.is_admin && (
                          <span className="text-[11px] rounded bg-slate-100 text-slate-700 px-2 py-0.5">admin</span>
                        )}
                      </div>

                      <div className="mt-2 flex flex-col md:flex-row md:items-center gap-2">
                        <input
                          type="password"
                          value={resetPasswords[user.id] ?? ''}
                          onChange={(e) => setResetPasswords((prev) => ({ ...prev, [user.id]: e.target.value }))}
                          placeholder="New password (min 8 chars)"
                          className="w-full md:max-w-xs border rounded-md px-3 py-2 text-sm"
                        />
                        <button
                          onClick={() => {
                            const password = resetPasswords[user.id] ?? '';
                            setSavedMessage(null);
                            setErrorMessage(null);
                            resetPasswordMut.mutate({ userId: user.id, password });
                          }}
                          disabled={pending || (resetPasswords[user.id] ?? '').length < 8}
                          className="bg-slate-800 text-white px-3 py-2 rounded text-sm hover:bg-slate-900 disabled:opacity-50"
                        >
                          {pending ? 'Resetting...' : 'Reset password'}
                        </button>
                      </div>
                    </div>
                  );
                })
              )}
            </div>
          )}
        </div>
      </div>
    </section>
  );
}
