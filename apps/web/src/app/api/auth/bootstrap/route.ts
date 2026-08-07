import { NextResponse } from 'next/server';

/**
 * Proxy for POST /api/v1/setup/bootstrap.
 *
 * This preserves the refresh cookie on the Next.js origin and normalizes
 * cookie Path so middleware-protected routes can read it.
 */
export async function POST(req: Request) {
  const body = await req.text();
  const apiUrl =
    process.env['INTERNAL_API_URL'] ??
    process.env['BACKEND_URL'] ??
    process.env['NEXT_PUBLIC_API_URL'] ??
    'http://backend:3000';

  const upstream = await fetch(`${apiUrl}/api/v1/setup/bootstrap`, {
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
    const rewritten = /;\s*Path=/i.test(cookie)
      ? cookie.replace(/;\s*Path=[^;]*/i, '; Path=/')
      : `${cookie}; Path=/`;
    response.headers.append('set-cookie', rewritten);
  }

  return response;
}
