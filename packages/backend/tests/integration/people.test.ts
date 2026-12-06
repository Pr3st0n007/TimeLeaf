import { describe, it, expect, beforeAll, afterAll, beforeEach, jest } from '@jest/globals';
import { PersonManagerSchema } from '@timeleaf/shared';
import * as peopleRepo from '../../src/people/people.repo.js';
import * as sse from '../../src/sync/sse.js';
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
  it('lists and revokes delegated managers without removing the creator', async () => {
    const owner = await actor();
    const manager = await actor();
    const person = (await call(owner.token, 'POST', '/people', { display_name: 'Delegated' })).json().data;
    await getTestDb()`INSERT INTO person_shares (person_id, recipient_id, visibility) VALUES (${manager.id}, ${owner.id}, 'full')`;
    expect((await call(owner.token, 'POST', `/people/${person.id}/managers`, { manager_id: manager.id })).statusCode).toBe(200);
    const listed = await call(manager.token, 'GET', `/people/${person.id}/managers`);
    expect(listed.statusCode).toBe(200);
    expect(PersonManagerSchema.array().safeParse(listed.json().data).success).toBe(true);
    expect(listed.json()).toEqual({ data: expect.arrayContaining([
      { manager_id: owner.id, display_name: owner.display_name, can_revoke: false },
      { manager_id: manager.id, display_name: manager.display_name, can_revoke: true },
    ]), error: null });
    expect((await call(manager.token, 'DELETE', `/people/${person.id}/managers/${owner.id}`)).statusCode).toBe(409);
    expect((await call(manager.token, 'DELETE', `/people/${person.id}/managers/${manager.id}`)).json()).toEqual({ data: { deleted: true }, error: null });
    expect((await call(manager.token, 'GET', `/people/${person.id}/managers`)).statusCode).toBe(403);
    expect((await call(manager.token, 'POST', `/people/${person.id}/managers`, { manager_id: manager.id })).statusCode).toBe(403);
    expect((await call(manager.token, 'PATCH', `/people/${person.id}`, { display_name: 'Denied' })).statusCode).toBe(403);
  });

  it('validates manager routes and rejects outsiders, absent grants and non-login managers', async () => {
    const owner = await actor();
    const stranger = await actor();
    const person = (await call(owner.token, 'POST', '/people', { display_name: 'Managed' })).json().data;
    const noLogin = (await call(owner.token, 'POST', '/people', { display_name: 'Not a manager' })).json().data;
    for (const [method, suffix] of [['GET', ''], ['DELETE', `/${owner.id}`]] as const) {
      const url = `/people/${person.id}/managers${suffix}`;
      expect((await app.inject({ method, url: `/api/v1${url}` })).statusCode).toBe(401);
      expect((await call(stranger.token, method, url)).statusCode).toBe(403);
      expect((await call(owner.token, method, url.replace(person.id, 'bad-id'))).statusCode).toBe(400);
      expect((await call(owner.token, method, url.replace(person.id, '00000000-0000-4000-8000-000000000000'))).statusCode).toBe(403);
    }
    expect((await call(owner.token, 'DELETE', `/people/${person.id}/managers/bad-id`)).statusCode).toBe(400);
    const missing = await call(owner.token, 'DELETE', `/people/${person.id}/managers/${stranger.id}`);
    expect(missing.statusCode).toBe(404);
    expect(missing.json()).toEqual({ data: null, error: expect.objectContaining({ code: 'RESOURCE_NOT_FOUND' }) });
    expect((await call(owner.token, 'POST', `/people/${person.id}/managers`, { manager_id: noLogin.id })).statusCode).toBe(400);
    expect((await call(owner.token, 'GET', `/people/${owner.id}/managers`)).json()).toEqual({ data: [], error: null });
  });

  it('prevents orphaning no-login profiles but permits self-removal when the profile has a login', async () => {
    const owner = await actor();
    const manager = await actor();
    const sql = getTestDb();
    const person = (await call(owner.token, 'POST', '/people', { display_name: 'Legacy grant' })).json().data;
    await sql`UPDATE persons SET created_by = NULL WHERE id = ${person.id}`;
    expect((await call(owner.token, 'GET', `/people/${person.id}/managers`)).json().data[0].can_revoke).toBe(false);
    expect((await call(owner.token, 'DELETE', `/people/${person.id}/managers/${owner.id}`)).statusCode).toBe(409);
    const invalidManager = (await call(owner.token, 'POST', '/people', { display_name: 'Legacy non-login manager' })).json().data;
    await sql`INSERT INTO person_managers (person_id, manager_id) VALUES (${person.id}, ${invalidManager.id})`;
    expect((await call(owner.token, 'GET', `/people/${person.id}/managers`)).json().data[0].can_revoke).toBe(false);
    expect((await call(owner.token, 'DELETE', `/people/${person.id}/managers/${owner.id}`)).statusCode).toBe(409);
    expect((await call(owner.token, 'DELETE', `/people/${person.id}/managers/${invalidManager.id}`)).statusCode).toBe(200);
    await sql`INSERT INTO person_managers (person_id, manager_id) VALUES (${person.id}, ${manager.id})`;
    const results = await Promise.all([
      call(owner.token, 'DELETE', `/people/${person.id}/managers/${manager.id}`),
      call(manager.token, 'DELETE', `/people/${person.id}/managers/${owner.id}`),
    ]);
    expect(results.map((response) => response.statusCode).sort()).toEqual([200, 403]);
    expect(await sql`SELECT manager_id FROM person_managers WHERE person_id = ${person.id}`).toHaveLength(1);
    await sql`INSERT INTO person_managers (person_id, manager_id) VALUES (${owner.id}, ${manager.id})`;
    expect((await call(manager.token, 'DELETE', `/people/${owner.id}/managers/${manager.id}`)).statusCode).toBe(200);
    expect((await call(owner.token, 'GET', `/people/${owner.id}/managers`)).statusCode).toBe(200);
  });

  it('rechecks grant authorization under the profile lock after a concurrent revocation', async () => {
    const owner = await actor();
    const manager = await actor();
    const sql = getTestDb();
    const person = (await call(owner.token, 'POST', '/people', { display_name: 'Race' })).json().data;
    await sql`INSERT INTO person_managers (person_id, manager_id) VALUES (${person.id}, ${manager.id})`;
    let resume!: () => void;
    let entered!: () => void;
    const paused = new Promise<void>((resolve) => { resume = resolve; });
    const reachedRepo = new Promise<void>((resolve) => { entered = resolve; });
    const original = peopleRepo.setManager;
    const grant = jest.spyOn(peopleRepo, 'setManager').mockImplementationOnce(async (...args) => {
      entered();
      await paused;
      return original(...args);
    });
    try {
      const pending = call(manager.token, 'POST', `/people/${person.id}/managers`, { manager_id: manager.id }).then((response) => response);
      await reachedRepo;
      expect((await call(owner.token, 'DELETE', `/people/${person.id}/managers/${manager.id}`)).statusCode).toBe(200);
      resume();
      expect((await pending).statusCode).toBe(403);
      expect(await sql`SELECT manager_id FROM person_managers WHERE person_id = ${person.id} AND manager_id = ${manager.id}`).toHaveLength(0);
    } finally {
      resume();
      grant.mockRestore();
    }
  });

  it('cleans lost management access and restores it on regrant without deleting content', async () => {
    const owner = await actor();
    const manager = await actor();
    const sql = getTestDb();
    const person = (await call(owner.token, 'POST', '/people', { display_name: 'Schedule' })).json().data;
    expect((await call(owner.token, 'POST', `/people/${person.id}/activate`, {
      username: 'managedorganizer', password: 'OrganizerPassword123!',
    })).statusCode).toBe(201);
    await sql`INSERT INTO person_shares (person_id, recipient_id, visibility) VALUES (${manager.id}, ${owner.id}, 'full')`;
    await call(owner.token, 'POST', `/people/${person.id}/managers`, { manager_id: manager.id });
    const calendar = (await call(owner.token, 'POST', '/calendars', { owner_id: person.id, name: 'Managed only' })).json().data;
    const event = (await call(owner.token, 'POST', '/events', {
      calendar_id: calendar.id, title: 'Private', start_at: '2026-11-01T10:00:00Z', end_at: '2026-11-01T11:00:00Z',
    })).json().data;
    const task = (await call(owner.token, 'POST', '/tasks', { calendar_id: calendar.id, title: 'Keep history' })).json().data;
    const foreignCalendar = (await sql`SELECT id FROM calendars WHERE personal_user_id = ${owner.id}`)[0];
    const foreignEvents: string[] = [];
    for (const source of ['attendee', 'organizer']) {
      const foreignEvent = (await call(owner.token, 'POST', '/events', {
        calendar_id: foreignCalendar.id, title: source, start_at: '2026-11-01T10:00:00Z', end_at: '2026-11-01T11:00:00Z',
      })).json().data;
      if (source === 'attendee') await sql`INSERT INTO event_attendees (event_id, user_id) VALUES (${foreignEvent.id}, ${person.id})`;
      else await sql`UPDATE events SET created_by = ${person.id} WHERE id = ${foreignEvent.id}`;
      expect((await call(manager.token, 'GET', `/events/${foreignEvent.id}`)).statusCode).toBe(200);
      await sql`INSERT INTO event_reminders (event_id, user_id, offset_min) VALUES (${foreignEvent.id}, ${manager.id}, 10)`;
      foreignEvents.push(foreignEvent.id);
    }
    expect((await call(manager.token, 'GET', `/events/${event.id}`)).statusCode).toBe(200);
    await sql`UPDATE users SET default_event_calendar_id = ${calendar.id}, default_task_calendar_id = ${calendar.id}, default_memo_calendar_id = ${calendar.id} WHERE id = ${manager.id}`;
    await sql`INSERT INTO event_reminders (event_id, user_id, offset_min) VALUES (${event.id}, ${manager.id}, 10)`;
    await sql`INSERT INTO notifications (user_id, reference_type, reference_id, type, channel, trigger_at) VALUES
      (${manager.id}, 'event', ${event.id}, 'reminder', 'browser', now()),
      (${manager.id}, 'calendar', ${calendar.id}, 'reminder', 'browser', now()),
      (${manager.id}, 'task', ${task.id}, 'reminder', 'browser', now())`;
    const broadcast = jest.spyOn(sse, 'broadcastToUser');
    try {
      expect((await call(owner.token, 'DELETE', `/people/${person.id}/managers/${manager.id}`)).statusCode).toBe(200);
      for (const user of [owner, manager]) expect(broadcast).toHaveBeenCalledWith(user.id, { type: 'membership_changed', payload: {} });
    } finally { broadcast.mockRestore(); }
    expect((await call(manager.token, 'GET', `/events/${event.id}`)).statusCode).toBe(404);
    expect((await call(manager.token, 'GET', `/tasks/${task.id}`)).statusCode).toBe(403);
    for (const eventId of foreignEvents) expect((await call(manager.token, 'GET', `/events/${eventId}`)).statusCode).toBe(404);
    expect(await sql`SELECT calendar_id FROM calendar_access_revocations WHERE user_id = ${manager.id} AND calendar_id = ${foreignCalendar.id}`).toHaveLength(0);
    expect((await call(manager.token, 'PATCH', `/events/${event.id}`, { version: event.version, title: 'Denied' })).statusCode).not.toBe(200);
    expect(await sql`SELECT id FROM event_reminders WHERE user_id = ${manager.id}`).toHaveLength(0);
    expect(await sql<{ type: string }[]>`SELECT type FROM notifications WHERE user_id = ${manager.id}`)
      .toEqual(Array(3).fill(expect.objectContaining({ type: 'event_unavailable' })));
    expect(await sql`SELECT calendar_id FROM calendar_access_revocations WHERE user_id = ${manager.id} AND calendar_id = ${calendar.id}`).toHaveLength(1);
    const personal = (await sql`SELECT id FROM calendars WHERE personal_user_id = ${manager.id}`)[0];
    expect((await call(manager.token, 'GET', '/users/me')).json().data).toEqual(expect.objectContaining({
      default_event_calendar_id: personal.id, default_task_calendar_id: personal.id, default_memo_calendar_id: personal.id,
    }));
    expect((await call(manager.token, 'GET', '/sync/changes?updated_after=1970-01-01T00:00:00.000Z&event_snapshot=true')).json().data.events).not.toEqual(expect.arrayContaining([expect.objectContaining({ id: event.id })]));
    expect((await call(owner.token, 'POST', `/people/${person.id}/managers`, { manager_id: manager.id })).statusCode).toBe(200);
    expect((await call(manager.token, 'GET', `/events/${event.id}`)).json().data.can_edit).toBe(true);
    expect((await call(manager.token, 'GET', `/tasks/${task.id}`)).statusCode).toBe(200);
    for (const eventId of foreignEvents) expect((await call(manager.token, 'GET', `/events/${eventId}`)).statusCode).toBe(200);
    expect(await sql`SELECT calendar_id FROM calendar_access_revocations WHERE user_id = ${manager.id} AND calendar_id = ${calendar.id}`).toHaveLength(0);
    expect((await sql`SELECT deleted_at FROM events WHERE id = ${event.id}`)[0].deleted_at).toBeNull();
  });

  it('retains independent calendar, profile share, group and event-specific access on revocation', async () => {
    const owner = await actor();
    const manager = await actor();
    const sql = getTestDb();
    for (const source of ['calendar', 'share', 'busy_share', 'group', 'permission', 'editor', 'attendance', 'managed_attendance']) {
      const person = (await call(owner.token, 'POST', '/people', { display_name: source })).json().data;
      await sql`INSERT INTO person_managers (person_id, manager_id) VALUES (${person.id}, ${manager.id})`;
      const group = (await call(owner.token, 'POST', '/groups', { name: source })).json().data;
      const calendar = (await call(owner.token, 'POST', '/calendars', source === 'group' || source === 'managed_attendance'
        ? { group_id: group.id, name: source } : { owner_id: person.id, name: source })).json().data;
      const event = (await call(owner.token, 'POST', '/events', {
        calendar_id: calendar.id, title: source, start_at: '2026-11-01T10:00:00Z', end_at: '2026-11-01T11:00:00Z',
      })).json().data;
      if (source === 'group' || source === 'managed_attendance') await sql`INSERT INTO event_attendees (event_id, user_id) VALUES (${event.id}, ${person.id})`;
      if (source === 'calendar') await sql`INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at) VALUES (${calendar.id}, ${manager.id}, 'member', now())`;
      if (source === 'share' || source === 'busy_share') await sql`INSERT INTO person_shares (person_id, recipient_id, visibility) VALUES (${person.id}, ${manager.id}, ${source === 'busy_share' ? 'busy' : 'full'})`;
      if (source === 'group') await sql`INSERT INTO group_members (group_id, person_id, role, accepted_at) VALUES (${group.id}, ${manager.id}, 'member', now())`;
      if (source === 'permission') await sql`INSERT INTO event_permissions (event_id, person_id, visibility) VALUES (${event.id}, ${manager.id}, 'full')`;
      if (source === 'editor') await sql`INSERT INTO event_permissions (event_id, person_id, can_edit) VALUES (${event.id}, ${manager.id}, TRUE)`;
      if (source === 'attendance') await sql`INSERT INTO event_attendees (event_id, user_id) VALUES (${event.id}, ${manager.id})`;
      if (source === 'managed_attendance') {
        const other = (await call(owner.token, 'POST', '/people', { display_name: 'Other managed attendee' })).json().data;
        await sql`INSERT INTO person_managers (person_id, manager_id) VALUES (${other.id}, ${manager.id})`;
        await sql`INSERT INTO event_attendees (event_id, user_id) VALUES (${event.id}, ${other.id})`;
      }
      await sql`INSERT INTO event_reminders (event_id, user_id, offset_min) VALUES (${event.id}, ${manager.id}, 10)`;
      await sql`INSERT INTO notifications (user_id, reference_type, reference_id, type, channel, trigger_at)
        VALUES (${manager.id}, 'event', ${event.id}, 'reminder', 'browser', now())`;
      const notificationsBefore = await sql<{ id: string }[]>`
        SELECT id FROM notifications WHERE user_id = ${manager.id} AND reference_id = ${event.id}
        ORDER BY id`;
      if (source === 'calendar' || source === 'group') await sql`UPDATE users SET default_task_calendar_id = ${calendar.id} WHERE id = ${manager.id}`;
      expect((await call(owner.token, 'DELETE', `/people/${person.id}/managers/${manager.id}`)).statusCode).toBe(200);
      const retained = await call(manager.token, 'GET', `/events/${event.id}`);
      expect(retained.statusCode).toBe(200);
      expect(retained.json().data.visibility).toBe(source === 'busy_share' ? 'busy' : source === 'attendance' || source === 'managed_attendance' ? 'title' : 'full');
      expect(retained.json().data.can_edit).toBe(source === 'calendar' || source === 'group' || source === 'editor');
      expect(await sql`SELECT calendar_id FROM calendar_access_revocations WHERE user_id = ${manager.id} AND calendar_id = ${calendar.id}`).toHaveLength(0);
      if (source === 'calendar' || source === 'group') expect((await call(manager.token, 'GET', '/users/me')).json().data.default_task_calendar_id).toBe(calendar.id);
      if (source !== 'attendance' && source !== 'busy_share') {
        expect(await sql`SELECT id FROM event_reminders WHERE user_id = ${manager.id} AND event_id = ${event.id}`).toHaveLength(1);
        expect(await sql`SELECT id FROM notifications
          WHERE user_id = ${manager.id} AND reference_id = ${event.id} ORDER BY id`)
          .toEqual(notificationsBefore);
      } else {
        expect(await sql`SELECT id FROM event_reminders WHERE user_id = ${manager.id} AND event_id = ${event.id}`).toHaveLength(0);
        expect(await sql`SELECT id FROM notifications WHERE user_id = ${manager.id} AND reference_id = ${event.id}`).toHaveLength(0);
      }
    }
  });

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
    expect(await sql<{ type: string }[]>`SELECT type FROM notifications WHERE reference_id = ${event.id}`)
      .toEqual(Array(3).fill(expect.objectContaining({ type: 'event_unavailable' })));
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