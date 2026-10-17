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