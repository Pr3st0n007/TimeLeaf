import { describe, it, expect, beforeAll, afterAll, beforeEach } from '@jest/globals';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';
import { loginAndGetToken } from '../helpers/auth.js';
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

describe('Calendars', () => {
  it('creates and lists calendars', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);

    const create = await app.inject({
      method: 'POST', url: '/api/v1/calendars',
      headers: { authorization: `Bearer ${token}` },
      payload: { name: 'My Calendar', color: '#FF000080' },
    });
    expect(create.statusCode).toBe(201);
    expect(create.json().data.color).toBe('#FF000080');

    const list = await app.inject({
      method: 'GET', url: '/api/v1/calendars',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(list.statusCode).toBe(200);
    const body = JSON.parse(list.body);
    expect(body.data.length).toBeGreaterThan(0);
  });

  it('returns the original calendar when a create is retried with the same client_request_id', async () => {
    const user = await createTestUser();
    const other = await createTestUser();
    const headers = { authorization: `Bearer ${await loginAndGetToken(app, user.username, user.password)}` };
    const otherHeaders = { authorization: `Bearer ${await loginAndGetToken(app, other.username, other.password)}` };
    const payload = { client_request_id: '5b0f5f0e-6f0c-4c58-9a3b-2f3d6f1d8a11', name: 'Offline calendar' };

    const first = await app.inject({ method: 'POST', url: '/api/v1/calendars', headers, payload });
    const retry = await app.inject({ method: 'POST', url: '/api/v1/calendars', headers, payload });
    const foreign = await app.inject({ method: 'POST', url: '/api/v1/calendars', headers: otherHeaders, payload });

    expect(first.statusCode).toBe(201);
    expect(retry.statusCode).toBe(201);
    expect(retry.json().data.id).toBe(first.json().data.id);
    // The key is scoped to its user: another account gets its own calendar.
    expect(foreign.statusCode).toBe(201);
    expect(foreign.json().data.id).not.toBe(first.json().data.id);

    const list = await app.inject({ method: 'GET', url: '/api/v1/calendars', headers });
    expect(list.json().data.filter((c: { name: string }) => c.name === 'Offline calendar')).toHaveLength(1);
  });

  it('defaults group invitations to Reader and grants event writes only after Editor promotion', async () => {
    const admin = await createTestUser({ username: 'group_admin' });
    const reader = await createTestUser({ username: 'group_reader' });
    const adminToken = await loginAndGetToken(app, admin.username, admin.password);
    const readerToken = await loginAndGetToken(app, reader.username, reader.password);
    const adminHeaders = { authorization: `Bearer ${adminToken}` };
    const readerHeaders = { authorization: `Bearer ${readerToken}` };

    const group = await app.inject({ method: 'POST', url: '/api/v1/groups', headers: adminHeaders, payload: { name: 'Calendar roles' } });
    const groupId = group.json().data.id as string;
    const calendar = await app.inject({
      method: 'POST', url: '/api/v1/calendars', headers: adminHeaders,
      payload: { group_id: groupId, name: 'Role test', default_event_assignment: 'none', default_task_assignment: 'none' },
    });
    const calendarId = calendar.json().data.id as string;
    const invite = await app.inject({ method: 'POST', url: `/api/v1/groups/${groupId}/members`, headers: adminHeaders, payload: { username: reader.username } });
    expect(invite.statusCode).toBe(201);
    expect(invite.json().data.calendar_role).toBe('reader');

    const accepted = await app.inject({ method: 'PATCH', url: `/api/v1/groups/${groupId}/invitation`, headers: readerHeaders, payload: { accept: true } });
    expect(accepted.statusCode).toBe(200);
    const readerCalendars = await app.inject({ method: 'GET', url: '/api/v1/calendars', headers: readerHeaders });
    expect(readerCalendars.json().data.find((item: { id: string }) => item.id === calendarId).role).toBe('reader');

    const eventPayload = { calendar_id: calendarId, title: 'Role gated event', start_at: '2026-01-01T10:00:00Z', end_at: '2026-01-01T11:00:00Z' };
    const deniedCreate = await app.inject({ method: 'POST', url: '/api/v1/events', headers: readerHeaders, payload: eventPayload });
    expect(deniedCreate.statusCode).toBe(403);

    const promoted = await app.inject({
      method: 'PATCH', url: `/api/v1/groups/${groupId}/members/${invite.json().data.id}`,
      headers: adminHeaders, payload: { calendar_role: 'editor' },
    });
    expect(promoted.statusCode).toBe(200);
    const editorCalendars = await app.inject({ method: 'GET', url: '/api/v1/calendars', headers: readerHeaders });
    expect(editorCalendars.json().data.find((item: { id: string }) => item.id === calendarId).role).toBe('member');

    const allowedCreate = await app.inject({ method: 'POST', url: '/api/v1/events', headers: readerHeaders, payload: eventPayload });
    expect(allowedCreate.statusCode).toBe(201);
  });

  it('stores independent default attendee and assignee modes for group calendars', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: `Bearer ${token}` };
    const groupResponse = await app.inject({
      method: 'POST', url: '/api/v1/groups', headers, payload: { name: 'Family' },
    });
    const groupId = groupResponse.json().data.id as string;

    const created = await app.inject({
      method: 'POST', url: '/api/v1/calendars', headers,
      payload: { group_id: groupId, name: 'Family calendar' },
    });
    expect(created.statusCode).toBe(201);
    expect(created.json().data).toMatchObject({
      default_event_assignment: 'all',
      default_task_assignment: 'all',
    });

    const updated = await app.inject({
      method: 'PATCH', url: `/api/v1/calendars/${created.json().data.id}`, headers,
      payload: { default_event_assignment: 'none', default_task_assignment: 'creator' },
    });
    expect(updated.statusCode).toBe(200);
    expect(updated.json().data).toMatchObject({
      default_event_assignment: 'none',
      default_task_assignment: 'creator',
    });
  });

  it.each(['creator', 'all', 'none'])('applies the saved %s default as individual people', async (mode) => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: `Bearer ${token}` };
    const group = await app.inject({
      method: 'POST', url: '/api/v1/groups', headers, payload: { name: 'Defaults' },
    });
    const managed = await app.inject({ method: 'POST', url: '/api/v1/people', headers, payload: { display_name: 'Managed member' } });
    const managedId = managed.json().data.id as string;
    const accepted = await app.inject({ method: 'POST', url: `/api/v1/groups/${group.json().data.id}/members`, headers, payload: { person_id: managedId } });
    expect(accepted.statusCode).toBe(201);
    const pending = await createTestUser();
    const invited = await app.inject({ method: 'POST', url: `/api/v1/groups/${group.json().data.id}/members`, headers, payload: { username: pending.username } });
    expect(invited.statusCode).toBe(201);
    const calendar = await app.inject({
      method: 'POST', url: '/api/v1/calendars', headers,
      payload: { group_id: group.json().data.id, name: 'Defaults', default_event_assignment: mode, default_task_assignment: mode },
    });
    expect(calendar.statusCode).toBe(201);
    const calendarId = calendar.json().data.id;
    const expectedIds = mode === 'none' ? [] : mode === 'all' ? [user.id, managedId] : [user.id];
    const task = await app.inject({
      method: 'POST', url: '/api/v1/tasks', headers,
      payload: { calendar_id: calendarId, title: 'Default task' },
    });
    expect(task.statusCode).toBe(201);
    expect(task.json().data.assignee_group_id).toBeNull();
    expect(task.json().data.assignee_ids.sort()).toEqual([...expectedIds].sort());
    const event = await app.inject({
      method: 'POST', url: '/api/v1/events', headers,
      payload: { calendar_id: calendarId, title: 'Default event', start_at: '2026-11-01T10:00:00Z', end_at: '2026-11-01T11:00:00Z' },
    });
    expect(event.statusCode).toBe(201);
    expect(event.json().data.attendee_group_id).toBeNull();
    const attendees = await app.inject({ method: 'GET', url: `/api/v1/events/${event.json().data.id}/attendees`, headers });
    expect(attendees.statusCode).toBe(200);
    expect(attendees.json().data.map((person: { user_id: string }) => person.user_id).sort()).toEqual([...expectedIds].sort());
    const unassigned = await app.inject({
      method: 'POST', url: '/api/v1/tasks', headers,
      payload: { calendar_id: calendarId, title: 'Explicitly empty', assignee_ids: [] },
    });
    expect(unassigned.json().data.assignee_ids).toEqual([]);
  });

  it('does not assign a manager outside the calendar when the default is creator', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: `Bearer ${token}` };
    const person = await app.inject({ method: 'POST', url: '/api/v1/people', headers, payload: { display_name: 'Managed owner' } });
    const calendar = await app.inject({ method: 'POST', url: '/api/v1/calendars', headers,
      payload: { owner_id: person.json().data.id, name: 'Managed calendar', default_event_assignment: 'creator', default_task_assignment: 'creator' } });
    expect(calendar.statusCode).toBe(201);
    const calendarId = calendar.json().data.id;
    const task = await app.inject({ method: 'POST', url: '/api/v1/tasks', headers, payload: { calendar_id: calendarId, title: 'Managed task' } });
    expect(task.statusCode).toBe(201);
    expect(task.json().data.assignee_ids).toEqual([]);
    const event = await app.inject({ method: 'POST', url: '/api/v1/events', headers,
      payload: { calendar_id: calendarId, title: 'Managed event', start_at: '2026-11-01T10:00:00Z', end_at: '2026-11-01T11:00:00Z' } });
    expect(event.statusCode).toBe(201);
    const attendees = await app.inject({ method: 'GET', url: `/api/v1/events/${event.json().data.id}/attendees`, headers });
    expect(attendees.json().data).toEqual([]);
  });

  it('validates task assignees against the destination calendar on moves', async () => {
    const user = await createTestUser();
    const outsider = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: `Bearer ${token}` };
    const source = await app.inject({ method: 'POST', url: '/api/v1/calendars', headers, payload: { name: 'Source' } });
    const target = await app.inject({ method: 'POST', url: '/api/v1/calendars', headers, payload: { name: 'Target' } });
    await getTestDb()`INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at)
      VALUES (${source.json().data.id}, ${outsider.id}, 'member', now())`;
    const created = await app.inject({ method: 'POST', url: '/api/v1/tasks', headers,
      payload: { calendar_id: source.json().data.id, title: 'Move me', assignee_ids: [outsider.id] } });
    expect(created.statusCode).toBe(201);
    const url = `/api/v1/tasks/${created.json().data.id}`;
    await getTestDb()`DELETE FROM calendar_members WHERE calendar_id = ${source.json().data.id} AND user_id = ${outsider.id}`;
    const stale = await app.inject({ method: 'PATCH', url, headers, payload: { title: 'Cannot retain a departed member', version: 1 } });
    expect(stale.statusCode).toBe(403);
    const rejected = await app.inject({ method: 'PATCH', url, headers,
      payload: { calendar_id: target.json().data.id, version: 1 } });
    expect(rejected.statusCode).toBe(403);
    const moved = await app.inject({ method: 'PATCH', url, headers,
      payload: { calendar_id: target.json().data.id, assignee_ids: [user.id], version: 1 } });
    expect(moved.statusCode).toBe(200);
    expect(moved.json().data).toMatchObject({ calendar_id: target.json().data.id, assignee_ids: [user.id] });
  });

  it('includes calendar creates and deletions in sync changes', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const since = new Date(Date.now() - 60_000).toISOString();

    const create = await app.inject({
      method: 'POST',
      url: '/api/v1/calendars',
      headers: { authorization: `Bearer ${token}` },
      payload: { name: 'Synced Calendar', color: '#008800' },
    });
    expect(create.statusCode).toBe(201);
    const createdBody = JSON.parse(create.body);
    const calendarId = createdBody.data.id as string;

    const createdChanges = await app.inject({
      method: 'GET',
      url: `/api/v1/sync/changes?updated_after=${encodeURIComponent(since)}`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(createdChanges.statusCode).toBe(200);
    const createdChangesBody = JSON.parse(createdChanges.body);
    expect(createdChangesBody.data.calendars).toEqual(
      expect.arrayContaining([
        expect.objectContaining({ id: calendarId, deleted_at: null }),
      ]),
    );

    const remove = await app.inject({
      method: 'DELETE',
      url: `/api/v1/calendars/${calendarId}`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(remove.statusCode).toBe(200);

    const deletedChanges = await app.inject({
      method: 'GET',
      url: `/api/v1/sync/changes?updated_after=${encodeURIComponent(since)}`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(deletedChanges.statusCode).toBe(200);
    const deletedChangesBody = JSON.parse(deletedChanges.body);
    expect(deletedChangesBody.data.calendars).toEqual(
      expect.arrayContaining([
        expect.objectContaining({ id: calendarId, deleted_at: expect.any(String) }),
      ]),
    );
  });
});
