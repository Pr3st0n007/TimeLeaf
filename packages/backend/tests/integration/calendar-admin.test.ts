import { describe, it, expect, beforeAll, afterAll, beforeEach } from '@jest/globals';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createAndLoginTestUser } from '../helpers/auth.js';
import type { FastifyInstance } from 'fastify';

let app: FastifyInstance;

async function createCalendar(app: FastifyInstance, token: string, name = 'Test Calendar') {
  const res = await app.inject({
    method: 'POST',
    url: '/api/v1/calendars',
    headers: { authorization: `Bearer ${token}` },
    payload: { name, color: '#2E6F40' },
  });
  return JSON.parse(res.body).data as { id: string; name: string };
}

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

describe('GET /api/v1/calendars/:id/members', () => {
  it('returns calendar members for a member', async () => {
    const { accessToken: ownerToken } = await createAndLoginTestUser(app, {
      email: 'owner@example.com',
      display_name: 'owner',
    });
    const cal = await createCalendar(app, ownerToken);

    const res = await app.inject({
      method: 'GET',
      url: `/api/v1/calendars/${cal.id}/members`,
      headers: { authorization: `Bearer ${ownerToken}` },
    });
    expect(res.statusCode).toBe(200);
    const body = JSON.parse(res.body);
    expect(body.data.members).toHaveLength(1);
    expect(body.data.members[0].role).toBe('owner');
  });

  it('returns 403 for non-members', async () => {
    const { accessToken: ownerToken } = await createAndLoginTestUser(app, {
      email: 'owner2@example.com',
      display_name: 'owner2',
    });
    const { accessToken: outsiderToken } = await createAndLoginTestUser(app, {
      email: 'outsider@example.com',
      display_name: 'outsider',
    });
    const cal = await createCalendar(app, ownerToken);

    const res = await app.inject({
      method: 'GET',
      url: `/api/v1/calendars/${cal.id}/members`,
      headers: { authorization: `Bearer ${outsiderToken}` },
    });
    expect(res.statusCode).toBe(403);
  });
});

describe('POST /api/v1/calendars/:id/invites and accept flow', () => {
  it('owner can invite a user, user can accept', async () => {
    const { accessToken: ownerToken } = await createAndLoginTestUser(app, {
      email: 'inviter@example.com',
      display_name: 'inviter',
    });
    const { user: member, accessToken: memberToken } = await createAndLoginTestUser(app, {
      email: 'invitee@example.com',
      display_name: 'invitee',
    });
    const cal = await createCalendar(app, ownerToken);

    // Invite
    const inviteRes = await app.inject({
      method: 'POST',
      url: `/api/v1/calendars/${cal.id}/invites`,
      headers: { authorization: `Bearer ${ownerToken}` },
      payload: { username: member.username },
    });
    expect(inviteRes.statusCode).toBe(201);
    const inviteBody = JSON.parse(inviteRes.body);
    const inviteId = inviteBody.data.id;
    expect(inviteBody.data.accepted_at).toBeNull();

    // Check pending invites
    const pendingRes = await app.inject({
      method: 'GET',
      url: '/api/v1/calendars/invites/pending',
      headers: { authorization: `Bearer ${memberToken}` },
    });
    expect(pendingRes.statusCode).toBe(200);
    const pendingBody = JSON.parse(pendingRes.body);
    expect(pendingBody.data.items.length).toBeGreaterThan(0);

    // Accept
    const acceptRes = await app.inject({
      method: 'PATCH',
      url: `/api/v1/calendars/${cal.id}/invites/${inviteId}`,
      headers: { authorization: `Bearer ${memberToken}` },
      payload: { action: 'accept' },
    });
    expect(acceptRes.statusCode).toBe(200);
    const acceptBody = JSON.parse(acceptRes.body);
    expect(acceptBody.data.accepted_at).toBeTruthy();

    // Now the member should see the calendar
    const calListRes = await app.inject({
      method: 'GET',
      url: '/api/v1/calendars',
      headers: { authorization: `Bearer ${memberToken}` },
    });
    expect(calListRes.statusCode).toBe(200);
    const calListBody = JSON.parse(calListRes.body);
    expect(calListBody.data.some((c: { id: string }) => c.id === cal.id)).toBe(true);
  });
});

describe('DELETE /api/v1/calendars/:id/members/:memberId', () => {
  it('owner can remove a member', async () => {
    const { accessToken: ownerToken } = await createAndLoginTestUser(app, {
      email: 'owner3@example.com',
      display_name: 'owner3',
    });
    const { user: member, accessToken: memberToken } = await createAndLoginTestUser(app, {
      email: 'member3@example.com',
      display_name: 'member3',
    });
    const cal = await createCalendar(app, ownerToken);

    // Invite and accept
    const inviteRes = await app.inject({
      method: 'POST',
      url: `/api/v1/calendars/${cal.id}/invites`,
      headers: { authorization: `Bearer ${ownerToken}` },
      payload: { username: member.username },
    });
    const inviteId = JSON.parse(inviteRes.body).data.id;
    await app.inject({
      method: 'PATCH',
      url: `/api/v1/calendars/${cal.id}/invites/${inviteId}`,
      headers: { authorization: `Bearer ${memberToken}` },
      payload: { action: 'accept' },
    });

    // Remove member
    const removeRes = await app.inject({
      method: 'DELETE',
      url: `/api/v1/calendars/${cal.id}/members/${inviteId}`,
      headers: { authorization: `Bearer ${ownerToken}` },
    });
    expect(removeRes.statusCode).toBe(204);

    // Member should no longer see the calendar
    const calListRes = await app.inject({
      method: 'GET',
      url: '/api/v1/calendars',
      headers: { authorization: `Bearer ${memberToken}` },
    });
    const calListBody = JSON.parse(calListRes.body);
    expect(calListBody.data.some((c: { id: string }) => c.id === cal.id)).toBe(false);
  });
});

describe('DELETE /api/v1/calendars/:id/members/me', () => {
  it('accepted member can leave a calendar', async () => {
    const { accessToken: ownerToken } = await createAndLoginTestUser(app, {
      email: 'owner-leave@example.com',
      display_name: 'owner-leave',
    });
    const { user: member, accessToken: memberToken } = await createAndLoginTestUser(app, {
      email: 'member-leave@example.com',
      display_name: 'member-leave',
    });
    const cal = await createCalendar(app, ownerToken, 'Leave Calendar');

    const inviteRes = await app.inject({
      method: 'POST',
      url: `/api/v1/calendars/${cal.id}/invites`,
      headers: { authorization: `Bearer ${ownerToken}` },
      payload: { username: member.username },
    });
    const inviteId = JSON.parse(inviteRes.body).data.id;

    await app.inject({
      method: 'PATCH',
      url: `/api/v1/calendars/${cal.id}/invites/${inviteId}`,
      headers: { authorization: `Bearer ${memberToken}` },
      payload: { action: 'accept' },
    });

    const leaveRes = await app.inject({
      method: 'DELETE',
      url: `/api/v1/calendars/${cal.id}/members/me`,
      headers: { authorization: `Bearer ${memberToken}` },
    });
    expect(leaveRes.statusCode).toBe(204);

    const calListRes = await app.inject({
      method: 'GET',
      url: '/api/v1/calendars',
      headers: { authorization: `Bearer ${memberToken}` },
    });
    const calListBody = JSON.parse(calListRes.body);
    expect(calListBody.data.some((c: { id: string }) => c.id === cal.id)).toBe(false);
  });

  it('last owner cannot leave calendar', async () => {
    const { accessToken: ownerToken } = await createAndLoginTestUser(app, {
      email: 'owner-last@example.com',
      display_name: 'owner-last',
    });
    const cal = await createCalendar(app, ownerToken, 'Last Owner Calendar');

    const leaveRes = await app.inject({
      method: 'DELETE',
      url: `/api/v1/calendars/${cal.id}/members/me`,
      headers: { authorization: `Bearer ${ownerToken}` },
    });

    expect(leaveRes.statusCode).toBe(409);
    const body = JSON.parse(leaveRes.body);
    expect(body.error?.message).toBe('Cannot leave as the last owner');
  });
});


describe("accepted owner authorization", () => {
  it("does not authorize a pending owner membership", async () => {
    const { accessToken: ownerToken } = await createAndLoginTestUser(app, {
      email: 'pending-owner@example.com',
      display_name: 'pending-owner',
    });
    const cal = await createCalendar(app, ownerToken, "Pending owner");
    const sql = getTestDb();
    await sql`
      UPDATE calendar_members
      SET accepted_at = NULL
      WHERE calendar_id = ${cal.id}
    `;

    const update = await app.inject({
      method: "PATCH",
      url: `/api/v1/calendars/${cal.id}`,
      headers: { authorization: ["Bearer", ownerToken].join(" ") },
      payload: { name: "Must not update" },
    });
    expect(update.statusCode).toBe(403);
  });
});
