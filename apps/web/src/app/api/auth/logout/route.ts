import { NextResponse } from 'next/server';
import { cookies } from 'next/headers';

export async function POST() {
  const cookieStore = await cookies();
  const refreshToken = cookieStore.get('refresh_token')?.value;
  const accessToken = cookieStore.get('access_token')?.value;

  if (refreshToken && accessToken) {
    // Server-side URL — see ../login/route.ts for the rationale.
    const apiUrl =
      process.env['INTERNAL_API_URL'] ??
      process.env['BACKEND_URL'] ??
      process.env['NEXT_PUBLIC_API_URL'] ??
      'http://backend:3000';
    await fetch(`${apiUrl}/api/v1/auth/logout`, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${accessToken}`,
        Cookie: `refresh_token=${refreshToken}`,
      },
    });
  }

  const response = NextResponse.json({ success: true });
  response.cookies.delete('access_token');
  response.cookies.delete('refresh_token');
  return response;
}
