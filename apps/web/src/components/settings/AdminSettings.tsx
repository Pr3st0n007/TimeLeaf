'use client';

import { useState } from 'react';
import { useMutation, useQuery } from '@tanstack/react-query';
import {
  type AdminRegistrationSettings,
  type AdminCreateUser,
  type User,
} from '@timeleaf/shared';
import { getApiClient } from '@/lib/api';

const DEFAULT_NEW_USER: AdminCreateUser = {
  email: '',
  password: '',
  display_name: '',
  timezone: 'UTC',
  is_admin: false,
};

export function AdminSettings() {
  const [newUser, setNewUser] = useState<AdminCreateUser>(DEFAULT_NEW_USER);
  const [savedMessage, setSavedMessage] = useState<string | null>(null);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  const settingsQuery = useQuery({
    queryKey: ['admin', 'settings'],
    queryFn: () => getApiClient().get<AdminRegistrationSettings>('/api/v1/admin/settings'),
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
      setSavedMessage(`User ${newUser.email} created.`);
      setNewUser(DEFAULT_NEW_USER);
    },
    onError: () => {
      setErrorMessage('Failed to create user.');
      setSavedMessage(null);
    },
  });

  const settings = settingsQuery.data?.data;
  const loading = settingsQuery.isLoading;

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
              Display name
              <input
                value={newUser.display_name}
                onChange={(e) => setNewUser((prev) => ({ ...prev, display_name: e.target.value }))}
                className="mt-1 block w-full border rounded-md px-3 py-2 text-sm"
              />
            </label>

            <label className="text-xs text-gray-600">
              Email
              <input
                type="email"
                value={newUser.email}
                onChange={(e) => setNewUser((prev) => ({ ...prev, email: e.target.value }))}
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
              <input
                value={newUser.timezone ?? 'UTC'}
                onChange={(e) => setNewUser((prev) => ({ ...prev, timezone: e.target.value }))}
                className="mt-1 block w-full border rounded-md px-3 py-2 text-sm"
              />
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
              disabled={createUserMut.isPending || !newUser.display_name || !newUser.email || !newUser.password}
              className="bg-green-600 text-white px-4 py-2 rounded text-sm hover:bg-green-700 disabled:opacity-50"
            >
              {createUserMut.isPending ? 'Creating...' : 'Create user'}
            </button>
          </div>
        </div>
      </div>
    </section>
  );
}
