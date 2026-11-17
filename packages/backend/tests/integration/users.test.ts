import { describe, it, expect, beforeAll, afterAll, beforeEach } from '@jest/globals';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';
import { createAndLoginTestUser, loginAndGetToken } from '../helpers/auth.js';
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

describe('GET /api/v1/users/me', () => {
  it('returns current user profile', async () => {
    const { user, accessToken: token } = await createAndLoginTestUser(app, {
      email: 'me@example.com',
      display_name: 'me',
    });
    const res = await app.inject({
      method: 'GET',
      url: '/api/v1/users/me',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(res.statusCode).toBe(200);
    const body = JSON.parse(res.body);
    expect(body.data.email).toBe('me@example.com');
    expect(body.data.password_hash).toBeUndefined();
    expect(body.data.default_event_calendar_id).toBeTruthy();
    expect(body.data.german_state).toBeNull();
    expect(body.data.public_holidays_enabled).toBe(true);
    expect(body.data.default_task_calendar_id).toBe(body.data.default_event_calendar_id);
    expect(body.data.default_memo_calendar_id).toBe(body.data.default_event_calendar_id);
    const calendars = await app.inject({
      method: 'GET',
      url: '/api/v1/calendars',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(calendars.json().data).toEqual(expect.arrayContaining([
      expect.objectContaining({
        id: body.data.default_event_calendar_id,
        personal_user_id: user.id,
        name: "me's Calendar",
      }),
    ]));
  });

  it('returns 401 without token', async () => {
    const res = await app.inject({ method: 'GET', url: '/api/v1/users/me' });
    expect(res.statusCode).toBe(401);
  });
});

describe('PATCH /api/v1/users/me', () => {
  it('updates display name and timezone', async () => {
    const { accessToken: token } = await createAndLoginTestUser(app, {
      email: 'patch@example.com',
      display_name: 'patch',
    });
    const res = await app.inject({
      method: 'PATCH',
      url: '/api/v1/users/me',
      headers: { authorization: `Bearer ${token}` },
      payload: { display_name: 'Updated Name', timezone: 'Europe/Berlin' },
    });
    expect(res.statusCode).toBe(200);
    const body = JSON.parse(res.body);
    expect(body.data.display_name).toBe('Updated Name');
    expect(body.data.timezone).toBe('Europe/Berlin');
    const calendars = await app.inject({
      method: 'GET',
      url: '/api/v1/calendars',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(calendars.json().data).toEqual(expect.arrayContaining([
      expect.objectContaining({ name: "patch's Calendar" }),
    ]));
  });

  it('round-trips date_format, time_format and week_start', async () => {
    const { accessToken: token } = await createAndLoginTestUser(app, {
      email: 'fmt@example.com',
      display_name: 'fmt',
    });
    // Defaults
    const me = await app.inject({
      method: 'GET',
      url: '/api/v1/users/me',
      headers: { authorization: `Bearer ${token}` },
    });
    const meBody = JSON.parse(me.body);
    expect(meBody.data.date_format).toBe('auto');
    expect(meBody.data.time_format).toBe('auto');
    expect(meBody.data.week_start).toBe(1);

    const res = await app.inject({
      method: 'PATCH',
      url: '/api/v1/users/me',
      headers: { authorization: `Bearer ${token}` },
      payload: { date_format: 'eu_dot', time_format: 'h24', week_start: 0 },
    });
    expect(res.statusCode).toBe(200);
    const body = JSON.parse(res.body);
    expect(body.data.date_format).toBe('eu_dot');
    expect(body.data.time_format).toBe('h24');
    expect(body.data.week_start).toBe(0);
  });

  it('accepts Saturday (6) as week_start and round-trips holiday preferences', async () => {
    const { accessToken: token } = await createAndLoginTestUser(app, {
      email: 'sat@example.com',
      display_name: 'sat',
    });

    const { accessToken: holidayToken } = await createAndLoginTestUser(app, {
      email: 'holidays@example.com',
      display_name: 'holidays',
    });
    const holidayResponse = await app.inject({
      method: 'PATCH',
      url: '/api/v1/users/me',
      headers: { authorization: ['Bearer', holidayToken].join(' ') },
      payload: { german_state: 'BE', public_holidays_enabled: false },
    });
    expect(holidayResponse.statusCode).toBe(200);
    expect(holidayResponse.json().data).toMatchObject({ german_state: 'BE', public_holidays_enabled: false });

    const cleared = await app.inject({
      method: 'PATCH',
      url: '/api/v1/users/me',
      headers: { authorization: ['Bearer', holidayToken].join(' ') },
      payload: { german_state: '' },
    });
    expect(cleared.statusCode).toBe(200);
    expect(cleared.json().data.german_state).toBeNull();
    expect(cleared.json().data.public_holidays_enabled).toBe(false);
    const res = await app.inject({
      method: 'PATCH',
      url: '/api/v1/users/me',
      headers: { authorization: `Bearer ${token}` },
      payload: { week_start: 6 },
    });
    expect(res.statusCode).toBe(200);
    const body = JSON.parse(res.body);
    expect(body.data.week_start).toBe(6);
  });

  it('rejects invalid date_format', async () => {
    const { accessToken: token } = await createAndLoginTestUser(app, {
      email: 'badfmt@example.com',
      display_name: 'badfmt',
    });
    const res = await app.inject({
      method: 'PATCH',
      url: '/api/v1/users/me',
      headers: { authorization: `Bearer ${token}` },
      payload: { date_format: 'not-a-format' },
    });
    expect(res.statusCode).toBe(422);
  });
});

describe('GET /api/v1/users/search', () => {
  it('searches users by display name', async () => {
    const { accessToken: token } = await createAndLoginTestUser(app, {
      email: 'search@example.com',
      display_name: 'search',
    });
    const res = await app.inject({
      method: 'GET',
      url: '/api/v1/users/search?query=search',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(res.statusCode).toBe(200);
    const body = JSON.parse(res.body);
    expect(body.data.items).toBeInstanceOf(Array);
    expect(body.data.items.some((u: { email: string }) => u.email === 'search@example.com')).toBe(true);
  });

  it('returns 422 for too short query', async () => {
    const { accessToken: token } = await createAndLoginTestUser(app, {
      email: 'short@example.com',
      display_name: 'short',
    });
    const res = await app.inject({
      method: 'GET',
      url: '/api/v1/users/search?query=a',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(res.statusCode).toBe(422);
  });

  it("treats percent, underscore, and the escape character as literal search input", async () => {
    const searcher = await createTestUser({ display_name: "Search User" });
    const matching = await createTestUser({ display_name: "literal%_\\name" });
    await getTestDb()`INSERT INTO person_shares (person_id, recipient_id, visibility) VALUES (${matching.id}, ${searcher.id}, 'title')`;
    await createTestUser({ display_name: "literalZZname" });
    const token = await loginAndGetToken(app, searcher.username, searcher.password);

    const res = await app.inject({
      method: "GET",
      url: `/api/v1/users/search?query=${encodeURIComponent("literal%_\\")}`,
      headers: { authorization: ["Bearer", token].join(" ") },
    });

    expect(res.statusCode).toBe(200);
    const items = JSON.parse(res.body).data.items as { id: string }[];
    expect(items.map((item) => item.id)).toEqual([matching.id]);
  });

});
