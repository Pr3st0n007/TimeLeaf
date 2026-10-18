import type { ApiResponse } from './errors.js';

type FetchRequestInit = {
  method?: string;
  headers?: Record<string, string>;
  body?: string | FormData;
  credentials?: 'omit' | 'same-origin' | 'include';
};

type FetchResponse = {
  status: number;
  ok: boolean;
  headers: {
    get: (name: string) => string | null;
  };
  json: () => Promise<unknown>;
};

type FetchFn = (input: string, init?: FetchRequestInit) => Promise<FetchResponse>;

export type RefreshAccessTokenResult =
  | { status: 'success'; token: string }
  | { status: 'unauthorized' }
  | { status: 'unavailable' };

const MAX_REFRESH_ATTEMPTS = 3;
const REFRESH_RETRY_DELAY_MS = 250;

const fetchFn: FetchFn = async (input, init) => {
  const runtimeFetch = (globalThis as { fetch?: FetchFn }).fetch;
  if (!runtimeFetch) {
    throw new Error('Fetch API is not available in this runtime');
  }
  return runtimeFetch(input, init);
};

export interface ApiClientOptions {
  baseUrl: string;
  refreshPath?: string;
  getAccessToken?: () => string | null;
  onTokenRefresh?: (newToken: string) => void;
  onUnauthorized?: () => void;
}

export class ApiClient {
  private baseUrl: string;
  private refreshPath: string;
  private getAccessToken?: () => string | null;
  private onTokenRefresh?: (newToken: string) => void;
  private onUnauthorized?: () => void;
  private refreshPromise: Promise<RefreshAccessTokenResult> | null = null;

  constructor(options: ApiClientOptions) {
    this.baseUrl = options.baseUrl;
    this.refreshPath = options.refreshPath ?? '/api/v1/auth/refresh';
    this.getAccessToken = options.getAccessToken;
    this.onTokenRefresh = options.onTokenRefresh;
    this.onUnauthorized = options.onUnauthorized;
  }

  private async doFetch<T>(
    path: string,
    init: FetchRequestInit = {},
    retry = true,
  ): Promise<ApiResponse<T>> {
    const token = this.getAccessToken?.();
    const headers: Record<string, string> = {
      ...(init.headers as Record<string, string>),
    };
    const hasContentTypeHeader = Object.keys(headers).some((key) => key.toLowerCase() === 'content-type');
    if (typeof init.body === 'string' && !hasContentTypeHeader) {
      headers['Content-Type'] = 'application/json';
    }
    if (token) {
      headers['Authorization'] = `Bearer ${token}`;
    }

    let res: FetchResponse;
    try {
      res = await fetchFn(`${this.baseUrl}${path}`, { ...init, headers, credentials: 'include' });
    } catch (error) {
      return {
        data: null,
        error: {
          code: 'NETWORK_ERROR',
          message: error instanceof Error ? error.message : 'Failed to reach server',
        },
      };
    }

    if (res.status === 401) {
      if (retry) {
        const refreshResult = await this.refreshToken();
        if (refreshResult.status === 'success') {
          return this.doFetch<T>(path, init, false);
        }
        if (refreshResult.status === 'unavailable') {
          return {
            data: null,
            error: {
              code: 'AUTH_REFRESH_UNAVAILABLE',
              message: 'Unable to renew your session. Check your connection and try again.',
            },
          };
        }
      }

      this.handleUnauthorized();
      return { data: null, error: { code: 'UNAUTHORIZED', message: 'Session expired' } };
    }

    return this.parseApiResponse<T>(res);
  }

  private async parseApiResponse<T>(res: FetchResponse): Promise<ApiResponse<T>> {
    const contentType = res.headers.get('content-type') ?? '';
    const isJson = contentType.toLowerCase().includes('application/json');

    if (!isJson) {
      if (res.ok) {
        return { data: null as T | null, error: null };
      }
      return {
        data: null,
        error: {
          code: `HTTP_${res.status}`,
          message: `Request failed with status ${res.status}`,
        },
      };
    }

    try {
      const body = await res.json() as ApiResponse<T>;
      if (body && typeof body === 'object' && 'data' in body && 'error' in body) {
        return body;
      }
      if (res.ok) {
        return { data: null as T | null, error: null };
      }
      return {
        data: null,
        error: {
          code: `HTTP_${res.status}`,
          message: `Request failed with status ${res.status}`,
        },
      };
    } catch {
      if (res.ok) {
        return { data: null as T | null, error: null };
      }
      return {
        data: null,
        error: {
          code: `HTTP_${res.status}`,
          message: `Request failed with status ${res.status}`,
        },
      };
    }
  }

  private async refreshToken(): Promise<RefreshAccessTokenResult> {
    if (this.refreshPromise) return this.refreshPromise;
    this.refreshPromise = (async () => {
      try {
        for (let attempt = 0; attempt < MAX_REFRESH_ATTEMPTS; attempt += 1) {
          let res: FetchResponse;
          try {
            res = await fetchFn(`${this.baseUrl}${this.refreshPath}`, {
              method: 'POST',
              credentials: 'include',
            });
          } catch {
            if (attempt === MAX_REFRESH_ATTEMPTS - 1) return { status: 'unavailable' };
            await new Promise((resolve) => setTimeout(resolve, REFRESH_RETRY_DELAY_MS * (attempt + 1)));
            continue;
          }

          if (res.status === 401) return { status: 'unauthorized' };
          if (!res.ok) {
            if (res.status !== 429 && res.status < 500) return { status: 'unavailable' };
            if (attempt === MAX_REFRESH_ATTEMPTS - 1) return { status: 'unavailable' };
            await new Promise((resolve) => setTimeout(resolve, REFRESH_RETRY_DELAY_MS * (attempt + 1)));
            continue;
          }

          const body = await this.parseApiResponse<{ access_token: string }>(res);
          if (body.data?.access_token) {
            this.onTokenRefresh?.(body.data.access_token);
            return { status: 'success', token: body.data.access_token };
          }
          return { status: 'unavailable' };
        }
        return { status: 'unavailable' };
      } finally {
        this.refreshPromise = null;
      }
    })();
    return this.refreshPromise;
  }

  async get<T>(path: string): Promise<ApiResponse<T>> {
    return this.doFetch<T>(path, { method: 'GET' });
  }

  async post<T>(path: string, body?: unknown): Promise<ApiResponse<T>> {
    return this.doFetch<T>(path, {
      method: 'POST',
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
  }

  async postForm<T>(path: string, formData: FormData): Promise<ApiResponse<T>> {
    return this.doFetch<T>(path, {
      method: 'POST',
      body: formData,
    });
  }

  async patch<T>(path: string, body?: unknown): Promise<ApiResponse<T>> {
    return this.doFetch<T>(path, {
      method: 'PATCH',
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
  }

  async delete<T>(path: string): Promise<ApiResponse<T>> {
    return this.doFetch<T>(path, { method: 'DELETE' });
  }

  async put<T>(path: string, body: unknown): Promise<ApiResponse<T>> {
    return this.doFetch<T>(path, { method: 'PUT', body: JSON.stringify(body) });
  }

  /**
   * Proactively exchange the refresh-token cookie for a new access token.
   * Returns the new access token, or null if refresh failed (no/invalid cookie).
   */
  async refreshAccessToken(): Promise<string | null> {
    const result = await this.refreshToken();
    if (result.status === 'unauthorized') this.onUnauthorized?.();
    return result.status === 'success' ? result.token : null;
  }

  async refreshAccessTokenResult(): Promise<RefreshAccessTokenResult> {
    return this.refreshToken();
  }

  handleUnauthorized(): void {
    this.onUnauthorized?.();
  }
}
