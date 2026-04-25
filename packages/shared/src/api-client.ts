import type { ApiResponse } from './errors.js';

export interface ApiClientOptions {
  baseUrl: string;
  getAccessToken?: () => string | null;
  onTokenRefresh?: (newToken: string) => void;
  onUnauthorized?: () => void;
}

export class ApiClient {
  private baseUrl: string;
  private getAccessToken?: () => string | null;
  private onTokenRefresh?: (newToken: string) => void;
  private onUnauthorized?: () => void;
  private refreshPromise: Promise<string | null> | null = null;

  constructor(options: ApiClientOptions) {
    this.baseUrl = options.baseUrl;
    this.getAccessToken = options.getAccessToken;
    this.onTokenRefresh = options.onTokenRefresh;
    this.onUnauthorized = options.onUnauthorized;
  }

  private async doFetch<T>(
    path: string,
    init: RequestInit = {},
    retry = true,
  ): Promise<ApiResponse<T>> {
    const token = this.getAccessToken?.();
    const headers: Record<string, string> = {
      'Content-Type': 'application/json',
      ...(init.headers as Record<string, string> ?? {}),
    };
    if (token) {
      headers['Authorization'] = `Bearer ${token}`;
    }

    const res = await fetch(`${this.baseUrl}${path}`, { ...init, headers, credentials: 'include' });

    if (res.status === 401 && retry) {
      const newToken = await this.refreshToken();
      if (newToken) {
        return this.doFetch<T>(path, init, false);
      } else {
        this.onUnauthorized?.();
        return { data: null, error: { code: 'UNAUTHORIZED', message: 'Session expired' } };
      }
    }

    const body = await res.json() as ApiResponse<T>;
    return body;
  }

  private async refreshToken(): Promise<string | null> {
    if (this.refreshPromise) return this.refreshPromise;
    this.refreshPromise = (async () => {
      try {
        const res = await fetch(`${this.baseUrl}/api/v1/auth/refresh`, {
          method: 'POST',
          credentials: 'include',
        });
        if (!res.ok) return null;
        const body = await res.json() as ApiResponse<{ access_token: string }>;
        if (body.data?.access_token) {
          this.onTokenRefresh?.(body.data.access_token);
          return body.data.access_token;
        }
        return null;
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

  async patch<T>(path: string, body?: unknown): Promise<ApiResponse<T>> {
    return this.doFetch<T>(path, {
      method: 'PATCH',
      body: body !== undefined ? JSON.stringify(body) : undefined,
    });
  }

  async delete<T>(path: string): Promise<ApiResponse<T>> {
    return this.doFetch<T>(path, { method: 'DELETE' });
  }
}
