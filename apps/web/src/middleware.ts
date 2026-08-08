import { NextResponse } from 'next/server';
import type { NextRequest } from 'next/server';
import { resolveInternalApiUrl } from '@/lib/internal-api-url';

const PUBLIC_PATHS = ['/login', '/register', '/setup', '/api/auth', '/api/setup', '/api/v1'];
const SETUP_STATUS_TIMEOUT_MS = 1500;

async function fetchSetupStatus() {
  const apiUrl = resolveInternalApiUrl();
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), SETUP_STATUS_TIMEOUT_MS);

  try {
    const response = await fetch(new URL('/api/v1/setup/status', apiUrl), {
      method: 'GET',
      cache: 'no-store',
      headers: { accept: 'application/json' },
      signal: controller.signal,
    });

    if (!response.ok) {
      return null;
    }

    const payload = await response.json() as { data?: { needs_setup?: boolean } | null };
    return payload.data ?? null;
  } catch {
    return null;
  } finally {
    clearTimeout(timeout);
  }
}

export async function middleware(request: NextRequest) {
  const { pathname } = request.nextUrl;
  const isPublic = PUBLIC_PATHS.some((p) => pathname.startsWith(p));
  const setupStatus = await fetchSetupStatus();
  const needsSetup = setupStatus?.needs_setup === true;
  // Use the httpOnly refresh_token cookie as the session signal.
  // The access token lives only in memory (Zustand); it is never stored in a
  // JS-readable cookie so it cannot be exfiltrated by XSS.
  // API routes use Authorization header (Bearer token), not refresh_token.
  const hasSession = request.cookies.has('refresh_token');

  if (needsSetup) {
    if (pathname.startsWith('/api/')) {
      return NextResponse.next();
    }

    if (pathname !== '/setup') {
      const url = request.nextUrl.clone();
      url.pathname = '/setup';
      url.search = '';
      return NextResponse.redirect(url);
    }

    return NextResponse.next();
  }

  if (pathname === '/setup') {
    const url = request.nextUrl.clone();
    url.pathname = hasSession ? '/calendar' : '/login';
    url.search = '';
    return NextResponse.redirect(url);
  }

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
