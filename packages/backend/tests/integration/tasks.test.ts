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

describe('Tasks', () => {
  it('creates and lists tasks', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);

    const create = await app.inject({
      method: 'POST', url: '/api/v1/tasks',
      headers: { authorization: `Bearer ${token}` },
      payload: { title: 'Fix bug', priority: 'high' },
    });
    expect(create.statusCode).toBe(201);
    const profile = await app.inject({
      method: 'GET', url: '/api/v1/users/me',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(create.json().data.calendar_id).toBe(profile.json().data.default_task_calendar_id);

    const list = await app.inject({
      method: 'GET', url: '/api/v1/tasks',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(list.statusCode).toBe(200);
    const body = JSON.parse(list.body);
    expect(body.data.length).toBeGreaterThan(0);
  });

  it('assigns tasks to multiple accepted calendar members', async () => {
    const owner = await createTestUser();
    const member = await createTestUser();
    const outsider = await createTestUser();
    const token = await loginAndGetToken(app, owner.username, owner.password);
    const headers = { authorization: `Bearer ${token}` };
    const group = await getTestDb()`
      INSERT INTO groups (name, created_by) VALUES ('Task invitees', ${owner.id}) RETURNING id
    `;
    await getTestDb()`
      INSERT INTO group_members (group_id, person_id, role, accepted_at)
      VALUES
        (${group[0].id}, ${owner.id}, 'admin', now()),
        (${group[0].id}, ${member.id}, 'member', now())
    `;
    const person = (await app.inject({
      method: 'POST', url: '/api/v1/people', headers,
      payload: { display_name: 'Managed task person' },
    })).json().data;
    expect(person.user_id).toBeNull();
    await getTestDb()`
      INSERT INTO group_members (group_id, person_id, role, accepted_at)
      VALUES (${group[0].id}, ${person.id}, 'member', now())
    `;
    const calendar = await getTestDb()`
      INSERT INTO calendars (group_id, name, color)
      VALUES (${group[0].id}, 'Task invitees', '#2E6F40') RETURNING id
    `;
    const calendarId = calendar[0].id as string;
    await getTestDb()`
      INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at)
      VALUES (${calendarId}, ${member.id}, 'member', now())
    `;

    const created = await app.inject({
      method: 'POST',
      url: '/api/v1/tasks',
      headers,
      payload: {
        calendar_id: calendarId,
        title: 'Shared task',
        assignee_ids: [owner.id, member.id, person.id],
      },
    });
    expect(created.statusCode).toBe(201);
    expect(created.json().data.assigned_to).toBe(owner.id);
    expect(created.json().data.assignee_ids.sort()).toEqual([owner.id, member.id, person.id].sort());

    const sync = await app.inject({
      method: 'GET',
      url: '/api/v1/sync/changes?updated_after=1970-01-01T00:00:00.000Z',
      headers,
    });
    expect(sync.statusCode).toBe(200);
    expect(sync.json().data.tasks).toEqual(expect.arrayContaining([
      expect.objectContaining({ id: created.json().data.id, assignee_ids: expect.arrayContaining([person.id]) }),
    ]));

    const filtered = await app.inject({
      method: 'GET',
      url: `/api/v1/tasks?assignee=${member.id}`,
      headers,
    });
    expect(filtered.json().data.map((task: { id: string }) => task.id)).toContain(created.json().data.id);

    const updated = await app.inject({
      method: 'PATCH',
      url: `/api/v1/tasks/${created.json().data.id}`,
      headers,
      payload: {
        assignee_ids: [member.id, person.id],
        version: created.json().data.version,
      },
    });
    expect(updated.statusCode).toBe(200);
    expect(updated.json().data.assignee_ids).toEqual([member.id, person.id]);
    expect(updated.json().data.assigned_to).toBe(member.id);

    const rejected = await app.inject({
      method: 'POST',
      url: '/api/v1/tasks',
      headers,
      payload: { calendar_id: calendarId, title: 'Invalid assignee', assignee_ids: [outsider.id] },
    });
    expect(rejected.statusCode).toBe(403);

  });

  it('applies group defaults dynamically to existing events and tasks', async () => {
    const owner = await createTestUser();
    const member = await createTestUser();
    const ownerToken = await loginAndGetToken(app, owner.username, owner.password);
    const memberToken = await loginAndGetToken(app, member.username, member.password);
    const ownerHeaders = { authorization: `Bearer ${ownerToken}` };
    const memberHeaders = { authorization: `Bearer ${memberToken}` };
    const groupResponse = await app.inject({
      method: 'POST', url: '/api/v1/groups', headers: ownerHeaders,
      payload: { name: 'Dynamic family' },
    });
    const groupId = groupResponse.json().data.id as string;
    const calendar = await app.inject({
      method: 'POST', url: '/api/v1/calendars', headers: ownerHeaders,
      payload: { group_id: groupId, name: 'Dynamic family calendar' },
    });
    const calendarId = calendar.json().data.id as string;

    const event = await app.inject({
      method: 'POST', url: '/api/v1/events', headers: ownerHeaders,
      payload: {
        calendar_id: calendarId,
        title: 'Family event',
        start_at: '2026-10-20T10:00:00Z',
        end_at: '2026-10-20T11:00:00Z',
      },
    });
    expect(event.statusCode).toBe(201);
    expect(event.json().data.attendee_group_id).toBe(groupId);

    const task = await app.inject({
      method: 'POST', url: '/api/v1/tasks', headers: ownerHeaders,
      payload: { calendar_id: calendarId, title: 'Family task' },
    });
    expect(task.statusCode).toBe(201);
    expect(task.json().data.assignee_group_id).toBe(groupId);

    const invitation = await app.inject({
      method: 'POST', url: `/api/v1/groups/${groupId}/members`, headers: ownerHeaders,
      payload: { username: member.username, role: 'member' },
    });
    expect(invitation.statusCode).toBe(201);
    const joined = await app.inject({
      method: 'PATCH', url: `/api/v1/groups/${groupId}/invitation`, headers: memberHeaders,
      payload: { accept: true },
    });
    expect(joined.statusCode).toBe(200);

    const attendees = await app.inject({
      method: 'GET', url: `/api/v1/events/${event.json().data.id}/attendees`, headers: ownerHeaders,
    });
    expect(attendees.json().data).toEqual(expect.arrayContaining([
      expect.objectContaining({ user_id: member.id, response_status: 'pending' }),
    ]));
    const listedTasks = await app.inject({ method: 'GET', url: '/api/v1/tasks', headers: ownerHeaders });
    expect(listedTasks.json().data).toEqual(expect.arrayContaining([
      expect.objectContaining({ id: task.json().data.id, assignee_ids: expect.arrayContaining([member.id]) }),
    ]));

    const groupMembers = await app.inject({
      method: 'GET', url: `/api/v1/groups/${groupId}/members`, headers: ownerHeaders,
    });
    const memberRow = groupMembers.json().data.find((item: { person_id: string }) => item.person_id === member.id);
    const removed = await app.inject({
      method: 'DELETE', url: `/api/v1/groups/${groupId}/members/${memberRow.id}`, headers: ownerHeaders,
    });
    expect(removed.statusCode).toBe(200);
    const remainingAttendees = await app.inject({
      method: 'GET', url: `/api/v1/events/${event.json().data.id}/attendees`, headers: ownerHeaders,
    });
    expect(remainingAttendees.json().data).not.toEqual(expect.arrayContaining([
      expect.objectContaining({ user_id: member.id }),
    ]));
    const remainingTasks = await app.inject({ method: 'GET', url: '/api/v1/tasks', headers: ownerHeaders });
    expect(remainingTasks.json().data.find((item: { id: string }) => item.id === task.json().data.id).assignee_ids)
      .not.toContain(member.id);
  });

  it('completes an overdue recurrence once and keeps the next task open', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: `Bearer ${token}` };
    const created = await app.inject({
      method: 'POST', url: '/api/v1/tasks', headers,
      payload: { title: 'Daily routine', due_date: '2020-01-01', due_time: '09:30', recurrence_rule: 'FREQ=DAILY' },
    });
    expect(created.statusCode).toBe(201);
    const original = created.json().data;
    const subtask = await app.inject({
      method: 'POST', url: `/api/v1/tasks/${original.id}/subtasks`, headers,
      payload: { title: 'First step' },
    });
    expect(subtask.statusCode).toBe(201);
    await app.inject({
      method: 'PATCH', url: `/api/v1/tasks/${original.id}/subtasks/${subtask.json().data.id}`, headers,
      payload: { is_done: true },
    });
    const completed = await app.inject({
      method: 'PATCH', url: `/api/v1/tasks/${original.id}`, headers,
      payload: { status: 'done', version: original.version, scope: 'this', occurrence_due_date: original.due_date },
    });
    expect(completed.statusCode).toBe(200);
    expect(completed.json().data).toMatchObject({ id: original.id, status: 'done', due_date: original.due_date, recurrence_rule: null });
    const tasks = (await app.inject({ method: 'GET', url: '/api/v1/tasks', headers })).json().data;
    expect(tasks).toHaveLength(2);
    const next = tasks.find((task: { status: string }) => task.status === 'open');
    const tomorrow = new Date();
    tomorrow.setUTCDate(tomorrow.getUTCDate() + 1);
    expect(next).toMatchObject({ title: 'Daily routine', due_time: original.due_time });
    expect(new Date(next.due_date).toISOString().slice(0, 10)).toBe(tomorrow.toISOString().slice(0, 10));
    expect(next.recurrence_rule).toContain('DTSTART:20200101T000000Z');
    expect(completed.json().data.next_task.id).toBe(next.id);
    const steps = await app.inject({ method: 'GET', url: `/api/v1/tasks/${next.id}/subtasks`, headers });
    expect(steps.json().data).toMatchObject([{ title: 'First step', is_done: false }]);
    const oldRange = await app.inject({
      method: 'GET', url: '/api/v1/tasks?status=open&due_from=2020-01-01&due_to=2020-01-07', headers,
    });
    expect(oldRange.json().data).toHaveLength(0);

    const retry = await app.inject({
      method: 'PATCH', url: `/api/v1/tasks/${original.id}`, headers,
      payload: { status: 'done', version: original.version },
    });
    expect(retry.statusCode).toBe(409);
    expect((await app.inject({ method: 'GET', url: '/api/v1/tasks', headers })).json().data).toHaveLength(2);
  });

  it('does not create another task after the last occurrence', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: `Bearer ${token}` };
    const created = await app.inject({
      method: 'POST', url: '/api/v1/tasks', headers,
      payload: { title: 'Once', due_date: '2020-01-01', recurrence_rule: 'FREQ=DAILY;COUNT=1' },
    });
    const task = created.json().data;
    const completed = await app.inject({
      method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { status: 'done', version: task.version },
    });
    expect(completed.statusCode).toBe(200);
    const tasks = (await app.inject({ method: 'GET', url: '/api/v1/tasks', headers })).json().data;
    expect(tasks).toHaveLength(1);
    expect(tasks[0].status).toBe('done');
  });

  it("enforces versions for scoped recurring edits and reparents future overrides on split", async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const created = await app.inject({
      method: "POST",
      url: "/api/v1/tasks",
      headers: { authorization: ["Bearer", token].join(" ") },
      payload: {
        title: "Recurring task",
        due_date: "2026-09-01",
        recurrence_rule: "FREQ=DAILY",
      },
    });
    expect(created.statusCode).toBe(201);
    const master = JSON.parse(created.body).data;

    const override = await app.inject({
      method: "PATCH",
      url: `/api/v1/tasks/${master.id}`,
      headers: { authorization: ["Bearer", token].join(" ") },
      payload: {
        title: "Future override",
        scope: "this",
        occurrence_due_date: "2026-09-04",
        version: master.version,
      },
    });
    expect(override.statusCode).toBe(200);
    const overrideTask = JSON.parse(override.body).data;

    const stale = await app.inject({
      method: "PATCH",
      url: `/api/v1/tasks/${master.id}`,
      headers: { authorization: ["Bearer", token].join(" ") },
      payload: {
        title: "Stale scoped edit",
        scope: "this",
        occurrence_due_date: "2026-09-05",
        version: master.version,
      },
    });
    expect(stale.statusCode).toBe(409);

    const refreshed = await app.inject({
      method: "GET",
      url: `/api/v1/tasks/${master.id}`,
      headers: { authorization: ["Bearer", token].join(" ") },
    });
    const freshMaster = JSON.parse(refreshed.body).data;
    const split = await app.inject({
      method: "PATCH",
      url: `/api/v1/tasks/${master.id}`,
      headers: { authorization: ["Bearer", token].join(" ") },
      payload: {
        scope: "this_and_future",
        occurrence_due_date: "2026-09-03",
        version: freshMaster.version,
      },
    });
    expect(split.statusCode).toBe(200);
    const newMaster = JSON.parse(split.body).data;

    const rows = await getTestDb()<{ parent_task_id: string }[]>`
      SELECT parent_task_id FROM tasks WHERE id = ${overrideTask.id}
    `;
    expect(rows[0].parent_task_id).toBe(newMaster.id);
  });

});
