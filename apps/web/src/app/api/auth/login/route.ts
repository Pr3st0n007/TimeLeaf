import { NextResponse } from 'next/server';

/**
 * Proxy for POST /api/v1/auth/login.
 *
 * Why this route exists:
 *  - The browser must call a same-origin endpoint so the `refresh_token`
 *    HttpOnly cookie set by the backend is bound to the Next.js host (the
 *    middleware reads it to gate protected pages).
 *  - The backend issues the cookie with `Path=/api/v1/auth` to limit its
 *    surface; we rewrite it to `Path=/` so the middleware and the other
 *    proxy routes (refresh/logout) can see it.
 */
export async function POST(req: Request) {
  const body = await req.text();
  // Server-side URL — must be reachable from the Next.js process. In Docker
  // Compose this is typically `http://backend:3000`. NEXT_PUBLIC_API_URL is
  // for the browser and may differ (e.g. `http://localhost:3000`).
  const apiUrl =
    process.env['INTERNAL_API_URL'] ??
    process.env['BACKEND_URL'] ??
    process.env['NEXT_PUBLIC_API_URL'] ??
    'http://backend:3000';

  const upstream = await fetch(`${apiUrl}/api/v1/auth/login`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body,
  });

  const payload = await upstream.json().catch(() => ({ data: null, error: { code: 'BAD_GATEWAY', message: 'Invalid response from backend' } }));
  const response = NextResponse.json(payload, { status: upstream.status });

  const setCookies: string[] =
    typeof upstream.headers.getSetCookie === 'function'
      ? upstream.headers.getSetCookie()
      : ([upstream.headers.get('set-cookie')].filter((v): v is string => v !== null));

  for (const cookie of setCookies) {
    // Rewrite `Path=/api/v1/auth` (or any other) to `Path=/` so the cookie
    // is sent on every request that the Next.js middleware inspects.
    const rewritten = /;\s*Path=/i.test(cookie)
      ? cookie.replace(/;\s*Path=[^;]*/i, '; Path=/')
      : `${cookie}; Path=/`;
    response.headers.append('set-cookie', rewritten);
  }

  return response;
}
