import { describe, it, expect, beforeAll, afterAll, beforeEach, jest } from '@jest/globals';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';
import { dispatchPushToUser } from '../../src/notifications/ntfy.js';
import * as pushRepo from '../../src/notifications/push-devices.repo.js';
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
    method: 'POST',
    url: '/api/v1/auth/login',
    payload: { email, password },
  });
  return JSON.parse(res.body).data.access_token;
}

describe('PUT /api/v1/devices/push', () => {
  it('returns 401 without a token', async () => {
    const res = await app.inject({
      method: 'PUT',
      url: '/api/v1/devices/push',
      payload: { endpoint: 'https://ntfy.example.com/topic', instanceId: 'inst-1' },
    });
    expect(res.statusCode).toBe(401);
  });

  it('returns 400 on invalid payload', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(user.email, user.password);
    const res = await app.inject({
      method: 'PUT',
      url: '/api/v1/devices/push',
      headers: { authorization: `Bearer ${token}` },
      payload: { endpoint: 'not-a-url', instanceId: '' },
    });
    expect(res.statusCode).toBe(400);
    const body = JSON.parse(res.body);
    expect(body.error.code).toBe('VALIDATION_ERROR');
  });

  it('registers a push device for the authenticated user', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(user.email, user.password);
    const res = await app.inject({
      method: 'PUT',
      url: '/api/v1/devices/push',
      headers: { authorization: `Bearer ${token}` },
      payload: { endpoint: 'https://ntfy.example.com/topic1', instanceId: 'inst-1' },
    });
    expect(res.statusCode).toBe(200);
    const body = JSON.parse(res.body);
    expect(body.data.instanceId).toBe('inst-1');
    expect(body.data.endpoint).toBe('https://ntfy.example.com/topic1');
    expect(body.data.id).toMatch(/^[0-9a-f-]{36}$/);

    const sql = getTestDb();
    const rows = await sql`SELECT user_id, endpoint FROM push_devices WHERE instance_id = 'inst-1'`;
    expect(rows.length).toBe(1);
    expect(rows[0]!.user_id).toBe(user.id);
  });

  it('upserts on conflict — same instanceId updates endpoint without duplicate row', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(user.email, user.password);

    await app.inject({
      method: 'PUT',
      url: '/api/v1/devices/push',
      headers: { authorization: `Bearer ${token}` },
      payload: { endpoint: 'https://ntfy.example.com/old', instanceId: 'inst-A' },
    });
    const res2 = await app.inject({
      method: 'PUT',
      url: '/api/v1/devices/push',
      headers: { authorization: `Bearer ${token}` },
      payload: { endpoint: 'https://ntfy.example.com/new', instanceId: 'inst-A' },
    });
    expect(res2.statusCode).toBe(200);
    expect(JSON.parse(res2.body).data.endpoint).toBe('https://ntfy.example.com/new');

    const sql = getTestDb();
    const rows = await sql`SELECT id, endpoint FROM push_devices WHERE instance_id = 'inst-A'`;
    expect(rows.length).toBe(1);
    expect(rows[0]!.endpoint).toBe('https://ntfy.example.com/new');
  });

  it('reassigns a device to a different user on the same instance', async () => {
    const userA = await createTestUser();
    const userB = await createTestUser();
    const tokenA = await loginAndGetToken(userA.email, userA.password);
    const tokenB = await loginAndGetToken(userB.email, userB.password);

    await app.inject({
      method: 'PUT',
      url: '/api/v1/devices/push',
      headers: { authorization: `Bearer ${tokenA}` },
      payload: { endpoint: 'https://ntfy.example.com/x', instanceId: 'shared-device' },
    });
    await app.inject({
      method: 'PUT',
      url: '/api/v1/devices/push',
      headers: { authorization: `Bearer ${tokenB}` },
      payload: { endpoint: 'https://ntfy.example.com/y', instanceId: 'shared-device' },
    });

    const sql = getTestDb();
    const rows = await sql`SELECT user_id, endpoint FROM push_devices WHERE instance_id = 'shared-device'`;
    expect(rows.length).toBe(1);
    expect(rows[0]!.user_id).toBe(userB.id);
    expect(rows[0]!.endpoint).toBe('https://ntfy.example.com/y');
  });
});

describe('DELETE /api/v1/devices/push/:instanceId', () => {
  it('returns 401 without a token', async () => {
    const res = await app.inject({
      method: 'DELETE',
      url: '/api/v1/devices/push/some-instance',
    });
    expect(res.statusCode).toBe(401);
  });

  it('deletes only the caller-owned device', async () => {
    const userA = await createTestUser();
    const userB = await createTestUser();
    const tokenA = await loginAndGetToken(userA.email, userA.password);

    await pushRepo.upsertPushDevice({
      userId: userA.id,
      endpoint: 'https://ntfy.example.com/a',
      instanceId: 'inst-own',
    });
    await pushRepo.upsertPushDevice({
      userId: userB.id,
      endpoint: 'https://ntfy.example.com/b',
      instanceId: 'inst-other',
    });

    // Owner deletes their own device → 204 and row gone.
    const res1 = await app.inject({
      method: 'DELETE',
      url: '/api/v1/devices/push/inst-own',
      headers: { authorization: `Bearer ${tokenA}` },
    });
    expect(res1.statusCode).toBe(204);

    // Same caller tries to delete somebody else's device → still 204 (idempotent), row preserved.
    const res2 = await app.inject({
      method: 'DELETE',
      url: '/api/v1/devices/push/inst-other',
      headers: { authorization: `Bearer ${tokenA}` },
    });
    expect(res2.statusCode).toBe(204);

    const sql = getTestDb();
    const remaining = await sql<{ instance_id: string }[]>`SELECT instance_id FROM push_devices ORDER BY instance_id`;
    expect(remaining.map((r) => r.instance_id)).toEqual(['inst-other']);
  });
});

describe('dispatchPushToUser', () => {
  const realFetch = globalThis.fetch;
  afterAll(() => {
    globalThis.fetch = realFetch;
  });

  it('POSTs to every device endpoint for the user', async () => {
    const user = await createTestUser();
    await pushRepo.upsertPushDevice({ userId: user.id, endpoint: 'https://ntfy.example.com/a', instanceId: 'd1' });
    await pushRepo.upsertPushDevice({ userId: user.id, endpoint: 'https://ntfy.example.com/b', instanceId: 'd2' });

    const mockFetch = jest.fn(async () => new Response('ok', { status: 200 }));
    globalThis.fetch = mockFetch as unknown as typeof fetch;

    await dispatchPushToUser(user.id, { title: 'Hi', message: 'There' });

    expect(mockFetch).toHaveBeenCalledTimes(2);
    const urls = mockFetch.mock.calls.map((c) => c[0]).sort();
    expect(urls).toEqual(['https://ntfy.example.com/a', 'https://ntfy.example.com/b']);
  });

  it('removes a device whose endpoint returns 410 Gone', async () => {
    const user = await createTestUser();
    await pushRepo.upsertPushDevice({ userId: user.id, endpoint: 'https://ntfy.example.com/gone', instanceId: 'gone-1' });
    await pushRepo.upsertPushDevice({ userId: user.id, endpoint: 'https://ntfy.example.com/ok', instanceId: 'ok-1' });

    const mockFetch = jest.fn(async (url: unknown) => {
      if (typeof url === 'string' && url.endsWith('/gone')) return new Response('', { status: 410 });
      return new Response('ok', { status: 200 });
    });
    globalThis.fetch = mockFetch as unknown as typeof fetch;

    await dispatchPushToUser(user.id, { title: 'Hi', message: 'There' });

    const remaining = await pushRepo.listPushDevicesForUser(user.id);
    expect(remaining.map((d) => d.instance_id).sort()).toEqual(['ok-1']);
  });

  it('is a no-op when the user has no devices', async () => {
    const user = await createTestUser();
    const mockFetch = jest.fn(async () => new Response('ok', { status: 200 }));
    globalThis.fetch = mockFetch as unknown as typeof fetch;
    await dispatchPushToUser(user.id, { title: 'X', message: 'Y' });
    expect(mockFetch).not.toHaveBeenCalled();
  });
});
