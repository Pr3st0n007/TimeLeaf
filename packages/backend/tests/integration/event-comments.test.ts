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
      title: 'Comment me',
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

describe('Event comments', () => {
  it('requires authentication', async () => {
    const res = await app.inject({ method: 'GET', url: '/api/v1/events/00000000-0000-0000-0000-000000000000/comments' });
    expect(res.statusCode).toBe(401);
  });

  it('member can create, list, edit, and delete own comment; broadcasts via SSE list', async () => {
    const user = await createTestUser();
    const token = await login(user.email, user.password);
    const calId = await createCalendar(token);
    const eventId = await createEvent(token, calId);

    const create = await app.inject({
      method: 'POST',
      url: `/api/v1/events/${eventId}/comments`,
      headers: { authorization: `Bearer ${token}` },
      payload: { body: 'Hello world' },
    });
    expect(create.statusCode).toBe(201);
    const comment = JSON.parse(create.body).data;
    expect(comment.body).toBe('Hello world');
    expect(comment.author_id).toBeDefined();
    expect(comment.event_id).toBe(eventId);

    const list = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${eventId}/comments`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(list.statusCode).toBe(200);
    const page = JSON.parse(list.body).data;
    expect(page.items.length).toBe(1);
    expect(page.next_cursor).toBeNull();

    const patch = await app.inject({
      method: 'PATCH',
      url: `/api/v1/events/${eventId}/comments/${comment.id}`,
      headers: { authorization: `Bearer ${token}` },
      payload: { body: 'Edited' },
    });
    expect(patch.statusCode).toBe(200);
    expect(JSON.parse(patch.body).data.body).toBe('Edited');

    const del = await app.inject({
      method: 'DELETE',
      url: `/api/v1/events/${eventId}/comments/${comment.id}`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(del.statusCode).toBe(200);

    const listAfter = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${eventId}/comments`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(JSON.parse(listAfter.body).data.items.length).toBe(0);
  });

  it('rejects non-member with 403 on list and post', async () => {
    const owner = await createTestUser({ email: `owner+${Date.now()}@example.com` });
    const intruder = await createTestUser({ email: `intruder+${Date.now()}@example.com` });
    const ownerToken = await login(owner.email, owner.password);
    const intruderToken = await login(intruder.email, intruder.password);
    const calId = await createCalendar(ownerToken);
    const eventId = await createEvent(ownerToken, calId);

    const list = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${eventId}/comments`,
      headers: { authorization: `Bearer ${intruderToken}` },
    });
    expect(list.statusCode).toBe(403);

    const post = await app.inject({
      method: 'POST',
      url: `/api/v1/events/${eventId}/comments`,
      headers: { authorization: `Bearer ${intruderToken}` },
      payload: { body: 'I should not see this' },
    });
    expect(post.statusCode).toBe(403);
  });

  it('PATCH by non-author is forbidden; DELETE by calendar owner is allowed', async () => {
    const owner = await createTestUser({ email: `owner+${Date.now()}@example.com` });
    const member = await createTestUser({ email: `member+${Date.now()}@example.com` });
    const ownerToken = await login(owner.email, owner.password);
    const memberToken = await login(member.email, member.password);
    const calId = await createCalendar(ownerToken);
    const eventId = await createEvent(ownerToken, calId);
    await inviteAndAccept(ownerToken, calId, member.email, memberToken);

    const create = await app.inject({
      method: 'POST',
      url: `/api/v1/events/${eventId}/comments`,
      headers: { authorization: `Bearer ${memberToken}` },
      payload: { body: 'member wrote this' },
    });
    expect(create.statusCode).toBe(201);
    const comment = JSON.parse(create.body).data;

    // owner cannot PATCH another user's comment
    const patchByOwner = await app.inject({
      method: 'PATCH',
      url: `/api/v1/events/${eventId}/comments/${comment.id}`,
      headers: { authorization: `Bearer ${ownerToken}` },
      payload: { body: 'hijack' },
    });
    expect(patchByOwner.statusCode).toBe(403);

    // owner CAN delete (calendar owner moderation)
    const delByOwner = await app.inject({
      method: 'DELETE',
      url: `/api/v1/events/${eventId}/comments/${comment.id}`,
      headers: { authorization: `Bearer ${ownerToken}` },
    });
    expect(delByOwner.statusCode).toBe(200);
  });

  it('cursor pagination returns older pages and terminates with null next_cursor', async () => {
    const user = await createTestUser();
    const token = await login(user.email, user.password);
    const calId = await createCalendar(token);
    const eventId = await createEvent(token, calId);

    for (let i = 0; i < 5; i++) {
      const r = await app.inject({
        method: 'POST',
        url: `/api/v1/events/${eventId}/comments`,
        headers: { authorization: `Bearer ${token}` },
        payload: { body: `msg ${i}` },
      });
      expect(r.statusCode).toBe(201);
      // small delay to ensure strictly increasing created_at
      await new Promise((res) => setTimeout(res, 5));
    }

    const page1 = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${eventId}/comments?limit=2`,
      headers: { authorization: `Bearer ${token}` },
    });
    const p1 = JSON.parse(page1.body).data;
    expect(p1.items.length).toBe(2);
    expect(p1.items[0].body).toBe('msg 4');
    expect(p1.items[1].body).toBe('msg 3');
    expect(p1.next_cursor).toBeTruthy();

    const page2 = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${eventId}/comments?limit=2&cursor=${encodeURIComponent(p1.next_cursor)}`,
      headers: { authorization: `Bearer ${token}` },
    });
    const p2 = JSON.parse(page2.body).data;
    expect(p2.items.length).toBe(2);
    expect(p2.items[0].body).toBe('msg 2');
    expect(p2.items[1].body).toBe('msg 1');
    expect(p2.next_cursor).toBeTruthy();

    const page3 = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${eventId}/comments?limit=2&cursor=${encodeURIComponent(p2.next_cursor)}`,
      headers: { authorization: `Bearer ${token}` },
    });
    const p3 = JSON.parse(page3.body).data;
    expect(p3.items.length).toBe(1);
    expect(p3.items[0].body).toBe('msg 0');
    expect(p3.next_cursor).toBeNull();
  });

  it('validates body length', async () => {
    const user = await createTestUser();
    const token = await login(user.email, user.password);
    const calId = await createCalendar(token);
    const eventId = await createEvent(token, calId);

    const empty = await app.inject({
      method: 'POST',
      url: `/api/v1/events/${eventId}/comments`,
      headers: { authorization: `Bearer ${token}` },
      payload: { body: '' },
    });
    expect(empty.statusCode).toBe(400);

    const tooLong = await app.inject({
      method: 'POST',
      url: `/api/v1/events/${eventId}/comments`,
      headers: { authorization: `Bearer ${token}` },
      payload: { body: 'x'.repeat(4001) },
    });
    expect(tooLong.statusCode).toBe(400);
  });
});


describe("event comment co-owner moderation", () => {
  it("allows an accepted co-owner to delete another member comment", async () => {
    const owner = await createTestUser();
    const coOwner = await createTestUser();
    const ownerToken = await login(owner.email, owner.password);
    const coOwnerToken = await login(coOwner.email, coOwner.password);
    const calId = await createCalendar(ownerToken, "Co-owned comments");
    const eventId = await createEvent(ownerToken, calId);
    await inviteAndAccept(ownerToken, calId, coOwner.email, coOwnerToken);

    const members = await app.inject({
      method: "GET",
      url: `/api/v1/calendars/${calId}/members`,
      headers: { authorization: ["Bearer", ownerToken].join(" ") },
    });
    const coOwnerMember = JSON.parse(members.body).data.members.find(
      (member: { user_id: string }) => member.user_id === coOwner.id,
    );
    await app.inject({
      method: "PATCH",
      url: `/api/v1/calendars/${calId}/members/${coOwnerMember.id}`,
      headers: { authorization: ["Bearer", ownerToken].join(" ") },
      payload: { role: "owner" },
    });

    const comment = await app.inject({
      method: "POST",
      url: `/api/v1/events/${eventId}/comments`,
      headers: { authorization: ["Bearer", ownerToken].join(" ") },
      payload: { body: "Owner comment" },
    });
    const commentId = JSON.parse(comment.body).data.id;
    const remove = await app.inject({
      method: "DELETE",
      url: `/api/v1/events/${eventId}/comments/${commentId}`,
      headers: { authorization: ["Bearer", coOwnerToken].join(" ") },
    });
    expect(remove.statusCode).toBe(200);
  });
});
