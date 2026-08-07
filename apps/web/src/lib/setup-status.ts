import type { ApiResponse, SetupStatus } from '@timeleaf/shared';

export async function fetchSetupStatus(): Promise<SetupStatus | null> {
  try {
    const res = await fetch('/api/v1/setup/status', {
      method: 'GET',
      credentials: 'include',
      cache: 'no-store',
    });
    const body = await res.json() as ApiResponse<SetupStatus>;
    return body.data ?? null;
  } catch {
    return null;
  }
}
