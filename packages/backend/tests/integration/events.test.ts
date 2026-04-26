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
  return JSON.parse(res.body).data.access_token;
}

async function createCalendar(token: string, name: string): Promise<string> {
  const res = await app.inject({
    method: 'POST', url: '/api/v1/calendars',
    headers: { authorization: `Bearer ${token}` },
    payload: { name },
  });
  return JSON.parse(res.body).data.id;
}

describe('Events', () => {
  it('creates and updates an event with label color and url', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(user.email, user.password);
    const calId = await createCalendar(token, 'Work');

    const create = await app.inject({
      method: 'POST', url: '/api/v1/events',
      headers: { authorization: `Bearer ${token}` },
      payload: {
        calendar_id: calId,
        title: 'Color Event',
        start_at: '2025-06-02T10:00:00Z',
        end_at: '2025-06-02T11:00:00Z',
        label_color: '#FF6B6B',
        url: 'https://example.com/meeting',
      },
    });
    expect(create.statusCode).toBe(201);
    const createdEvent = JSON.parse(create.body).data;
    expect(createdEvent.label_color).toBe('#FF6B6B');
    expect(createdEvent.url).toBe('https://example.com/meeting');

    const update = await app.inject({
      method: 'PATCH',
      url: `/api/v1/events/${createdEvent.id}`,
      headers: { authorization: `Bearer ${token}` },
      payload: {
        label_color: '#1188EE',
        url: 'https://example.com/updated',
        version: createdEvent.version,
      },
    });
    expect(update.statusCode).toBe(200);
    const updatedEvent = JSON.parse(update.body).data;
    expect(updatedEvent.label_color).toBe('#1188EE');
    expect(updatedEvent.url).toBe('https://example.com/updated');
  });

  it('rejects invalid label color', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(user.email, user.password);
    const calId = await createCalendar(token, 'Work');

    const create = await app.inject({
      method: 'POST', url: '/api/v1/events',
      headers: { authorization: `Bearer ${token}` },
      payload: {
        calendar_id: calId,
        title: 'Invalid Color Event',
        start_at: '2025-06-03T10:00:00Z',
        end_at: '2025-06-03T11:00:00Z',
        label_color: 'notacolor',
      },
    });
    expect(create.statusCode).toBe(400);
  });

  it('creates and retrieves an event', async () => {
  it('creates an event with reminder_offsets', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(user.email, user.password);
    const calId = await createCalendar(token, 'Work');

    const create = await app.inject({
      method: 'POST', url: '/api/v1/events',
      headers: { authorization: `Bearer ${token}` },
      payload: {
        calendar_id: calId,
        title: 'Reminder Event',
        start_at: '2025-06-05T09:00:00Z',
        end_at: '2025-06-05T10:00:00Z',
        reminder_offsets: [15, 60],
      },
    });
    expect(create.statusCode).toBe(201);
    expect(JSON.parse(create.body).data.id).toBeDefined();
  });

  it('rejects reminder_offsets with more than 3 entries', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(user.email, user.password);
    const calId = await createCalendar(token, 'Work');

    const create = await app.inject({
      method: 'POST', url: '/api/v1/events',
      headers: { authorization: `Bearer ${token}` },
      payload: {
        calendar_id: calId,
        title: 'Too Many Reminders',
        start_at: '2025-06-05T09:00:00Z',
        end_at: '2025-06-05T10:00:00Z',
        reminder_offsets: [5, 15, 30, 60],
      },
    });
    expect(create.statusCode).toBe(400);
  });

  it('creates and retrieves an event', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(user.email, user.password);
    const calId = await createCalendar(token, 'Work');

    const create = await app.inject({
      method: 'POST', url: '/api/v1/events',
      headers: { authorization: `Bearer ${token}` },
      payload: {
        calendar_id: calId,
        title: 'Team Meeting',
        start_at: '2025-06-01T10:00:00Z',
        end_at: '2025-06-01T11:00:00Z',
      },
    });
    expect(create.statusCode).toBe(201);
    const eventId = JSON.parse(create.body).data.id;

    const get = await app.inject({
      method: 'GET', url: `/api/v1/events/${eventId}`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(get.statusCode).toBe(200);
    expect(JSON.parse(get.body).data.title).toBe('Team Meeting');
  });

  it('returns 409 on version conflict', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(user.email, user.password);
    const calId = await createCalendar(token, 'Work');

    const create = await app.inject({
      method: 'POST', url: '/api/v1/events',
      headers: { authorization: `Bearer ${token}` },
      payload: { calendar_id: calId, title: 'Test', start_at: '2025-06-01T10:00:00Z', end_at: '2025-06-01T11:00:00Z' },
    });
    const event = JSON.parse(create.body).data;

    await app.inject({
      method: 'PATCH', url: `/api/v1/events/${event.id}`,
      headers: { authorization: `Bearer ${token}` },
      payload: { title: 'Updated', version: event.version },
    });

    const conflict = await app.inject({
      method: 'PATCH', url: `/api/v1/events/${event.id}`,
      headers: { authorization: `Bearer ${token}` },
      payload: { title: 'Stale Update', version: event.version },
    });
    expect(conflict.statusCode).toBe(409);
    const body = JSON.parse(conflict.body);
    expect(body.error.code).toBe('CONFLICT');
    expect(body.error.details.your_changes).toBeDefined();
    expect(body.error.details.current_server_state).toBeDefined();
  });
});
