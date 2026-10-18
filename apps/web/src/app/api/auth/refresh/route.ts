import { NextResponse } from 'next/server';
import { cookies } from 'next/headers';
import { resolveInternalApiUrl } from '@/lib/internal-api-url';
import { rewriteProxyCookie } from '@/lib/proxy-cookie';

function unauthorizedResponse() {
  const response = NextResponse.json({ error: 'Refresh failed' }, { status: 401 });
  response.cookies.delete('refresh_token');
  return response;
}

function unavailableResponse(status = 503) {
  return NextResponse.json({ error: 'Refresh temporarily unavailable' }, { status });
}

export async function POST(request: Request) {
  const cookieStore = await cookies();
  const refreshToken = cookieStore.get('refresh_token')?.value;

  if (!refreshToken) {
    return unauthorizedResponse();
  }

  const apiUrl = resolveInternalApiUrl();
  let res: Response;
  try {
    res = await fetch(`${apiUrl}/api/v1/auth/refresh`, {
      method: 'POST',
      headers: { Cookie: `refresh_token=${refreshToken}` },
    });
  } catch {
    return unavailableResponse();
  }

  if (res.status === 401) {
    return unauthorizedResponse();
  }
  if (!res.ok) return unavailableResponse(res.status);

  let data: { data?: { access_token?: string; expires_in?: number } };
  try {
    data = await res.json() as { data?: { access_token?: string; expires_in?: number } };
  } catch {
    return unavailableResponse();
  }
  if (!data.data?.access_token) return unavailableResponse();
  const response = NextResponse.json(data);

  // Forward all Set-Cookie headers from the backend (e.g., rotated refresh_token).
  // Use getSetCookie() to preserve every individual header when multiple cookies are set.
  const setCookieValues: string[] =
    typeof res.headers.getSetCookie === 'function'
      ? res.headers.getSetCookie()
      : ([res.headers.get('set-cookie')].filter((v): v is string => v !== null));

  for (const cookie of setCookieValues) {
    response.headers.append('set-cookie', rewriteProxyCookie(cookie, request));
  }

  // The access token is kept in memory only (Zustand); do not store it in any cookie.
  return response;
}
