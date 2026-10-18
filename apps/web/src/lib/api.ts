import { ApiClient } from '@timeleaf/shared';
import { useAuthStore } from '@/store/auth.store';
import { resolveInternalApiUrl } from '@/lib/internal-api-url';

let _client: ApiClient | null = null;

export function resolveApiBaseUrl(): string {
  // In browser, use relative URLs so requests go through the same origin.
  // Next.js rewrites /api/v1/* to the backend (localhost:3000 in dev, via Caddy in prod).
  if (typeof window !== 'undefined') {
    return '';
  }

  // Server-side rendering — use direct backend URL.
  return resolveInternalApiUrl();
}

export function getApiClient(): ApiClient {
  if (!_client) {
    _client = new ApiClient({
      baseUrl: resolveApiBaseUrl(),
      refreshPath: '/api/auth/refresh',
      getAccessToken: () => useAuthStore.getState().accessToken,
      onTokenRefresh: (token) => useAuthStore.getState().setAccessToken(token),
      onUnauthorized: () => {
        useAuthStore.getState().logout();
        if (typeof window !== 'undefined') {
          void fetch('/api/auth/logout', { method: 'POST', credentials: 'include' })
            .catch(() => undefined)
            .finally(() => window.location.replace('/login'));
        }
      },
    });
  }
  return _client;
}
