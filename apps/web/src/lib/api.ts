import { ApiClient } from '@timeleaf/shared';

let _client: ApiClient | null = null;

export function getApiClient(): ApiClient {
  if (!_client) {
    _client = new ApiClient({
      baseUrl: process.env['NEXT_PUBLIC_API_URL'] ?? 'http://localhost:3000',
      getAccessToken: () => {
        if (typeof document === 'undefined') return null;
        const match = document.cookie.match(/(?:^|; )access_token=([^;]*)/);
        return match ? decodeURIComponent(match[1]) : null;
      },
      onTokenRefresh: (token) => {
        document.cookie = `access_token=${encodeURIComponent(token)}; path=/; max-age=900`;
      },
      onUnauthorized: () => {
        window.location.href = '/login';
      },
    });
  }
  return _client;
}
