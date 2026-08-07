import { NextResponse } from 'next/server';
import type { NextRequest } from 'next/server';

const PUBLIC_PATHS = ['/login', '/register', '/setup', '/api/auth', '/api/v1'];

export function middleware(request: NextRequest) {
  const { pathname } = request.nextUrl;
  const isPublic = PUBLIC_PATHS.some((p) => pathname.startsWith(p));
  // Use the httpOnly refresh_token cookie as the session signal.
  // The access token lives only in memory (Zustand); it is never stored in a
  // JS-readable cookie so it cannot be exfiltrated by XSS.
  // API routes use Authorization header (Bearer token), not refresh_token.
  const hasSession = request.cookies.has('refresh_token');

  if (!isPublic && !hasSession) {
    const url = request.nextUrl.clone();
    url.pathname = '/login';
    url.searchParams.set('from', pathname);
    return NextResponse.redirect(url);
  }

  return NextResponse.next();
}

export const config = {
  matcher: ['/((?!_next/static|_next/image|favicon.ico).*)'],
};
