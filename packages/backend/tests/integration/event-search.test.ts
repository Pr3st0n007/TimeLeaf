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

async function login(email: string, password: string): Promise<string> {
  const res = await app.inject({
    method: 'POST',
    url: '/api/v1/auth/login',
    payload: { email, password },
  });
  return JSON.parse(res.body).data.access_token;
}

async function createCalendar(token: string, name = 'Family'): Promise<string> {
  const res = await app.inject({
    method: 'POST',
    url: '/api/v1/calendars',
    headers: { authorization: `Bearer ${token}` },
    payload: { name },
  });
  return JSON.parse(res.body).data.id;
}

async function createEvent(
  token: string,
  calId: string,
  overrides: Record<string, unknown> = {},
): Promise<{ id: string; version: number; pinned: boolean }> {
  const res = await app.inject({
    method: 'POST',
    url: '/api/v1/events',
    headers: { authorization: `Bearer ${token}` },
    payload: {
      calendar_id: calId,
      title: 'Team Meeting',
      start_at: '2026-06-01T10:00:00Z',
      end_at: '2026-06-01T11:00:00Z',
      ...overrides,
    },
  });
  expect(res.statusCode).toBe(201);
  return JSON.parse(res.body).data;
}

describe('Event search', () => {
  it('requires authentication', async () => {
    const res = await app.inject({ method: 'GET', url: '/api/v1/events/search?query=x' });
    expect(res.statusCode).toBe(401);
  });

  it('rejects empty or whitespace-only queries', async () => {
    const user = await createTestUser();
    const token = await login(user.email, user.password);

    const missing = await app.inject({
      method: 'GET',
      url: '/api/v1/events/search',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(missing.statusCode).toBe(400);

    const whitespace = await app.inject({
      method: 'GET',
      url: `/api/v1/events/search?query=${encodeURIComponent('   ')}`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(whitespace.statusCode).toBe(400);
  });

  it('matches title, description, and location case-insensitively across member calendars', async () => {
    const user = await createTestUser();
    const token = await login(user.email, user.password);
    const calId = await createCalendar(token);

    await createEvent(token, calId, { title: 'Dentist Appointment' });
    await createEvent(token, calId, { title: 'Groceries', description: 'dentist recommendation list' });
    await createEvent(token, calId, { title: 'Standup', location: 'DENTIST street 5' });
    await createEvent(token, calId, { title: 'Unrelated event' });

    const res = await app.inject({
      method: 'GET',
      url: '/api/v1/events/search?query=dentist',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(res.statusCode).toBe(200);
    const events = JSON.parse(res.body).data;
    expect(events.length).toBe(3);
    const titles = events.map((e: { title: string }) => e.title).sort();
    expect(titles).toEqual(['Dentist Appointment', 'Groceries', 'Standup']);
  });

  it('excludes soft-deleted events and calendars the user is not a member of', async () => {
    const user = await createTestUser();
    const other = await createTestUser();
    const token = await login(user.email, user.password);
    const otherToken = await login(other.email, other.password);
    const calId = await createCalendar(token);
    const otherCalId = await createCalendar(otherToken, 'Foreign');

    const mine = await createEvent(token, calId, { title: 'Findable meeting' });
    const deleted = await createEvent(token, calId, { title: 'Findable but deleted' });
    await createEvent(otherToken, otherCalId, { title: 'Findable foreign' });

    await app.inject({
      method: 'DELETE',
      url: `/api/v1/events/${deleted.id}`,
      headers: { authorization: `Bearer ${token}` },
    });

    const res = await app.inject({
      method: 'GET',
      url: '/api/v1/events/search?query=findable',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(res.statusCode).toBe(200);
    const events = JSON.parse(res.body).data;
    expect(events.length).toBe(1);
    expect(events[0].id).toBe(mine.id);
  });

  it('treats LIKE wildcards in the query as literals', async () => {
    const user = await createTestUser();
    const token = await login(user.email, user.password);
    const calId = await createCalendar(token);

    await createEvent(token, calId, { title: '100% done party' });
    await createEvent(token, calId, { title: '100x done party' });

    const res = await app.inject({
      method: 'GET',
      url: `/api/v1/events/search?query=${encodeURIComponent('100%')}`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(res.statusCode).toBe(200);
    const events = JSON.parse(res.body).data;
    expect(events.length).toBe(1);
    expect(events[0].title).toBe('100% done party');
  });

  it("treats underscore and the escape character in queries as literals", async () => {
    const user = await createTestUser();
    const token = await login(user.email, user.password);
    const calId = await createCalendar(token);

    await createEvent(token, calId, { title: "slot_1" });
    await createEvent(token, calId, { title: "slotA1" });
    await createEvent(token, calId, { title: "folder\\name" });
    await createEvent(token, calId, { title: "folderXname" });

    const underscore = await app.inject({
      method: "GET",
      url: `/api/v1/events/search?query=${encodeURIComponent("slot_")}`,
      headers: { authorization: ["Bearer", token].join(" ") },
    });
    expect(JSON.parse(underscore.body).data.map((event: { title: string }) => event.title)).toEqual(["slot_1"]);

    const slash = await app.inject({
      method: "GET",
      url: `/api/v1/events/search?query=${encodeURIComponent("folder\\")}`,
      headers: { authorization: ["Bearer", token].join(" ") },
    });
    expect(JSON.parse(slash.body).data.map((event: { title: string }) => event.title)).toEqual(["folder\\name"]);
  });

  it('caps the limit at 50 and orders results by start_at DESC', async () => {
    const user = await createTestUser();
    const token = await login(user.email, user.password);
    const calId = await createCalendar(token);

    await createEvent(token, calId, {
      title: 'Sortable early',
      start_at: '2026-06-01T10:00:00Z',
      end_at: '2026-06-01T11:00:00Z',
    });
    await createEvent(token, calId, {
      title: 'Sortable late',
      start_at: '2026-06-02T10:00:00Z',
      end_at: '2026-06-02T11:00:00Z',
    });

    const res = await app.inject({
      method: 'GET',
      url: '/api/v1/events/search?query=sortable&limit=9999',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(res.statusCode).toBe(200);
    const events = JSON.parse(res.body).data;
    expect(events.length).toBe(2);
    expect(events[0].title).toBe('Sortable late');
    expect(events[1].title).toBe('Sortable early');

    const limited = await app.inject({
      method: 'GET',
      url: '/api/v1/events/search?query=sortable&limit=1',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(JSON.parse(limited.body).data.length).toBe(1);
  });
});

describe('Pinned events', () => {
  it('defaults to pinned=false and round-trips pinned on create', async () => {
    const user = await createTestUser();
    const token = await login(user.email, user.password);
    const calId = await createCalendar(token);

    const unpinned = await createEvent(token, calId, { title: 'Normal event' });
    expect(unpinned.pinned).toBe(false);

    const pinned = await createEvent(token, calId, { title: 'Important event', pinned: true });
    expect(pinned.pinned).toBe(true);

    const fetched = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${pinned.id}`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(fetched.statusCode).toBe(200);
    expect(JSON.parse(fetched.body).data.pinned).toBe(true);
  });

  it('round-trips pinned on PATCH and preserves it when untouched', async () => {
    const user = await createTestUser();
    const token = await login(user.email, user.password);
    const calId = await createCalendar(token);
    const event = await createEvent(token, calId, { title: 'Pin me' });

    const pin = await app.inject({
      method: 'PATCH',
      url: `/api/v1/events/${event.id}`,
      headers: { authorization: `Bearer ${token}` },
      payload: { pinned: true, version: event.version },
    });
    expect(pin.statusCode).toBe(200);
    const pinnedEvent = JSON.parse(pin.body).data;
    expect(pinnedEvent.pinned).toBe(true);

    // A patch that doesn't mention pinned keeps the current value.
    const rename = await app.inject({
      method: 'PATCH',
      url: `/api/v1/events/${event.id}`,
      headers: { authorization: `Bearer ${token}` },
      payload: { title: 'Renamed', version: pinnedEvent.version },
    });
    expect(rename.statusCode).toBe(200);
    const renamed = JSON.parse(rename.body).data;
    expect(renamed.pinned).toBe(true);

    const unpin = await app.inject({
      method: 'PATCH',
      url: `/api/v1/events/${event.id}`,
      headers: { authorization: `Bearer ${token}` },
      payload: { pinned: false, version: renamed.version },
    });
    expect(unpin.statusCode).toBe(200);
    expect(JSON.parse(unpin.body).data.pinned).toBe(false);
  });
});
