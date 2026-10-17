import { describe, it, expect, beforeAll, afterAll, beforeEach } from '@jest/globals';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';
import { loginAndGetToken } from '../helpers/auth.js';
import type { FastifyInstance } from 'fastify';

let app: FastifyInstance;
beforeAll(async () => { app = await buildApp(); await app.ready(); });
afterAll(async () => { await app.close(); await closeTestDb(); });
beforeEach(cleanupTestDb);

async function actor() {
  const user = await createTestUser();
  return { ...user, token: await loginAndGetToken(app, user.username, user.password) };
}

function call(token: string, method: 'GET' | 'POST' | 'PATCH' | 'PUT' | 'DELETE', url: string, payload?: object) {
  return app.inject({ method, url: `/api/v1${url}`, headers: { authorization: `Bearer ${token}` }, payload });
}

describe('People and group boundaries', () => {
  it('renames and soft-deletes managed profiles and groups', async () => {
    const owner = await actor();
    const person = (await call(owner.token, 'POST', '/people', { display_name: 'Before' })).json().data;
    const renamedPerson = await call(owner.token, 'PATCH', `/people/${person.id}`, { display_name: ' After ' });
    expect(renamedPerson.statusCode).toBe(200);
    expect(renamedPerson.json()).toEqual({ data: { ...person, display_name: 'After' }, error: null });
    expect((await call(owner.token, 'DELETE', `/people/${person.id}`)).json()).toEqual({ data: { deleted: true }, error: null });
    expect((await call(owner.token, 'GET', '/people')).json().data).not.toEqual(
      expect.arrayContaining([expect.objectContaining({ id: person.id })]),
    );
    const group = (await call(owner.token, 'POST', '/groups', { name: 'Before' })).json().data;
    const renamedGroup = await call(owner.token, 'PATCH', `/groups/${group.id}`, { name: ' After ' });
    expect(renamedGroup.statusCode).toBe(200);
    expect(renamedGroup.json()).toEqual({ data: { ...group, name: 'After' }, error: null });
    expect((await call(owner.token, 'DELETE', `/groups/${group.id}`)).json()).toEqual({ data: { deleted: true }, error: null });
    expect((await call(owner.token, 'GET', '/groups')).json().data).toEqual([]);
    const sql = getTestDb();
    expect((await sql`SELECT deleted_at FROM persons WHERE id = ${person.id}`)[0].deleted_at).not.toBeNull();
    expect((await sql`SELECT deleted_at FROM groups WHERE id = ${group.id}`)[0].deleted_at).not.toBeNull();
  });

  it('validates lifecycle bodies and IDs and requires authentication', async () => {
    const owner = await actor();
    const person = (await call(owner.token, 'POST', '/people', { display_name: 'Managed' })).json().data;
    const group = (await call(owner.token, 'POST', '/groups', { name: 'Team' })).json().data;
    for (const [url, field] of [[`/people/${person.id}`, 'display_name'], [`/groups/${group.id}`, 'name']]) {
      for (const payload of [{}, { [field]: '' }, { [field]: '   ' }, { [field]: 'x'.repeat(121) }, { [field]: 123 }, { [field]: 'Valid', unexpected: true }]) {
        const response = await call(owner.token, 'PATCH', url, payload);
        expect(response.statusCode).toBe(400);
        expect(response.json()).toEqual({ data: null, error: expect.objectContaining({ code: 'VALIDATION_ERROR' }) });
      }
      for (const method of ['PATCH', 'DELETE'] as const) {
        expect((await app.inject({ method, url: `/api/v1${url}`, payload: method === 'PATCH' ? { [field]: 'Valid' } : undefined })).statusCode).toBe(401);
        const invalidUrl = url.replace(/[^/]+$/, 'invalid-id');
        expect((await call(owner.token, method, invalidUrl, method === 'PATCH' ? { [field]: 'Valid' } : undefined)).statusCode).toBe(400);
      }
    }
  });

  it('denies nonmanagers, group members, pending admins and unrelated instance admins', async () => {
    const owner = await actor();
    const member = await actor();
    const pending = await actor();
    const stranger = await actor();
    const sql = getTestDb();
    await sql`UPDATE users SET is_admin = TRUE WHERE id = ${stranger.id}`;
    const person = (await call(owner.token, 'POST', '/people', { display_name: 'Managed' })).json().data;
    const group = (await call(owner.token, 'POST', '/groups', { name: 'Team' })).json().data;
    await call(owner.token, 'POST', `/groups/${group.id}/members`, { username: member.username });
    await call(member.token, 'PATCH', `/groups/${group.id}/invitation`, { accept: true });
    await call(owner.token, 'POST', `/groups/${group.id}/members`, { username: pending.username, role: 'admin' });
    await call(owner.token, 'POST', `/groups/${group.id}/members`, { person_id: person.id });
    for (const denied of [member, pending, stranger]) {
      for (const method of ['PATCH', 'DELETE'] as const) {
        expect((await call(denied.token, method, `/people/${person.id}`, method === 'PATCH' ? { display_name: 'Hijack' } : undefined)).statusCode).toBe(403);
        expect((await call(denied.token, method, `/groups/${group.id}`, method === 'PATCH' ? { name: 'Hijack' } : undefined)).statusCode).toBe(404);
      }
    }
    expect((await call(owner.token, 'GET', '/people')).json().data).toEqual(expect.arrayContaining([expect.objectContaining({ id: person.id, display_name: 'Managed' })]));
    expect((await call(owner.token, 'GET', '/groups')).json().data).toEqual(expect.arrayContaining([expect.objectContaining({ id: group.id, name: 'Team' })]));
  });

  it('protects login-backed profiles and self even from their manager', async () => {
    const owner = await actor();
    const person = (await call(owner.token, 'POST', '/people', { display_name: 'Activated' })).json().data;
    await call(owner.token, 'POST', `/people/${person.id}/activate`, { username: 'protectedprofile', password: 'ProtectedPassword123!' });
    const profileToken = await loginAndGetToken(app, 'protectedprofile', 'ProtectedPassword123!');
    for (const [token, id] of [[owner.token, person.id], [owner.token, owner.id], [profileToken, person.id]]) {
      expect((await call(token, 'DELETE', `/people/${id}`)).statusCode).toBe(409);
      expect((await call(token, 'PATCH', `/people/${id}`, { display_name: 'Forbidden rename' })).statusCode).toBe(409);
    }
    expect((await call(profileToken, 'GET', '/people')).json().data).toEqual(expect.arrayContaining([
      expect.objectContaining({ id: person.id, display_name: 'Activated', user_id: person.id }),
    ]));
    expect((await call(profileToken, 'GET', '/calendars')).json().data).toHaveLength(1);
  });

  it('preserves group calendars and history while revoking every member and explicit calendar invite', async () => {
    const sql = getTestDb();
    const owner = await actor();
    const member = await actor();
    const invited = await actor();
    const group = (await call(owner.token, 'POST', '/groups', { name: 'Archive team' })).json().data;
    await call(owner.token, 'POST', `/groups/${group.id}/members`, { username: member.username, role: 'admin' });
    await call(member.token, 'PATCH', `/groups/${group.id}/invitation`, { accept: true });
    await call(owner.token, 'POST', `/groups/${group.id}/members`, { username: invited.username });
    const calendar = (await call(owner.token, 'POST', '/calendars', { group_id: group.id, name: 'Archive schedule' })).json().data;
    await sql`INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at) VALUES (${calendar.id}, ${invited.id}, 'member', now())`;
    const task = (await call(owner.token, 'POST', '/tasks', { calendar_id: calendar.id, assigned_to: member.id, title: 'Retained task' })).json().data;
    const event = (await call(owner.token, 'POST', '/events', {
      calendar_id: calendar.id, title: 'Retained event', start_at: '2026-11-01T10:00:00Z', end_at: '2026-11-01T11:00:00Z',
    })).json().data;
    expect(event.id).toBeDefined();
    await sql`INSERT INTO event_comments (event_id, author_id, body) VALUES (${event.id}, ${member.id}, 'Retained comment')`;
    await sql`INSERT INTO event_reminders (event_id, user_id, offset_min) VALUES (${event.id}, ${member.id}, 10)`;
    await sql`INSERT INTO notifications (user_id, reference_type, reference_id, type, channel, trigger_at)
      VALUES (${member.id}, 'event', ${event.id}, 'reminder', 'browser', now())`;
    await sql`UPDATE users SET default_event_calendar_id = ${calendar.id}, default_task_calendar_id = ${calendar.id}, default_memo_calendar_id = ${calendar.id}
      WHERE id IN (${owner.id}, ${member.id}, ${invited.id})`;
    const personalTask = (await call(member.token, 'POST', '/tasks', {
      calendar_id: (await sql`SELECT id FROM calendars WHERE personal_user_id = ${member.id}`)[0].id,
      title: 'Keep personal data',
    })).json().data;

    expect((await call(member.token, 'PATCH', `/groups/${group.id}`, { name: 'Co-admin rename' })).statusCode).toBe(200);
    expect((await call(member.token, 'DELETE', `/groups/${group.id}`)).statusCode).toBe(200);

    for (const user of [owner, member, invited]) {
      expect((await call(user.token, 'GET', '/groups')).json().data).toEqual([]);
      expect((await call(user.token, 'GET', `/groups/${group.id}/members`)).statusCode).toBe(404);
      expect((await call(user.token, 'GET', '/calendars')).json().data).not.toEqual(expect.arrayContaining([expect.objectContaining({ id: calendar.id })]));
      expect((await call(user.token, 'GET', `/tasks/${task.id}`)).statusCode).toBe(403);
      expect((await call(user.token, 'GET', `/events/${event.id}`)).statusCode).toBe(404);
      const defaults = (await call(user.token, 'GET', '/users/me')).json().data;
      const personal = (await sql`SELECT id FROM calendars WHERE personal_user_id = ${user.id}`)[0];
      expect(defaults).toEqual(expect.objectContaining({ default_event_calendar_id: personal.id, default_task_calendar_id: personal.id, default_memo_calendar_id: personal.id }));
    }
    expect((await sql`SELECT deleted_at FROM calendars WHERE id = ${calendar.id}`)[0].deleted_at).not.toBeNull();
    expect((await sql`SELECT deleted_at, assigned_to FROM tasks WHERE id = ${task.id}`)[0]).toEqual(expect.objectContaining({ deleted_at: null, assigned_to: member.id }));
    expect((await sql`SELECT deleted_at FROM events WHERE id = ${event.id}`)[0].deleted_at).toBeNull();
    expect(await sql`SELECT id FROM event_comments WHERE event_id = ${event.id}`).toHaveLength(1);
    expect(await sql`SELECT id FROM event_reminders WHERE event_id = ${event.id}`).toHaveLength(0);
    expect(await sql`SELECT id FROM notifications WHERE reference_id = ${event.id}`).toHaveLength(0);
    expect(await sql`SELECT id FROM calendar_members WHERE calendar_id = ${calendar.id}`).toHaveLength(0);
    expect(await sql`SELECT id FROM group_members WHERE group_id = ${group.id}`).toHaveLength(0);
    expect((await call(member.token, 'GET', `/tasks/${personalTask.id}`)).statusCode).toBe(200);
    expect((await call(member.token, 'DELETE', `/groups/${group.id}`)).statusCode).toBe(404);
    expect((await call(member.token, 'POST', `/groups/${group.id}/members`, { username: owner.username })).statusCode).toBe(404);
    expect((await call(invited.token, 'PATCH', `/groups/${group.id}/invitation`, { accept: true })).statusCode).toBe(404);
  });

  it('removes managed profile relationships but preserves shared participation history and other members data', async () => {
    const sql = getTestDb();
    const owner = await actor();
    const coManager = await actor();
    const person = (await call(owner.token, 'POST', '/people', { display_name: 'Archived profile' })).json().data;
    await sql`INSERT INTO person_managers (person_id, manager_id) VALUES (${person.id}, ${coManager.id})`;
    expect((await call(coManager.token, 'PATCH', `/people/${person.id}`, { display_name: 'Co-managed' })).statusCode).toBe(200);
    const group = (await call(owner.token, 'POST', '/groups', { name: 'Keep team' })).json().data;
    await call(owner.token, 'POST', `/groups/${group.id}/members`, { person_id: person.id, role: 'admin' });
    const calendar = (await call(owner.token, 'POST', '/calendars', { owner_id: person.id, name: 'Profile schedule' })).json().data;
    expect(calendar.id).toBeDefined();
    await sql`INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at) VALUES (${calendar.id}, ${coManager.id}, 'member', now()) ON CONFLICT DO NOTHING`;
    await call(coManager.token, 'PATCH', '/users/me', { default_task_calendar_id: calendar.id });
    const task = (await call(owner.token, 'POST', '/tasks', { calendar_id: calendar.id, assigned_to: coManager.id, title: 'Archived task' })).json().data;
    const sharedCalendar = (await call(owner.token, 'POST', '/calendars', { group_id: group.id, name: 'Keep shared schedule' })).json().data;
    const event = (await call(owner.token, 'POST', '/events', {
      calendar_id: sharedCalendar.id, title: 'Keep participation', start_at: '2026-11-01T10:00:00Z', end_at: '2026-11-01T11:00:00Z',
    })).json().data;
    await sql`INSERT INTO event_attendees (event_id, user_id) VALUES (${event.id}, ${person.id}) ON CONFLICT DO NOTHING`;
    await sql`INSERT INTO event_permissions (event_id, person_id, can_edit) VALUES (${event.id}, ${person.id}, TRUE)`;
    await sql`INSERT INTO person_shares (person_id, recipient_id, visibility) VALUES
      (${person.id}, ${coManager.id}, 'full'), (${owner.id}, ${person.id}, 'full')`;

    expect((await call(coManager.token, 'DELETE', `/people/${person.id}`)).statusCode).toBe(200);

    expect((await call(owner.token, 'GET', '/people')).json().data).not.toEqual(expect.arrayContaining([expect.objectContaining({ id: person.id })]));
    expect((await call(owner.token, 'GET', `/groups/${group.id}/members`)).json().data).not.toEqual(expect.arrayContaining([expect.objectContaining({ person_id: person.id })]));
    expect(await sql`SELECT * FROM person_managers WHERE person_id = ${person.id} OR manager_id = ${person.id}`).toHaveLength(0);
    expect(await sql`SELECT * FROM person_shares WHERE person_id = ${person.id} OR recipient_id = ${person.id}`).toHaveLength(0);
    expect(await sql`SELECT * FROM event_permissions WHERE person_id = ${person.id}`).toHaveLength(0);
    expect(await sql`SELECT * FROM event_attendees WHERE event_id = ${event.id} AND user_id = ${person.id}`).toHaveLength(1);
    expect((await sql`SELECT deleted_at FROM calendars WHERE id = ${calendar.id}`)[0].deleted_at).not.toBeNull();
    expect((await sql`SELECT deleted_at, assigned_to FROM tasks WHERE id = ${task.id}`)[0]).toEqual(expect.objectContaining({ deleted_at: null, assigned_to: coManager.id }));
    expect((await call(coManager.token, 'GET', `/tasks/${task.id}`)).statusCode).toBe(403);
    const personal = (await sql`SELECT id FROM calendars WHERE personal_user_id = ${coManager.id}`)[0];
    expect((await call(coManager.token, 'GET', '/users/me')).json().data.default_task_calendar_id).toBe(personal.id);
    expect((await call(owner.token, 'GET', `/events/${event.id}`)).statusCode).toBe(200);
    expect((await call(owner.token, 'GET', '/calendars')).json().data).toEqual(expect.arrayContaining([expect.objectContaining({ id: sharedCalendar.id })]));
    expect((await call(owner.token, 'DELETE', `/people/${person.id}`)).statusCode).toBe(403);
    expect((await call(owner.token, 'POST', `/people/${person.id}/activate`, { username: 'deletedprofile', password: 'DeletedPassword123!' })).statusCode).toBe(403);
  });

  it('does not delete the last accepted group admin through a managed profile', async () => {
    const owner = await actor();
    const person = (await call(owner.token, 'POST', '/people', { display_name: 'Only admin' })).json().data;
    const group = (await call(owner.token, 'POST', '/groups', { name: 'Keep administered' })).json().data;
    const membership = (await call(owner.token, 'POST', `/groups/${group.id}/members`, { person_id: person.id, role: 'admin' })).json().data;
    const members = (await call(owner.token, 'GET', `/groups/${group.id}/members`)).json().data;
    const ownerMembership = members.find((entry: { person_id: string }) => entry.person_id === owner.id);
    expect((await call(owner.token, 'DELETE', `/groups/${group.id}/members/${ownerMembership.id}`)).statusCode).toBe(200);
    expect((await call(owner.token, 'DELETE', `/people/${person.id}`)).statusCode).toBe(409);
    expect((await getTestDb()`SELECT deleted_at FROM persons WHERE id = ${person.id}`)[0].deleted_at).toBeNull();
    expect(await getTestDb()`SELECT id FROM group_members WHERE id = ${membership.id}`).toHaveLength(1);
  });

  it('creates a login-independent profile and activates that same identity', async () => {
    const owner = await actor();
    const created = await call(owner.token, 'POST', '/people', { display_name: 'Managed person' });
    expect(created.statusCode).toBe(201);
    const person = created.json().data;
    expect(person.user_id).toBeNull();
    const activated = await call(owner.token, 'POST', `/people/${person.id}/activate`, { username: 'newprofile', password: 'ProfilePassword123!' });
    expect(activated.statusCode).toBe(201);
    expect(activated.json().data.id).toBe(person.id);
    const token = await loginAndGetToken(app, 'newprofile', 'ProfilePassword123!');
    const people = await call(token, 'GET', '/people');
    expect(people.json().data).toEqual(expect.arrayContaining([expect.objectContaining({ id: person.id })]));
    const shares = await call(owner.token, 'GET', `/people/${person.id}/shares`);
    expect(shares.statusCode).toBe(200);
  });

  it('releases an activated profile to its login without deleting its calendar', async () => {
    const owner = await actor();
    const created = await call(owner.token, 'POST', '/people', { display_name: 'Independent profile' });
    const person = created.json().data;
    await call(owner.token, 'POST', `/people/${person.id}/activate`, { username: 'independent', password: 'IndependentPassword123!' });
    const profileToken = await loginAndGetToken(app, 'independent', 'IndependentPassword123!');
    const calendarBefore = (await call(profileToken, 'GET', '/calendars')).json().data[0];
    const otherManager = await actor();
    await getTestDb()`INSERT INTO person_managers (person_id, manager_id) VALUES (${person.id}, ${otherManager.id})`;
    await getTestDb()`INSERT INTO person_shares (person_id, recipient_id, visibility) VALUES (${owner.id}, ${otherManager.id}, 'full')`;

    expect((await call(otherManager.token, 'POST', `/people/${person.id}/release`)).statusCode).toBe(403);

    const released = await call(owner.token, 'POST', `/people/${person.id}/release`);

    expect(released.statusCode).toBe(200);
    expect((await call(owner.token, 'GET', '/people')).json().data).not.toEqual(
      expect.arrayContaining([expect.objectContaining({ id: person.id })]),
    );
    expect((await call(owner.token, 'GET', '/calendars')).json().data).not.toEqual(
      expect.arrayContaining([expect.objectContaining({ id: calendarBefore.id })]),
    );
    expect((await call(profileToken, 'GET', '/calendars')).json().data).toEqual(
      expect.arrayContaining([expect.objectContaining({ id: calendarBefore.id, personal_user_id: person.id })]),
    );
    expect((await call(profileToken, 'GET', '/people')).json().data).toEqual(
      expect.arrayContaining([expect.objectContaining({ id: person.id, can_manage: true })]),
    );
    expect((await call(owner.token, 'POST', `/people/${person.id}/release`)).statusCode).toBe(409);
    expect((await call(otherManager.token, 'POST', `/people/${person.id}/managers`, { manager_id: owner.id })).statusCode).toBe(409);
  });

  it('does not reveal unrelated people or groups, including to an instance admin', async () => {
    const owner = await actor();
    const stranger = await actor();
    const group = (await call(owner.token, 'POST', '/groups', { name: 'Private group' })).json().data;
    const listed = await call(stranger.token, 'GET', '/people');
    expect(listed.json().data.map((person: { id: string }) => person.id)).toEqual([stranger.id]);
    expect((await call(stranger.token, 'GET', `/groups/${group.id}/members`)).statusCode).toBe(404);
    expect((await call(stranger.token, 'GET', `/people/${owner.id}/shares`)).statusCode).toBe(403);
  });

  it('requires invitation acceptance and grants no profile management to group admins', async () => {
    const owner = await actor();
    const member = await actor();
    const group = (await call(owner.token, 'POST', '/groups', { name: 'Team' })).json().data;
    expect((await call(owner.token, 'POST', `/groups/${group.id}/members`, { username: member.username })).statusCode).toBe(201);
    expect((await call(member.token, 'GET', `/groups/${group.id}/members`)).statusCode).toBe(404);
    expect((await call(member.token, 'PATCH', `/groups/${group.id}/invitation`, { accept: true })).statusCode).toBe(200);
    expect((await call(member.token, 'GET', '/people')).json().data).toHaveLength(2);
    expect((await call(owner.token, 'GET', `/people/${member.id}/shares`)).statusCode).toBe(403);
    expect((await call(member.token, 'POST', `/groups/${group.id}/members`, { person_id: owner.id })).statusCode).toBe(404);
    expect((await call(member.token, 'POST', '/groups', { name: '' })).statusCode).toBe(400);
    const members = (await call(owner.token, 'GET', `/groups/${group.id}/members`)).json().data;
    const ownerMembership = members.find((entry: { person_id: string }) => entry.person_id === owner.id);
    const memberMembership = members.find((entry: { person_id: string }) => entry.person_id === member.id);
    expect((await call(owner.token, 'DELETE', `/groups/${group.id}/members/${ownerMembership.id}`)).statusCode).toBe(409);
    expect((await call(owner.token, 'PATCH', `/groups/${group.id}/members/${memberMembership.id}`, { role: 'admin' })).statusCode).toBe(200);
    expect((await call(owner.token, 'DELETE', `/groups/${group.id}/members/${ownerMembership.id}`)).statusCode).toBe(200);
    expect((await call(owner.token, 'GET', `/groups/${group.id}/members`)).statusCode).toBe(404);
  });

  it('revokes group-calendar access and resets defaults while preserving task history', async () => {
    const sql = getTestDb();
    const owner = await actor();
    const member = await actor();
    const group = (await call(owner.token, 'POST', '/groups', { name: 'Shared schedule' })).json().data;
    await call(owner.token, 'POST', `/groups/${group.id}/members`, { username: member.username });
    await call(member.token, 'PATCH', `/groups/${group.id}/invitation`, { accept: true });
    const calendar = (await call(owner.token, 'POST', '/calendars', {
      group_id: group.id,
      name: 'Group calendar',
    })).json().data;
    const preferred = await call(member.token, 'PATCH', '/users/me', {
      default_task_calendar_id: calendar.id,
    });
    expect(preferred.statusCode).toBe(200);
    const task = await call(owner.token, 'POST', '/tasks', {
      calendar_id: calendar.id,
      assigned_to: member.id,
      title: 'Keep assigned history',
    });
    expect(task.statusCode).toBe(201);
    const taskId = task.json().data.id as string;
    expect((await call(member.token, 'GET', `/tasks/${taskId}`)).statusCode).toBe(200);

    const members = (await call(owner.token, 'GET', `/groups/${group.id}/members`)).json().data;
    const memberRow = members.find((entry: { person_id: string }) => entry.person_id === member.id);
    expect((await call(owner.token, 'DELETE', `/groups/${group.id}/members/${memberRow.id}`)).statusCode).toBe(200);

    expect((await call(member.token, 'GET', `/tasks/${taskId}`)).statusCode).toBe(403);
    expect((await call(member.token, 'GET', '/calendars')).json().data.some((item: { id: string }) => item.id === calendar.id)).toBe(false);
    const profile = (await call(member.token, 'GET', '/users/me')).json().data;
    const personal = (await call(member.token, 'GET', '/calendars')).json().data
      .find((item: { personal_user_id: string | null }) => item.personal_user_id === member.id);
    expect(profile.default_task_calendar_id).toBe(personal.id);
    const retainedTask = await sql<{ assigned_to: string }[]>`SELECT assigned_to FROM tasks WHERE id = ${taskId}`;
    expect(retainedTask[0].assigned_to).toBe(member.id);
  });
});