import { describe, it, expect, beforeAll, afterAll, beforeEach, jest } from '@jest/globals';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';
import { loginAndGetToken } from '../helpers/auth.js';
import { dispatchPushToUser } from '../../src/notifications/ntfy.js';
import * as pushRepo from '../../src/notifications/push-devices.repo.js';
import * as notificationRepo from '../../src/notifications/notifications.repo.js';
import { createAndDispatch } from '../../src/notifications/notifications.service.js';
import { dispatchDueNotifications } from '../../src/notifications/reminder-dispatcher.js';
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
    const token = await loginAndGetToken(app, user.username, user.password);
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
    const token = await loginAndGetToken(app, user.username, user.password);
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
    const token = await loginAndGetToken(app, user.username, user.password);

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
    const tokenA = await loginAndGetToken(app, userA.username, userA.password);
    const tokenB = await loginAndGetToken(app, userB.username, userB.password);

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
    const tokenA = await loginAndGetToken(app, userA.username, userA.password);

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

    const sent = await dispatchPushToUser(user.id, {
      title: 'Hi',
      message: 'There',
      tags: [
        'notification:5c3a5da4-a877-4702-bb31-08dc02facf3a',
        'account:a849ee81-5bc6-4f90-b60f-cdfbd452a1e2',
        'type:event_update',
        'target:event',
        'event:1cbd137c-0056-462f-8fdb-9d8d13796e67',
      ],
    });

    expect(sent).toBe(true);
    expect(mockFetch).toHaveBeenCalledTimes(2);
    const urls = mockFetch.mock.calls.map((c) => c[0]).sort();
    expect(urls).toEqual(['https://ntfy.example.com/a', 'https://ntfy.example.com/b']);
    const request = mockFetch.mock.calls[0]?.[1] as RequestInit;
    expect(request.headers).toMatchObject({
      'Content-Type': 'application/json',
      Title: 'Hi',
    });
    expect(JSON.parse(String(request.body))).toEqual({
      id: '5c3a5da4-a877-4702-bb31-08dc02facf3a',
      title: 'Hi',
      message: 'There',
      tags: [
        'notification:5c3a5da4-a877-4702-bb31-08dc02facf3a',
        'account:a849ee81-5bc6-4f90-b60f-cdfbd452a1e2',
        'type:event_update',
        'target:event',
        'event:1cbd137c-0056-462f-8fdb-9d8d13796e67',
      ],
    });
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

  it('does not queue a retroactive push when the user has no devices', async () => {
    const user = await createTestUser();
    const mockFetch = jest.fn(async () => new Response('ok', { status: 200 }));
    globalThis.fetch = mockFetch as unknown as typeof fetch;
    const sent = await dispatchPushToUser(user.id, { title: 'X', message: 'Y' });
    expect(sent).toBe(true);
    expect(mockFetch).not.toHaveBeenCalled();
  });

  it('marks an event terminal when no device is registered', async () => {
    const user = await createTestUser();
    const mockFetch = jest.fn(async () => new Response('ok', { status: 200 }));
    globalThis.fetch = mockFetch as unknown as typeof fetch;

    const notification = await createAndDispatch({
      user_id: user.id,
      reference_type: 'event',
      reference_id: '1cbd137c-0056-462f-8fdb-9d8d13796e67',
      type: 'new_event',
      channel: 'browser',
      payload: {},
      trigger_at: new Date(),
    });

    expect(mockFetch).not.toHaveBeenCalled();
    const [stored] = await getTestDb()<{ sent_at: Date | null }[]>`
      SELECT sent_at FROM notifications WHERE id = ${notification.id}
    `;
    expect(stored.sent_at).not.toBeNull();
    await pushRepo.upsertPushDevice({
      userId: user.id,
      endpoint: 'https://ntfy.example.com/late',
      instanceId: 'late-device',
    });
    await dispatchDueNotifications();
    expect(mockFetch).not.toHaveBeenCalled();
  });

  it('dispatches every existing push category through its saved preference', async () => {
    const user = await createTestUser();
    await pushRepo.upsertPushDevice({
      userId: user.id,
      endpoint: 'https://ntfy.example.com/category-test',
      instanceId: 'category-device',
    });
    const mockFetch = jest.fn(async () => new Response('ok', { status: 200 }));
    globalThis.fetch = mockFetch as unknown as typeof fetch;
    const cases = [
      ['new_event', 'event'],
      ['event_update', 'event'],
      ['calendar_invite', 'calendar'],
      ['reminder', 'event'],
      ['task_assignment', 'task'],
      ['event_activity', 'event'],
      ['calendar_membership', 'calendar'],
    ] as const;

    for (const [type, referenceType] of cases) {
      await createAndDispatch({
        user_id: user.id,
        reference_type: referenceType,
        reference_id: '1cbd137c-0056-462f-8fdb-9d8d13796e67',
        type,
        channel: 'browser',
        payload: {},
        trigger_at: new Date(),
      });
    }

    expect(mockFetch).toHaveBeenCalledTimes(cases.length);
    const sentTypes = await getTestDb()<{ type: string }[]>`
      SELECT type FROM notifications WHERE user_id = ${user.id} AND sent_at IS NOT NULL
    `;
    expect(sentTypes.map(({ type }) => type).sort()).toEqual(cases.map(([type]) => type).sort());
  });

  it('preserves the inbox entry without dispatch when its category is disabled', async () => {
    const user = await createTestUser();
    await pushRepo.upsertPushDevice({
      userId: user.id,
      endpoint: 'https://ntfy.example.com/preference-test',
      instanceId: 'preference-device',
    });
    const preferences = await notificationRepo.getPushPreferences(user.id);
    await notificationRepo.savePushPreferences(user.id, {
      ...preferences,
      event_activity: false,
    });
    const mockFetch = jest.fn(async () => new Response('ok', { status: 200 }));
    globalThis.fetch = mockFetch as unknown as typeof fetch;

    const notification = await createAndDispatch({
      user_id: user.id,
      reference_type: 'event',
      reference_id: '1cbd137c-0056-462f-8fdb-9d8d13796e67',
      type: 'event_activity',
      channel: 'browser',
      payload: {},
      trigger_at: new Date(),
    });

    expect(mockFetch).not.toHaveBeenCalled();
    const [stored] = await getTestDb()<{ sent_at: Date | null; read_at: Date | null }[]>`
      SELECT sent_at, read_at FROM notifications WHERE id = ${notification.id}
    `;
    expect(stored.sent_at).not.toBeNull();
    expect(stored.read_at).toBeNull();
  });
});
