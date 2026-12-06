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
    expect(body.error?.message).toBe('Transfer ownership before leaving the calendar');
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

describe('personal calendar and membership access rules', () => {
  it('prevents deleting, leaving, or transferring the personal calendar', async () => {
    const { user: owner, accessToken: ownerToken } = await createAndLoginTestUser(app, {
      email: 'personal-owner@example.com',
      display_name: 'Personal Owner',
    });
    const { user: member, accessToken: memberToken } = await createAndLoginTestUser(app, {
      email: 'personal-member@example.com',
      display_name: 'Personal Member',
    });
    const calendars = await app.inject({
      method: 'GET',
      url: '/api/v1/calendars',
      headers: { authorization: `Bearer ${ownerToken}` },
    });
    const personal = calendars.json().data.find((calendar: { personal_user_id: string | null }) => calendar.personal_user_id === owner.id);

    const removeCalendar = await app.inject({
      method: 'DELETE',
      url: `/api/v1/calendars/${personal.id}`,
      headers: { authorization: `Bearer ${ownerToken}` },
    });
    expect(removeCalendar.statusCode).toBe(409);

    const leaveCalendar = await app.inject({
      method: 'DELETE',
      url: `/api/v1/calendars/${personal.id}/members/me`,
      headers: { authorization: `Bearer ${ownerToken}` },
    });
    expect(leaveCalendar.statusCode).toBe(409);

    const ownerInvite = await app.inject({
      method: 'POST',
      url: `/api/v1/calendars/${personal.id}/invites`,
      headers: { authorization: `Bearer ${ownerToken}` },
      payload: { username: member.username, role: 'owner' },
    });
    expect(ownerInvite.statusCode).toBe(409);

    const memberInvite = await app.inject({
      method: 'POST',
      url: `/api/v1/calendars/${personal.id}/invites`,
      headers: { authorization: `Bearer ${ownerToken}` },
      payload: { username: member.username },
    });
    const inviteId = memberInvite.json().data.id as string;
    await app.inject({
      method: 'PATCH',
      url: `/api/v1/calendars/${personal.id}/invites/${inviteId}`,
      headers: { authorization: `Bearer ${memberToken}` },
      payload: { action: 'accept' },
    });
    const transfer = await app.inject({
      method: 'PATCH',
      url: `/api/v1/calendars/${personal.id}/members/${inviteId}`,
      headers: { authorization: `Bearer ${ownerToken}` },
      payload: { role: 'owner' },
    });
    expect(transfer.statusCode).toBe(409);
  });

  it('requires ownership transfer before leaving a regular calendar', async () => {
    const { user: owner, accessToken: ownerToken } = await createAndLoginTestUser(app, {
      email: 'transfer-owner@example.com',
      display_name: 'Transfer Owner',
    });
    const { user: member, accessToken: memberToken } = await createAndLoginTestUser(app, {
      email: 'transfer-member@example.com',
      display_name: 'Transfer Member',
    });
    const calendar = await createCalendar(app, ownerToken, 'Transfer Calendar');
    const invite = await app.inject({
      method: 'POST',
      url: `/api/v1/calendars/${calendar.id}/invites`,
      headers: { authorization: `Bearer ${ownerToken}` },
      payload: { username: member.username },
    });
    const memberId = invite.json().data.id as string;
    await app.inject({
      method: 'PATCH',
      url: `/api/v1/calendars/${calendar.id}/invites/${memberId}`,
      headers: { authorization: `Bearer ${memberToken}` },
      payload: { action: 'accept' },
    });

    const transferred = await app.inject({
      method: 'PATCH',
      url: `/api/v1/calendars/${calendar.id}/members/${memberId}`,
      headers: { authorization: `Bearer ${ownerToken}` },
      payload: { role: 'owner' },
    });
    expect(transferred.statusCode).toBe(200);
    expect(transferred.json().data.role).toBe('owner');

    const leave = await app.inject({
      method: 'DELETE',
      url: `/api/v1/calendars/${calendar.id}/members/me`,
      headers: { authorization: `Bearer ${ownerToken}` },
    });
    expect(leave.statusCode).toBe(204);

    const sql = getTestDb();
    const [updatedCalendar] = await sql<{ owner_id: string }[]>`SELECT owner_id FROM calendars WHERE id = ${calendar.id}`;
    expect(updatedCalendar.owner_id).toBe(member.id);
    const oldOwnerCalendars = await app.inject({
      method: 'GET',
      url: '/api/v1/calendars',
      headers: { authorization: `Bearer ${ownerToken}` },
    });
    expect(oldOwnerCalendars.json().data.some((item: { id: string }) => item.id === calendar.id)).toBe(false);
  });

  it('revokes calendar access without deleting event/task history and restores it after re-invite acceptance', async () => {
    const sql = getTestDb();
    const { user: owner, accessToken: ownerToken } = await createAndLoginTestUser(app, {
      email: 'revoke-owner@example.com',
      display_name: 'Revoke Owner',
    });
    const { user: member, accessToken: memberToken } = await createAndLoginTestUser(app, {
      email: 'revoke-member@example.com',
      display_name: 'Revoke Member',
    });
    const calendar = await createCalendar(app, ownerToken, 'Revocation Calendar');
    const invite = await app.inject({
      method: 'POST',
      url: `/api/v1/calendars/${calendar.id}/invites`,
      headers: { authorization: `Bearer ${ownerToken}` },
      payload: { username: member.username },
    });
    const memberId = invite.json().data.id as string;
    await app.inject({
      method: 'PATCH',
      url: `/api/v1/calendars/${calendar.id}/invites/${memberId}`,
      headers: { authorization: `Bearer ${memberToken}` },
      payload: { action: 'accept' },
    });

    const profile = await app.inject({
      method: 'PATCH',
      url: '/api/v1/users/me',
      headers: { authorization: `Bearer ${memberToken}` },
      payload: {
        default_event_calendar_id: calendar.id,
        default_task_calendar_id: calendar.id,
        default_memo_calendar_id: calendar.id,
      },
    });
    expect(profile.statusCode).toBe(200);

    const [event] = await sql<{ id: string }[]>`
      INSERT INTO events (calendar_id, created_by, title, start_at, end_at)
      VALUES (${calendar.id}, ${owner.id}, 'Retained event', now(), now() + interval '1 hour')
      RETURNING id
    `;
    await sql`INSERT INTO event_attendees (event_id, user_id) VALUES (${event.id}, ${member.id})`;
    await sql`
      INSERT INTO event_reminders (event_id, user_id, offset_min)
      VALUES (${event.id}, ${member.id}, 10)
    `;
    await sql`
      INSERT INTO notifications (user_id, reference_type, reference_id, type, channel, payload, trigger_at)
      VALUES (${member.id}, 'event', ${event.id}, 'update', 'browser', ${sql.json({ title: 'Retained event' })}, now())
    `;
    const taskCreate = await app.inject({
      method: 'POST',
      url: '/api/v1/tasks',
      headers: { authorization: `Bearer ${ownerToken}` },
      payload: { calendar_id: calendar.id, assigned_to: member.id, title: 'Retained task' },
    });
    expect(taskCreate.statusCode).toBe(201);
    const taskId = taskCreate.json().data.id as string;
    expect((await app.inject({ method: 'GET', url: `/api/v1/events/${event.id}`, headers: { authorization: `Bearer ${memberToken}` } })).statusCode).toBe(200);
    expect((await app.inject({ method: 'GET', url: `/api/v1/tasks/${taskId}`, headers: { authorization: `Bearer ${memberToken}` } })).statusCode).toBe(200);

    const remove = await app.inject({
      method: 'DELETE',
      url: `/api/v1/calendars/${calendar.id}/members/${memberId}`,
      headers: { authorization: `Bearer ${ownerToken}` },
    });
    expect(remove.statusCode).toBe(204);
    expect((await app.inject({ method: 'GET', url: `/api/v1/events/${event.id}`, headers: { authorization: `Bearer ${memberToken}` } })).statusCode).toBe(404);
    expect((await app.inject({ method: 'GET', url: `/api/v1/tasks/${taskId}`, headers: { authorization: `Bearer ${memberToken}` } })).statusCode).toBe(403);
    expect((await app.inject({ method: 'GET', url: `/api/v1/calendars/${calendar.id}/memos`, headers: { authorization: `Bearer ${memberToken}` } })).statusCode).toBe(403);
    expect((await app.inject({ method: 'GET', url: '/api/v1/calendars', headers: { authorization: `Bearer ${memberToken}` } })).json().data.some((item: { id: string }) => item.id === calendar.id)).toBe(false);

    const memberProfile = await app.inject({
      method: 'GET',
      url: '/api/v1/users/me',
      headers: { authorization: `Bearer ${memberToken}` },
    });
    const personal = (await app.inject({ method: 'GET', url: '/api/v1/calendars', headers: { authorization: `Bearer ${memberToken}` } }))
      .json().data.find((item: { personal_user_id: string | null }) => item.personal_user_id === member.id);
    expect(memberProfile.json().data).toMatchObject({
      default_event_calendar_id: personal.id,
      default_task_calendar_id: personal.id,
      default_memo_calendar_id: personal.id,
    });

    const retainedAttendee = await sql<{ user_id: string }[]>`SELECT user_id FROM event_attendees WHERE event_id = ${event.id}`;
    const retainedTask = await sql<{ assigned_to: string }[]>`SELECT assigned_to FROM tasks WHERE id = ${taskId}`;
    const deletedReminders = await sql<{ count: number }[]>`SELECT COUNT(*)::int AS count FROM event_reminders WHERE event_id = ${event.id} AND user_id = ${member.id}`;
    const deletedNotifications = await sql<{ count: number }[]>`SELECT COUNT(*)::int AS count FROM notifications WHERE user_id = ${member.id} AND reference_id = ${event.id}`;
    expect(retainedAttendee).toEqual([{ user_id: member.id }]);
    expect(retainedTask[0].assigned_to).toBe(member.id);
    expect(deletedReminders[0].count).toBe(0);
    expect(deletedNotifications[0].count).toBe(1);
    expect((await sql<{ type: string }[]>`
      SELECT type FROM notifications WHERE user_id = ${member.id} AND reference_id = ${event.id}
    `)[0].type).toBe('event_unavailable');

    const reinvite = await app.inject({
      method: 'POST',
      url: `/api/v1/calendars/${calendar.id}/invites`,
      headers: { authorization: `Bearer ${ownerToken}` },
      payload: { username: member.username },
    });
    const reinviteId = reinvite.json().data.id as string;
    await app.inject({
      method: 'PATCH',
      url: `/api/v1/calendars/${calendar.id}/invites/${reinviteId}`,
      headers: { authorization: `Bearer ${memberToken}` },
      payload: { action: 'accept' },
    });
    expect((await app.inject({ method: 'GET', url: `/api/v1/events/${event.id}`, headers: { authorization: `Bearer ${memberToken}` } })).statusCode).toBe(200);
    expect((await app.inject({ method: 'GET', url: `/api/v1/tasks/${taskId}`, headers: { authorization: `Bearer ${memberToken}` } })).statusCode).toBe(200);
  });
});
