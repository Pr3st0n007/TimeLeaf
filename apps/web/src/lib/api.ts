import { ApiClient } from '@timeleaf/shared';
import { useAuthStore } from '@/store/auth.store';

let _client: ApiClient | null = null;

export function resolveApiBaseUrl(): string {
  const configuredUrl = process.env['NEXT_PUBLIC_API_URL'];
  if (configuredUrl) {
    return configuredUrl;
  }

  if (typeof window !== 'undefined') {
    const { protocol, hostname } = window.location;
    return `${protocol}//${hostname}:3000`;
  }

  return 'http://localhost:3000';
}

export function getApiClient(): ApiClient {
  if (!_client) {
    _client = new ApiClient({
      baseUrl: resolveApiBaseUrl(),
      getAccessToken: () => useAuthStore.getState().accessToken,
      onTokenRefresh: (token) => useAuthStore.getState().setAccessToken(token),
      onUnauthorized: () => {
        useAuthStore.getState().logout();
        if (typeof window !== 'undefined') {
          window.location.href = '/login';
        }
      },
    });
  }
  return _client;
}
