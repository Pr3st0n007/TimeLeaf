import type { FastifyInstance } from 'fastify';
import { createTestUser, type TestUser } from './fixtures.js';

export async function loginAndGetToken(app: FastifyInstance, username: string, password: string): Promise<string> {
  const res = await app.inject({
    method: 'POST',
    url: '/api/v1/auth/login',
    payload: { username, password },
  });
  const body = JSON.parse(res.body) as { data?: { access_token?: string }; error?: { message?: string } };
  if (res.statusCode !== 200 || !body.data?.access_token) {
    throw new Error(`Login failed (${res.statusCode}): ${body.error?.message ?? res.body}`);
  }
  return body.data.access_token;
}

export async function createAndLoginTestUser(
  app: FastifyInstance,
  overrides: Partial<TestUser> = {},
): Promise<{ user: TestUser; accessToken: string }> {
  const user = await createTestUser(overrides);
  const accessToken = await loginAndGetToken(app, user.username, user.password);
  return { user, accessToken };
}
