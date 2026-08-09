import { NextResponse } from 'next/server';
import { cookies } from 'next/headers';
import { resolveInternalApiUrl } from '@/lib/internal-api-url';

export async function POST() {
  const cookieStore = await cookies();
  const refreshToken = cookieStore.get('refresh_token')?.value;

  // Possession of the refresh token is enough to revoke it server-side; the
  // access token lives only in client memory and is never available here.
  if (refreshToken) {
    const apiUrl = resolveInternalApiUrl();
    await fetch(`${apiUrl}/api/v1/auth/logout`, {
      method: 'POST',
      headers: { Cookie: `refresh_token=${refreshToken}` },
    }).catch(() => undefined);
  }

  const response = NextResponse.json({ success: true });
  response.cookies.delete('refresh_token');
  return response;
}
