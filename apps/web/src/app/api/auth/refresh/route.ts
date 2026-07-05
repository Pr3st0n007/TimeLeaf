import { NextResponse } from 'next/server';
import { cookies } from 'next/headers';

export async function POST() {
  const cookieStore = await cookies();
  const refreshToken = cookieStore.get('refresh_token')?.value;

  if (!refreshToken) {
    return NextResponse.json({ error: 'No refresh token' }, { status: 401 });
  }

  // Server-side URL — see ../login/route.ts for the rationale.
  const apiUrl =
    process.env['INTERNAL_API_URL'] ??
    process.env['BACKEND_URL'] ??
    process.env['NEXT_PUBLIC_API_URL'] ??
    'http://backend:3000';
  const res = await fetch(`${apiUrl}/api/v1/auth/refresh`, {
    method: 'POST',
    headers: { Cookie: `refresh_token=${refreshToken}` },
  });

  if (!res.ok) {
    return NextResponse.json({ error: 'Refresh failed' }, { status: 401 });
  }

  const data = await res.json() as { data: { access_token: string; expires_in: number } };
  const response = NextResponse.json(data);

  // Forward all Set-Cookie headers from the backend (e.g., rotated refresh_token).
  // Use getSetCookie() to preserve every individual header when multiple cookies are set.
  const setCookieValues: string[] =
    typeof res.headers.getSetCookie === 'function'
      ? res.headers.getSetCookie()
      : ([res.headers.get('set-cookie')].filter((v): v is string => v !== null));

  for (const cookie of setCookieValues) {
    // The backend issues the cookie with `Path=/api/v1/auth`; rewrite to `/`
    // so it is sent to every Next.js request (middleware + proxy routes).
    const rewritten = /;\s*Path=/i.test(cookie)
      ? cookie.replace(/;\s*Path=[^;]*/i, '; Path=/')
      : `${cookie}; Path=/`;
    response.headers.append('set-cookie', rewritten);
  }

  // The access token is kept in memory only (Zustand); do not store it in any cookie.
  return response;
}
