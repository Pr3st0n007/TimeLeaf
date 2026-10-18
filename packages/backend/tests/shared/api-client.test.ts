import { afterEach, describe, expect, it, jest } from '@jest/globals';
import { ApiClient } from '../../../shared/src/api-client.js';

function jsonResponse(status: number, body: unknown): Response {
  return {
    status,
    ok: status >= 200 && status < 300,
    headers: { get: () => 'application/json' },
    json: async () => body,
  } as Response;
}

describe('ApiClient token refresh', () => {
  afterEach(() => jest.restoreAllMocks());

  it('retries transient refresh failures and replays the original request', async () => {
    const onUnauthorized = jest.fn();
    const onTokenRefresh = jest.fn();
    const fetchMock = jest.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(jsonResponse(401, {}))
      .mockResolvedValueOnce(jsonResponse(503, {}))
      .mockResolvedValueOnce(jsonResponse(200, { data: { access_token: 'fresh-token' }, error: null }))
      .mockResolvedValueOnce(jsonResponse(200, { data: { value: 'ok' }, error: null }));
    const client = new ApiClient({
      baseUrl: '',
      getAccessToken: () => 'stale-token',
      onTokenRefresh,
      onUnauthorized,
    });

    const response = await client.get<{ value: string }>('/api/v1/user');

    expect(response.data).toEqual({ value: 'ok' });
    expect(fetchMock).toHaveBeenCalledTimes(4);
    expect(onTokenRefresh).toHaveBeenCalledWith('fresh-token');
    expect(onUnauthorized).not.toHaveBeenCalled();
  });

  it('preserves the session outcome when refresh remains unavailable', async () => {
    const onUnauthorized = jest.fn();
    jest.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(jsonResponse(401, {}))
      .mockResolvedValueOnce(jsonResponse(503, {}))
      .mockResolvedValueOnce(jsonResponse(503, {}))
      .mockResolvedValueOnce(jsonResponse(503, {}));
    const client = new ApiClient({ baseUrl: '', onUnauthorized });

    const response = await client.get('/api/v1/user');

    expect(response.error?.code).toBe('AUTH_REFRESH_UNAVAILABLE');
    expect(onUnauthorized).not.toHaveBeenCalled();
  });

  it('logs out only when the refresh endpoint definitively rejects the cookie', async () => {
    const onUnauthorized = jest.fn();
    jest.spyOn(globalThis, 'fetch')
      .mockResolvedValueOnce(jsonResponse(401, {}))
      .mockResolvedValueOnce(jsonResponse(401, {}));
    const client = new ApiClient({ baseUrl: '', onUnauthorized });

    const response = await client.get('/api/v1/user');

    expect(response.error?.code).toBe('UNAUTHORIZED');
    expect(onUnauthorized).toHaveBeenCalledTimes(1);
  });
});