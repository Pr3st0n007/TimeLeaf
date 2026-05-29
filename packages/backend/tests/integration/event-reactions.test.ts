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

async function createEvent(token: string, calId: string): Promise<string> {
  const res = await app.inject({
    method: 'POST',
    url: '/api/v1/events',
    headers: { authorization: `Bearer ${token}` },
    payload: {
      calendar_id: calId,
      title: 'React to me',
      start_at: '2026-06-01T10:00:00Z',
      end_at: '2026-06-01T11:00:00Z',
    },
  });
  return JSON.parse(res.body).data.id;
}

async function inviteAndAccept(ownerToken: string, calId: string, memberEmail: string, memberToken: string) {
  const inv = await app.inject({
    method: 'POST',
    url: `/api/v1/calendars/${calId}/invites`,
    headers: { authorization: `Bearer ${ownerToken}` },
    payload: { email: memberEmail },
  });
  const inviteId = JSON.parse(inv.body).data.id;
  await app.inject({
    method: 'PATCH',
    url: `/api/v1/calendars/${calId}/invites/${inviteId}`,
    headers: { authorization: `Bearer ${memberToken}` },
    payload: { action: 'accept' },
  });
}

describe('Event reactions', () => {
  it('requires authentication', async () => {
    const res = await app.inject({
      method: 'GET',
      url: '/api/v1/events/00000000-0000-0000-0000-000000000000/reactions',
    });
    expect(res.statusCode).toBe(401);
  });

  it('member can add a reaction; aggregate returns count and reactedByMe', async () => {
    const user = await createTestUser();
    const token = await login(user.email, user.password);
    const calId = await createCalendar(token);
    const eventId = await createEvent(token, calId);

    const post = await app.inject({
      method: 'POST',
      url: `/api/v1/events/${eventId}/reactions`,
      headers: { authorization: `Bearer ${token}` },
      payload: { emoji: '👍' },
    });
    expect(post.statusCode).toBe(201);
    const agg = JSON.parse(post.body).data;
    expect(agg).toHaveLength(1);
    expect(agg[0].emoji).toBe('👍');
    expect(agg[0].count).toBe(1);
    expect(agg[0].reactedByMe).toBe(true);
    expect(agg[0].users).toHaveLength(1);

    const list = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${eventId}/reactions`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(list.statusCode).toBe(200);
    expect(JSON.parse(list.body).data[0].count).toBe(1);
  });

  it('is idempotent: posting the same emoji twice keeps count at 1', async () => {
    const user = await createTestUser();
    const token = await login(user.email, user.password);
    const calId = await createCalendar(token);
    const eventId = await createEvent(token, calId);

    for (let i = 0; i < 3; i++) {
      await app.inject({
        method: 'POST',
        url: `/api/v1/events/${eventId}/reactions`,
        headers: { authorization: `Bearer ${token}` },
        payload: { emoji: '🎉' },
      });
    }
    const list = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${eventId}/reactions`,
      headers: { authorization: `Bearer ${token}` },
    });
    const agg = JSON.parse(list.body).data;
    expect(agg).toHaveLength(1);
    expect(agg[0].count).toBe(1);
  });

  it('delete removes only the caller’s reaction and updates the count', async () => {
    const owner = await createTestUser();
    const ownerToken = await login(owner.email, owner.password);
    const calId = await createCalendar(ownerToken);
    const eventId = await createEvent(ownerToken, calId);

    const member = await createTestUser();
    const memberToken = await login(member.email, member.password);
    await inviteAndAccept(ownerToken, calId, member.email, memberToken);

    // both add the same emoji
    await app.inject({
      method: 'POST', url: `/api/v1/events/${eventId}/reactions`,
      headers: { authorization: `Bearer ${ownerToken}` }, payload: { emoji: '🔥' },
    });
    await app.inject({
      method: 'POST', url: `/api/v1/events/${eventId}/reactions`,
      headers: { authorization: `Bearer ${memberToken}` }, payload: { emoji: '🔥' },
    });

    // owner removes own reaction
    const del = await app.inject({
      method: 'DELETE',
      url: `/api/v1/events/${eventId}/reactions/${encodeURIComponent('🔥')}`,
      headers: { authorization: `Bearer ${ownerToken}` },
    });
    expect(del.statusCode).toBe(200);
    const ownerView = JSON.parse(del.body).data;
    expect(ownerView).toHaveLength(1);
    expect(ownerView[0].count).toBe(1);
    expect(ownerView[0].reactedByMe).toBe(false);

    // member still sees their reaction
    const memberView = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${eventId}/reactions`,
      headers: { authorization: `Bearer ${memberToken}` },
    });
    expect(JSON.parse(memberView.body).data[0].reactedByMe).toBe(true);
  });

  it('aggregates multiple emojis sorted by count descending', async () => {
    const owner = await createTestUser();
    const ownerToken = await login(owner.email, owner.password);
    const calId = await createCalendar(ownerToken);
    const eventId = await createEvent(ownerToken, calId);

    const member = await createTestUser();
    const memberToken = await login(member.email, member.password);
    await inviteAndAccept(ownerToken, calId, member.email, memberToken);

    await app.inject({
      method: 'POST', url: `/api/v1/events/${eventId}/reactions`,
      headers: { authorization: `Bearer ${ownerToken}` }, payload: { emoji: '👍' },
    });
    await app.inject({
      method: 'POST', url: `/api/v1/events/${eventId}/reactions`,
      headers: { authorization: `Bearer ${memberToken}` }, payload: { emoji: '👍' },
    });
    await app.inject({
      method: 'POST', url: `/api/v1/events/${eventId}/reactions`,
      headers: { authorization: `Bearer ${ownerToken}` }, payload: { emoji: '❤️' },
    });

    const list = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${eventId}/reactions`,
      headers: { authorization: `Bearer ${ownerToken}` },
    });
    const agg = JSON.parse(list.body).data;
    expect(agg.map((a: { emoji: string }) => a.emoji)).toEqual(['👍', '❤️']);
    expect(agg[0].count).toBe(2);
    expect(agg[1].count).toBe(1);
  });

  it('non-member cannot read or write reactions (403)', async () => {
    const owner = await createTestUser();
    const ownerToken = await login(owner.email, owner.password);
    const calId = await createCalendar(ownerToken);
    const eventId = await createEvent(ownerToken, calId);

    const stranger = await createTestUser();
    const strangerToken = await login(stranger.email, stranger.password);

    const get = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${eventId}/reactions`,
      headers: { authorization: `Bearer ${strangerToken}` },
    });
    expect(get.statusCode).toBe(403);

    const post = await app.inject({
      method: 'POST',
      url: `/api/v1/events/${eventId}/reactions`,
      headers: { authorization: `Bearer ${strangerToken}` },
      payload: { emoji: '👍' },
    });
    expect(post.statusCode).toBe(403);
  });

  it('rejects an invalid emoji payload with 400', async () => {
    const user = await createTestUser();
    const token = await login(user.email, user.password);
    const calId = await createCalendar(token);
    const eventId = await createEvent(token, calId);

    const empty = await app.inject({
      method: 'POST',
      url: `/api/v1/events/${eventId}/reactions`,
      headers: { authorization: `Bearer ${token}` },
      payload: { emoji: '' },
    });
    expect(empty.statusCode).toBe(400);

    const tooLong = await app.inject({
      method: 'POST',
      url: `/api/v1/events/${eventId}/reactions`,
      headers: { authorization: `Bearer ${token}` },
      payload: { emoji: 'x'.repeat(17) },
    });
    expect(tooLong.statusCode).toBe(400);
  });
});
