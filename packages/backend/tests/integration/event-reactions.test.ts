import { describe, it, expect, beforeAll, afterAll, beforeEach, jest } from '@jest/globals';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';
import { loginAndGetToken } from '../helpers/auth.js';
import type { FastifyInstance } from 'fastify';
import * as notificationsRepo from '../../src/notifications/notifications.repo.js';
import * as sse from '../../src/sync/sse.js';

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

async function inviteAndAccept(ownerToken: string, calId: string, memberUsername: string, memberToken: string) {
  const inv = await app.inject({
    method: 'POST',
    url: `/api/v1/calendars/${calId}/invites`,
    headers: { authorization: `Bearer ${ownerToken}` },
    payload: { username: memberUsername },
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
  it('persists independent comment emojis, lists names, and removes only the caller reaction', async () => {
    const owner = await createTestUser();
    const ownerToken = await loginAndGetToken(app, owner.username, owner.password);
    const calendarId = await createCalendar(ownerToken);
    const eventId = await createEvent(ownerToken, calendarId);
    const member = await createTestUser();
    const memberToken = await loginAndGetToken(app, member.username, member.password);
    await inviteAndAccept(ownerToken, calendarId, member.username, memberToken);
    const comment = await app.inject({ method: 'POST', url: `/api/v1/events/${eventId}/comments`,
      headers: { authorization: `Bearer ${ownerToken}` }, payload: { body: 'Meet at the entrance' } });
    expect(comment.statusCode).toBe(201);
    const commentId = comment.json().data.id;
    const url = `/api/v1/events/${eventId}/comments/${commentId}/reactions`;
    for (const token of [ownerToken, ownerToken, memberToken]) {
      const added = await app.inject({ method: 'POST', url,
        headers: { authorization: `Bearer ${token}` }, payload: { emoji: '👍' } });
      expect(added.statusCode).toBe(201);
    }
    const additional = await app.inject({ method: 'POST', url,
      headers: { authorization: `Bearer ${ownerToken}` }, payload: { emoji: '🎉' } });
    expect(additional.json().data).toEqual(expect.arrayContaining([
      expect.objectContaining({ emoji: '👍', count: 2, reactedByMe: true }),
      expect.objectContaining({ emoji: '🎉', count: 1, reactedByMe: true }),
    ]));
    const headers = { authorization: `Bearer ${ownerToken}` };
    const people = await app.inject({ method: 'GET', url: `${url}/${encodeURIComponent('👍')}/people`, headers });
    expect(people.statusCode).toBe(200);
    expect(people.json().data.people).toHaveLength(2);
    expect(people.json().data.people.every((person: { display_name: string }) => person.display_name.length > 0)).toBe(true);
    expect(people.json().data.next_cursor).toBeNull();
    const removed = await app.inject({ method: 'DELETE', url: `${url}/${encodeURIComponent('👍')}`, headers });
    expect(removed.json().data).toEqual(expect.arrayContaining([
      expect.objectContaining({ emoji: '👍', count: 1, reactedByMe: false }),
      expect.objectContaining({ emoji: '🎉', count: 1, reactedByMe: true }),
    ]));
    const eventReactions = await app.inject({ method: 'GET', url: `/api/v1/events/${eventId}/reactions`, headers });
    expect(eventReactions.json().data).toEqual([]);
    const refreshed = await app.inject({ method: 'GET', url, headers: { authorization: `Bearer ${memberToken}` } });
    expect(refreshed.json().data).toEqual(expect.arrayContaining([
      expect.objectContaining({ emoji: '👍', count: 1, reactedByMe: true }),
    ]));
  });

  it('protects comment reactions and people from outsiders, wrong parents and deleted comments', async () => {
    const owner = await createTestUser();
    const token = await loginAndGetToken(app, owner.username, owner.password);
    const calendarId = await createCalendar(token);
    const eventId = await createEvent(token, calendarId);
    const otherEventId = await createEvent(token, calendarId);
    const headers = { authorization: `Bearer ${token}` };
    const comment = await app.inject({ method: 'POST', url: `/api/v1/events/${eventId}/comments`, headers, payload: { body: 'Private discussion' } });
    const commentId = comment.json().data.id;
    const url = `/api/v1/events/${eventId}/comments/${commentId}/reactions`;
    expect((await app.inject({ method: 'GET', url })).statusCode).toBe(401);
    const stranger = await createTestUser();
    const strangerToken = await loginAndGetToken(app, stranger.username, stranger.password);
    const strangerHeaders = { authorization: `Bearer ${strangerToken}` };
    for (const method of ['GET', 'POST', 'DELETE'] as const) {
      const result = await app.inject({ method, url: method === 'DELETE' ? `${url}/test` : url,
        headers: strangerHeaders, ...(method === 'POST' ? { payload: { emoji: '👍' } } : {}) });
      expect(result.statusCode).toBe(403);
    }
    expect((await app.inject({ method: 'GET', url: `${url}/test/people`, headers: strangerHeaders })).statusCode).toBe(403);
    expect((await app.inject({ method: 'GET', url: `/api/v1/events/${otherEventId}/comments/${commentId}/reactions`, headers })).statusCode).toBe(404);
    expect((await app.inject({ method: 'POST', url, headers, payload: { emoji: '' } })).statusCode).toBe(400);
    expect((await app.inject({ method: 'GET', url: `${url}/test/people?cursor=invalid`, headers })).statusCode).toBe(400);
    await app.inject({ method: 'DELETE', url: `/api/v1/events/${eventId}/comments/${commentId}`, headers });
    expect((await app.inject({ method: 'GET', url, headers })).statusCode).toBe(404);
    expect((await app.inject({ method: 'POST', url, headers, payload: { emoji: '👍' } })).statusCode).toBe(404);
    expect((await app.inject({ method: 'GET', url: `${url}/test/people`, headers })).statusCode).toBe(404);
  });

  it('lists event reactor names independently of comment reactions', async () => {
    const owner = await createTestUser();
    const token = await loginAndGetToken(app, owner.username, owner.password);
    const calendarId = await createCalendar(token);
    const eventId = await createEvent(token, calendarId);
    const headers = { authorization: `Bearer ${token}` };
    await app.inject({ method: 'POST', url: `/api/v1/events/${eventId}/reactions`, headers, payload: { emoji: '👍' } });
    const people = await app.inject({ method: 'GET', url: `/api/v1/events/${eventId}/reactions/${encodeURIComponent('👍')}/people`, headers });
    expect(people.statusCode).toBe(200);
    expect(people.json().data.people).toHaveLength(1);
    expect(people.json().data.next_cursor).toBeNull();
  });

  it('requires authentication', async () => {
    const res = await app.inject({
      method: 'GET',
      url: '/api/v1/events/00000000-0000-0000-0000-000000000000/reactions',
    });
    expect(res.statusCode).toBe(401);
  });

  it('member can add a reaction; aggregate returns count and reactedByMe', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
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
    const token = await loginAndGetToken(app, user.username, user.password);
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
    const ownerToken = await loginAndGetToken(app, owner.username, owner.password);
    const calId = await createCalendar(ownerToken);
    const eventId = await createEvent(ownerToken, calId);

    const member = await createTestUser();
    const memberToken = await loginAndGetToken(app, member.username, member.password);
    await inviteAndAccept(ownerToken, calId, member.username, memberToken);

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
    const ownerToken = await loginAndGetToken(app, owner.username, owner.password);
    const calId = await createCalendar(ownerToken);
    const eventId = await createEvent(ownerToken, calId);

    const member = await createTestUser();
    const memberToken = await loginAndGetToken(app, member.username, member.password);
    await inviteAndAccept(ownerToken, calId, member.username, memberToken);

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
    const ownerToken = await loginAndGetToken(app, owner.username, owner.password);
    const calId = await createCalendar(ownerToken);
    const eventId = await createEvent(ownerToken, calId);

    const stranger = await createTestUser();
    const strangerToken = await loginAndGetToken(app, stranger.username, stranger.password);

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
    const token = await loginAndGetToken(app, user.username, user.password);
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

  it('replays concurrent event and comment reactions with stable aggregates', async () => {
    const owner = await createTestUser();
    const member = await createTestUser();
    const ownerToken = await loginAndGetToken(app, owner.username, owner.password);
    const memberToken = await loginAndGetToken(app, member.username, member.password);
    const calId = await createCalendar(ownerToken);
    const eventId = await createEvent(ownerToken, calId);
    await inviteAndAccept(ownerToken, calId, member.username, memberToken);
    const comment = await app.inject({
      method: 'POST',
      url: `/api/v1/events/${eventId}/comments`,
      headers: { authorization: ["Bearer", ownerToken].join(" ") },
      payload: { body: 'Retry-safe reactions', client_request_id: crypto.randomUUID() },
    });
    const commentId = comment.json().data.id;

    const [eventResponses, commentResponses] = await Promise.all([
      Promise.all(Array.from({ length: 6 }, () => app.inject({
        method: 'POST',
        url: `/api/v1/events/${eventId}/reactions`,
        headers: { authorization: ["Bearer", ownerToken].join(" ") },
        payload: { emoji: '👍' },
      }))),
      Promise.all(Array.from({ length: 6 }, () => app.inject({
        method: 'POST',
        url: `/api/v1/events/${eventId}/comments/${commentId}/reactions`,
        headers: { authorization: ["Bearer", ownerToken].join(" ") },
        payload: { emoji: '👍' },
      }))),
    ]);
    expect([...eventResponses, ...commentResponses].every((response) => response.statusCode === 201)).toBe(true);
    for (const response of [...eventResponses, ...commentResponses]) {
      expect(response.json().data).toEqual([
        expect.objectContaining({ emoji: '👍', count: 1, reactedByMe: true }),
      ]);
    }
    const rows = await getTestDb()`
      SELECT
        (SELECT COUNT(*) FROM event_reactions WHERE event_id = ${eventId})::int AS event_count,
        (SELECT COUNT(*) FROM event_comment_reactions WHERE comment_id = ${commentId})::int AS comment_count
    `;
    expect(rows[0]).toEqual({ event_count: 1, comment_count: 1 });
  });

  it('preserves event and comment reactions when notification creation fails', async () => {
    const owner = await createTestUser();
    const member = await createTestUser();
    const ownerToken = await loginAndGetToken(app, owner.username, owner.password);
    const memberToken = await loginAndGetToken(app, member.username, member.password);
    const calId = await createCalendar(ownerToken);
    const eventId = await createEvent(ownerToken, calId);
    await inviteAndAccept(ownerToken, calId, member.username, memberToken);
    const comment = await app.inject({
      method: 'POST',
      url: `/api/v1/events/${eventId}/comments`,
      headers: { authorization: ["Bearer", ownerToken].join(" ") },
      payload: { body: 'Reaction boundary', client_request_id: crypto.randomUUID() },
    });
    const commentId = comment.json().data.id;
    const createNotification = jest.spyOn(notificationsRepo, 'createNotification')
      .mockRejectedValue(new Error('notification insert failed'));
    const broadcast = jest.spyOn(sse, 'broadcastToUser').mockImplementation(() => undefined);

    try {
      const eventReaction = await app.inject({
        method: 'POST',
        url: `/api/v1/events/${eventId}/reactions`,
        headers: { authorization: ["Bearer", ownerToken].join(" ") },
        payload: { emoji: '👍' },
      });
      const commentReaction = await app.inject({
        method: 'POST',
        url: `/api/v1/events/${eventId}/comments/${commentId}/reactions`,
        headers: { authorization: ["Bearer", ownerToken].join(" ") },
        payload: { emoji: '🎉' },
      });
      expect(eventReaction.statusCode).toBe(201);
      expect(commentReaction.statusCode).toBe(201);
      expect(eventReaction.json().data[0]).toEqual(expect.objectContaining({ count: 1 }));
      expect(commentReaction.json().data[0]).toEqual(expect.objectContaining({ count: 1 }));
      await new Promise((resolve) => setImmediate(resolve));
      expect(broadcast).toHaveBeenCalledWith(
        expect.any(String),
        expect.objectContaining({ type: 'reaction.changed' }),
      );
    } finally {
      createNotification.mockRestore();
      broadcast.mockRestore();
    }
  });
});
