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

  it('includes calendar creates and deletions in sync changes', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(user.email, user.password);
    const since = new Date(Date.now() - 60_000).toISOString();

    const create = await app.inject({
      method: 'POST',
      url: '/api/v1/calendars',
      headers: { authorization: `Bearer ${token}` },
      payload: { name: 'Synced Calendar', color: '#008800' },
    });
    expect(create.statusCode).toBe(201);
    const createdBody = JSON.parse(create.body);
    const calendarId = createdBody.data.id as string;

    const createdChanges = await app.inject({
      method: 'GET',
      url: `/api/v1/sync/changes?updated_after=${encodeURIComponent(since)}`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(createdChanges.statusCode).toBe(200);
    const createdChangesBody = JSON.parse(createdChanges.body);
    expect(createdChangesBody.data.calendars).toEqual(
      expect.arrayContaining([
        expect.objectContaining({ id: calendarId, deleted_at: null }),
      ]),
    );

    const remove = await app.inject({
      method: 'DELETE',
      url: `/api/v1/calendars/${calendarId}`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(remove.statusCode).toBe(200);

    const deletedChanges = await app.inject({
      method: 'GET',
      url: `/api/v1/sync/changes?updated_after=${encodeURIComponent(since)}`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(deletedChanges.statusCode).toBe(200);
    const deletedChangesBody = JSON.parse(deletedChanges.body);
    expect(deletedChangesBody.data.calendars).toEqual(
      expect.arrayContaining([
        expect.objectContaining({ id: calendarId, deleted_at: expect.any(String) }),
      ]),
    );
  });
});
