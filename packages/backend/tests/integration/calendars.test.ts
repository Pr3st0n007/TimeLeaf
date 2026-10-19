import { describe, it, expect, beforeAll, afterAll, beforeEach } from '@jest/globals';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';
import { loginAndGetToken } from '../helpers/auth.js';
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

describe('Calendars', () => {
  it('creates and lists calendars', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);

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

  it('stores independent default attendee and assignee modes for group calendars', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: `Bearer ${token}` };
    const groupResponse = await app.inject({
      method: 'POST', url: '/api/v1/groups', headers, payload: { name: 'Family' },
    });
    const groupId = groupResponse.json().data.id as string;

    const created = await app.inject({
      method: 'POST', url: '/api/v1/calendars', headers,
      payload: { group_id: groupId, name: 'Family calendar' },
    });
    expect(created.statusCode).toBe(201);
    expect(created.json().data).toMatchObject({
      default_event_assignment: 'all',
      default_task_assignment: 'all',
    });

    const updated = await app.inject({
      method: 'PATCH', url: `/api/v1/calendars/${created.json().data.id}`, headers,
      payload: { default_event_assignment: 'none', default_task_assignment: 'creator' },
    });
    expect(updated.statusCode).toBe(200);
    expect(updated.json().data).toMatchObject({
      default_event_assignment: 'none',
      default_task_assignment: 'creator',
    });
  });

  it('includes calendar creates and deletions in sync changes', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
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
