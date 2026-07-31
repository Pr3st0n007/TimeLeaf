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

describe('Memos', () => {
  it('requires authentication', async () => {
    const res = await app.inject({
      method: 'GET',
      url: '/api/v1/calendars/00000000-0000-0000-0000-000000000000/memos',
    });
    expect(res.statusCode).toBe(401);
  });

  it('member can create, list, edit, and delete own memo', async () => {
    const user = await createTestUser();
    const token = await login(user.email, user.password);
    const calId = await createCalendar(token);

    const create = await app.inject({
      method: 'POST',
      url: `/api/v1/calendars/${calId}/memos`,
      headers: { authorization: `Bearer ${token}` },
      payload: { body: 'Buy milk' },
    });
    expect(create.statusCode).toBe(201);
    const memo = JSON.parse(create.body).data;
    expect(memo.body).toBe('Buy milk');
    expect(memo.calendar_id).toBe(calId);
    expect(memo.author_id).toBe(user.id);
    expect(memo.author_name).toBe(user.display_name);
    expect(memo.created_at).toBeDefined();
    expect(memo.updated_at).toBeDefined();
    expect(memo).not.toHaveProperty('deleted_at');

    // Second memo — list must return newest first.
    const create2 = await app.inject({
      method: 'POST',
      url: `/api/v1/calendars/${calId}/memos`,
      headers: { authorization: `Bearer ${token}` },
      payload: { body: 'Water the plants' },
    });
    expect(create2.statusCode).toBe(201);

    const list = await app.inject({
      method: 'GET',
      url: `/api/v1/calendars/${calId}/memos`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(list.statusCode).toBe(200);
    const memos = JSON.parse(list.body).data;
    expect(memos.length).toBe(2);
    expect(memos[0].body).toBe('Water the plants');
    expect(memos[1].body).toBe('Buy milk');

    const patch = await app.inject({
      method: 'PATCH',
      url: `/api/v1/memos/${memo.id}`,
      headers: { authorization: `Bearer ${token}` },
      payload: { body: 'Buy oat milk' },
    });
    expect(patch.statusCode).toBe(200);
    expect(JSON.parse(patch.body).data.body).toBe('Buy oat milk');

    const del = await app.inject({
      method: 'DELETE',
      url: `/api/v1/memos/${memo.id}`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(del.statusCode).toBe(204);

    // Deleted memo disappears from the list and further edits return 404.
    const listAfter = await app.inject({
      method: 'GET',
      url: `/api/v1/calendars/${calId}/memos`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(JSON.parse(listAfter.body).data.length).toBe(1);

    const patchDeleted = await app.inject({
      method: 'PATCH',
      url: `/api/v1/memos/${memo.id}`,
      headers: { authorization: `Bearer ${token}` },
      payload: { body: 'Should fail' },
    });
    expect(patchDeleted.statusCode).toBe(404);
  });

  it('rejects invalid memo bodies', async () => {
    const user = await createTestUser();
    const token = await login(user.email, user.password);
    const calId = await createCalendar(token);

    const empty = await app.inject({
      method: 'POST',
      url: `/api/v1/calendars/${calId}/memos`,
      headers: { authorization: `Bearer ${token}` },
      payload: { body: '' },
    });
    expect(empty.statusCode).toBe(400);

    const tooLong = await app.inject({
      method: 'POST',
      url: `/api/v1/calendars/${calId}/memos`,
      headers: { authorization: `Bearer ${token}` },
      payload: { body: 'x'.repeat(2001) },
    });
    expect(tooLong.statusCode).toBe(400);
  });

  it('denies access to non-members', async () => {
    const owner = await createTestUser();
    const stranger = await createTestUser();
    const ownerToken = await login(owner.email, owner.password);
    const strangerToken = await login(stranger.email, stranger.password);
    const calId = await createCalendar(ownerToken);

    const create = await app.inject({
      method: 'POST',
      url: `/api/v1/calendars/${calId}/memos`,
      headers: { authorization: `Bearer ${ownerToken}` },
      payload: { body: 'Members only' },
    });
    const memoId = JSON.parse(create.body).data.id;

    const list = await app.inject({
      method: 'GET',
      url: `/api/v1/calendars/${calId}/memos`,
      headers: { authorization: `Bearer ${strangerToken}` },
    });
    expect(list.statusCode).toBe(403);

    const post = await app.inject({
      method: 'POST',
      url: `/api/v1/calendars/${calId}/memos`,
      headers: { authorization: `Bearer ${strangerToken}` },
      payload: { body: 'Intruder memo' },
    });
    expect(post.statusCode).toBe(403);

    const patch = await app.inject({
      method: 'PATCH',
      url: `/api/v1/memos/${memoId}`,
      headers: { authorization: `Bearer ${strangerToken}` },
      payload: { body: 'Hijacked' },
    });
    expect(patch.statusCode).toBe(403);

    const del = await app.inject({
      method: 'DELETE',
      url: `/api/v1/memos/${memoId}`,
      headers: { authorization: `Bearer ${strangerToken}` },
    });
    expect(del.statusCode).toBe(403);
  });

  it('member cannot edit another member\'s memo, but calendar owner can edit and delete it', async () => {
    const owner = await createTestUser();
    const member = await createTestUser();
    const ownerToken = await login(owner.email, owner.password);
    const memberToken = await login(member.email, member.password);
    const calId = await createCalendar(ownerToken);
    await inviteAndAccept(ownerToken, calId, member.email, memberToken);

    // Member posts a memo.
    const create = await app.inject({
      method: 'POST',
      url: `/api/v1/calendars/${calId}/memos`,
      headers: { authorization: `Bearer ${memberToken}` },
      payload: { body: 'Member memo' },
    });
    expect(create.statusCode).toBe(201);
    const memberMemoId = JSON.parse(create.body).data.id;

    // Owner posts a memo.
    const ownerCreate = await app.inject({
      method: 'POST',
      url: `/api/v1/calendars/${calId}/memos`,
      headers: { authorization: `Bearer ${ownerToken}` },
      payload: { body: 'Owner memo' },
    });
    const ownerMemoId = JSON.parse(ownerCreate.body).data.id;

    // Member cannot edit the owner's memo.
    const memberPatch = await app.inject({
      method: 'PATCH',
      url: `/api/v1/memos/${ownerMemoId}`,
      headers: { authorization: `Bearer ${memberToken}` },
      payload: { body: 'Not allowed' },
    });
    expect(memberPatch.statusCode).toBe(403);

    // Owner can edit the member's memo.
    const ownerPatch = await app.inject({
      method: 'PATCH',
      url: `/api/v1/memos/${memberMemoId}`,
      headers: { authorization: `Bearer ${ownerToken}` },
      payload: { body: 'Moderated' },
    });
    expect(ownerPatch.statusCode).toBe(200);

    // Owner can delete the member's memo.
    const ownerDelete = await app.inject({
      method: 'DELETE',
      url: `/api/v1/memos/${memberMemoId}`,
      headers: { authorization: `Bearer ${ownerToken}` },
    });
    expect(ownerDelete.statusCode).toBe(204);
  });

  it('returns 404 for unknown calendar or memo', async () => {
    const user = await createTestUser();
    const token = await login(user.email, user.password);

    const list = await app.inject({
      method: 'GET',
      url: '/api/v1/calendars/00000000-0000-0000-0000-000000000000/memos',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(list.statusCode).toBe(404);

    const patch = await app.inject({
      method: 'PATCH',
      url: '/api/v1/memos/00000000-0000-0000-0000-000000000000',
      headers: { authorization: `Bearer ${token}` },
      payload: { body: 'Ghost' },
    });
    expect(patch.statusCode).toBe(404);
  });
});


describe("memo co-owner moderation", () => {
  it("allows an accepted co-owner to moderate a memo without matching calendars.owner_id", async () => {
    const owner = await createTestUser();
    const coOwner = await createTestUser();
    const ownerToken = await login(owner.email, owner.password);
    const coOwnerToken = await login(coOwner.email, coOwner.password);
    const calId = await createCalendar(ownerToken, "Co-owned");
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

    const memo = await app.inject({
      method: "POST",
      url: `/api/v1/calendars/${calId}/memos`,
      headers: { authorization: ["Bearer", ownerToken].join(" ") },
      payload: { body: "Owner memo" },
    });
    const memoId = JSON.parse(memo.body).data.id;
    const moderated = await app.inject({
      method: "PATCH",
      url: `/api/v1/memos/${memoId}`,
      headers: { authorization: ["Bearer", coOwnerToken].join(" ") },
      payload: { body: "Co-owner moderation" },
    });
    expect(moderated.statusCode).toBe(200);
  });
});
