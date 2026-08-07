import { NextResponse } from 'next/server';
import { resolveInternalApiUrl } from '@/lib/internal-api-url';
import type { ApiResponse, SetupStatus } from '@timeleaf/shared';

const SETUP_STATUS_TIMEOUT_MS = 1500;

export async function GET() {
  const apiUrl = resolveInternalApiUrl();
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), SETUP_STATUS_TIMEOUT_MS);

  try {
    const upstream = await fetch(`${apiUrl}/api/v1/setup/status`, {
      method: 'GET',
      cache: 'no-store',
      headers: { accept: 'application/json' },
      signal: controller.signal,
    });

    const payload = await upstream.json().catch(() => ({
      data: null,
      error: { code: 'BAD_GATEWAY', message: 'Invalid response from backend' },
    })) as ApiResponse<SetupStatus>;

    if (!upstream.ok) {
      const normalized: ApiResponse<SetupStatus> = {
        data: null,
        error: {
          code: 'SETUP_STATUS_UNAVAILABLE',
          message: 'Setup status unavailable',
        },
      };

      return NextResponse.json(normalized, { status: 200 });
    }

    return NextResponse.json(payload, { status: upstream.status });
  } catch {
    const payload: ApiResponse<SetupStatus> = {
      data: null,
      error: {
        code: 'BACKEND_UNAVAILABLE',
        message: 'Backend is unavailable',
      },
    };

    // Return a non-5xx response so login/setup screens can degrade gracefully.
    return NextResponse.json(payload, { status: 200 });
  } finally {
    clearTimeout(timeout);
  }
}