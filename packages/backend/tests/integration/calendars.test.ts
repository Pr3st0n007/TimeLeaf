import { describe, it, expect, beforeAll, afterAll, beforeEach } from '@jest/globals';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';
import type { FastifyInstance } from 'fastify';

let app: FastifyInstance;

beforeAll(async () => {
  app = await buildApp();
  await app.ready();
});

afterAll(async () => {
  await app.close();
  await closeTestDb();
});

beforeEach(async () => {
  await cleanupTestDb();
});

async function loginAndGetToken(email: string, password: string): Promise<string> {
  const res = await app.inject({
    method: 'POST', url: '/api/v1/auth/login',
    payload: { email, password },
  });
  const body = JSON.parse(res.body);
  return body.data.access_token;
}

describe('Calendars', () => {
  it('creates and lists calendars', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(user.email, user.password);

    const create = await app.inject({
      method: 'POST', url: '/api/v1/calendars',
      headers: { authorization: `Bearer ${token}` },
      payload: { name: 'My Calendar', color: '#FF0000' },
    });
    expect(create.statusCode).toBe(201);

    const list = await app.inject({
      method: 'GET', url: '/api/v1/calendars',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(list.statusCode).toBe(200);
    const body = JSON.parse(list.body);
    expect(body.data.length).toBeGreaterThan(0);
  });
});
