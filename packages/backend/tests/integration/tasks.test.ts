import { readFileSync } from 'node:fs';
import { describe, it, expect, beforeAll, afterAll, beforeEach } from '@jest/globals';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';
import { loginAndGetToken } from '../helpers/auth.js';
import type { FastifyInstance } from 'fastify';
import * as taskRepo from '../../src/tasks/tasks.repo.js';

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

  it('returns the original task when an idempotent create request is retried', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: 'Bearer ' + token };
    const requestId = '95e8a649-5cf2-4c0f-b8eb-894cc4a49a0e';
    const payload = {
      client_request_id: requestId,
      title: 'Retry-safe task',
      description: 'Original request',
    };

    const first = await app.inject({ method: 'POST', url: '/api/v1/tasks', headers, payload });
    const retry = await app.inject({
      method: 'POST',
      url: '/api/v1/tasks',
      headers,
      payload: { ...payload, title: 'Retry with stale request body' },
    });

    expect(first.statusCode).toBe(201);
    expect(retry.statusCode).toBe(201);
    expect(retry.json().data.id).toBe(first.json().data.id);
    expect(retry.json().data.title).toBe('Retry-safe task');
    const tasks = await app.inject({ method: 'GET', url: '/api/v1/tasks', headers });
    expect(tasks.json().data.filter((task: { id: string }) => task.id === first.json().data.id)).toHaveLength(1);

    const deleted = await app.inject({
      method: 'DELETE',
      url: `/api/v1/tasks/${first.json().data.id}`,
      headers,
    });
    expect(deleted.statusCode).toBe(200);
    const retryAfterDelete = await app.inject({ method: 'POST', url: '/api/v1/tasks', headers, payload });
    expect(retryAfterDelete.statusCode).toBe(201);
    expect(retryAfterDelete.json().data.id).toBe(first.json().data.id);
    expect(retryAfterDelete.json().data.deleted_at).not.toBeNull();
    const staleUpdate = await app.inject({
      method: 'PATCH',
      url: `/api/v1/tasks/${first.json().data.id}`,
      headers,
      payload: { version: first.json().data.version, title: 'Concurrent edit' },
    });
    expect(staleUpdate.statusCode).toBe(409);
    expect(staleUpdate.json().error.details.current_server_state.deleted).toBe(true);
    const activeTasks = await app.inject({ method: 'GET', url: '/api/v1/tasks', headers });
    expect(activeTasks.json().data.some((task: { id: string }) => task.id === first.json().data.id)).toBe(false);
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

  it('snapshots group defaults without adding later group members', async () => {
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
    expect(event.json().data.attendee_group_id).toBeNull();

    const task = await app.inject({
      method: 'POST', url: '/api/v1/tasks', headers: ownerHeaders,
      payload: { calendar_id: calendarId, title: 'Family task' },
    });
    expect(task.statusCode).toBe(201);
    expect(task.json().data.assignee_group_id).toBeNull();
    expect(task.json().data.assignee_ids).toEqual([owner.id]);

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
    expect(attendees.json().data.map((person: { user_id: string }) => person.user_id)).toEqual([owner.id]);
    const listedTasks = await app.inject({ method: 'GET', url: '/api/v1/tasks', headers: ownerHeaders });
    expect(listedTasks.json().data).toEqual(expect.arrayContaining([
      expect.objectContaining({ id: task.json().data.id, assignee_ids: [owner.id] }),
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
    expect(next).toMatchObject({ title: 'Daily routine', due_time: original.due_time });
    expect(new Date(next.due_date).toISOString().slice(0, 10)).toBe('2020-01-02');
    expect(next.recurrence_rule).toContain('DTSTART:20200101T000000Z');
    expect(completed.json().data.next_task.id).toBe(next.id);
    const steps = await app.inject({ method: 'GET', url: `/api/v1/tasks/${next.id}/subtasks`, headers });
    expect(steps.json().data).toMatchObject([{ title: 'First step', is_done: false }]);
    const oldRange = await app.inject({
      method: 'GET', url: '/api/v1/tasks?status=open&due_from=2020-01-01&due_to=2020-01-07', headers,
    });
    expect(oldRange.json().data).toHaveLength(6);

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

  async function recurringFixture(rule = 'FREQ=DAILY;COUNT=8') {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: ['Bearer', token].join(' ') };
    const created = await app.inject({ method: 'POST', url: '/api/v1/tasks', headers,
      payload: { title: 'Anchored routine', due_date: '2020-01-01', recurrence_rule: rule } });
    expect(created.statusCode).toBe(201);
    return { headers, task: created.json().data };
  }

  it('persists series identity when PATCH enables recurrence and retains it through splits and completion', async () => {
    const { headers } = await recurringFixture();
    const created = (await app.inject({ method: 'POST', url: '/api/v1/tasks', headers,
      payload: { title: 'Initially ordinary', due_date: '2020-01-01' } })).json().data;
    const enabled = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${created.id}`, headers,
      payload: { version: created.version, recurrence_rule: 'FREQ=DAILY;COUNT=4' } });
    expect(enabled.statusCode).toBe(200);
    expect(enabled.json().data.recurrence_series_id).toBe(created.id);
    const sql = getTestDb();
    expect((await sql`SELECT recurrence_series_id FROM tasks WHERE id = ${created.id}`)[0].recurrence_series_id).toBe(created.id);
    const split = (await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${created.id}`, headers,
      payload: { version: enabled.json().data.version, scope: 'this_and_future',
        occurrence_due_date: '2020-01-03', title: 'Future branch' } })).json().data;
    expect(split).toMatchObject({ recurrence_series_id: created.id, can_complete: false });
    expect((await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${split.id}`, headers,
      payload: { version: split.version, status: 'done' } })).statusCode).toBe(400);
    const current = (await app.inject({ method: 'GET', url: `/api/v1/tasks/${created.id}`, headers })).json().data;
    const completed = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${created.id}`, headers,
      payload: { version: current.version, status: 'done' } });
    expect(completed.statusCode).toBe(200);
    expect(completed.json().data).toMatchObject({ recurrence_series_id: created.id, status: 'done',
      next_task: { recurrence_series_id: created.id, due_date: '2020-01-02', can_complete: true } });
    expect(completed.json().data.next_task.id).not.toBe(created.id);
    expect((await app.inject({ method: 'GET', url: `/api/v1/tasks/${split.id}`, headers })).json().data.can_complete).toBe(false);
  });

  it('persists internal occurrence identity in versioned repository updates without clearing omitted fields', async () => {
    const { task } = await recurringFixture();
    const updated = await taskRepo.updateTaskWithVersionCheck(task.id, task.version, {
      recurrence_series_id: task.id, occurrence_due_date: '2019-12-30',
    });
    expect(updated).toMatchObject({ recurrence_series_id: task.id, occurrence_due_date: '2019-12-30' });
    const renamed = await taskRepo.updateTaskWithVersionCheck(task.id, updated!.version, { title: 'Renamed' });
    expect(renamed).toMatchObject({ recurrence_series_id: task.id, occurrence_due_date: '2019-12-30' });
  });

  it('shows every future preview despite overdue work, with stable occurrence identity and earliest-only metadata', async () => {
    const { headers, task } = await recurringFixture('FREQ=DAILY');
    const future = await app.inject({ method: 'GET', url: '/api/v1/tasks?due_from=2030-01-01&due_to=2030-01-05', headers });
    expect(future.statusCode).toBe(200);
    expect(future.json().data).toHaveLength(5);
    expect(future.json().data.map((t: { occurrence_due_date: string }) => t.occurrence_due_date))
      .toEqual(['2030-01-01', '2030-01-02', '2030-01-03', '2030-01-04', '2030-01-05']);
    expect(future.json().data.every((t: { id: string; can_complete: boolean }) => t.id === task.id && !t.can_complete)).toBe(true);
    const current = await app.inject({ method: 'GET', url: `/api/v1/tasks/${task.id}`, headers });
    expect(current.json().data.can_complete).toBe(true);
    for (const scope of ['this', 'this_and_future', 'all']) {
      const attempt = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
        payload: { version: task.version, status: 'done', scope, occurrence_due_date: '2030-01-01' } });
      expect(attempt.statusCode).toBe(400);
    }
    const earliest = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: task.version, status: 'done', occurrence_due_date: '2020-01-01' } });
    expect(earliest.statusCode).toBe(200);
    expect(earliest.json().data.next_task).toMatchObject({ due_date: '2020-01-02', can_complete: true });
    const second = earliest.json().data.next_task;
    const next = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${second.id}`, headers,
      payload: { version: second.version, status: 'done' } });
    expect(next.json().data.next_task.due_date).toBe('2020-01-03');
  });

  it('allows early completion but rejects forged dates and schedule changes during completion', async () => {
    const { headers } = await recurringFixture();
    const task = (await app.inject({ method: 'POST', url: '/api/v1/tasks', headers,
      payload: { title: 'Future', due_date: '2090-01-01', recurrence_rule: 'FREQ=WEEKLY;COUNT=2' } })).json().data;
    for (const changes of [{ occurrence_due_date: '2090-01-02' }, { due_date: '2099-01-01' }, { recurrence_rule: null }]) {
      const response = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
        payload: { version: task.version, status: 'done', ...changes } });
      expect(response.statusCode).toBe(400);
    }
    const completed = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: task.version, status: 'done' } });
    expect(completed.statusCode).toBe(200);
    expect(completed.json().data.next_task.due_date).toBe('2090-01-08');
  });

  it('keeps moved overrides in schedule order and prevents an override from bypassing earlier work', async () => {
    const { headers, task } = await recurringFixture();
    const override = (await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: task.version, scope: 'this', occurrence_due_date: '2020-01-02', due_date: '2019-12-01', title: 'Moved' } })).json().data;
    expect(override).toMatchObject({ occurrence_due_date: '2020-01-02', can_complete: false });
    const denied = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${override.id}`, headers,
      payload: { version: override.version, status: 'done', scope: 'all' } });
    expect(denied.statusCode).toBe(400);
    const master = (await app.inject({ method: 'GET', url: `/api/v1/tasks/${task.id}`, headers })).json().data;
    const completed = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: master.version, status: 'done' } });
    expect(completed.statusCode).toBe(200);
    expect(completed.json().data.next_task).toMatchObject({ due_date: '2020-01-03', can_complete: false });
    const eligible = (await app.inject({ method: 'GET', url: `/api/v1/tasks/${override.id}`, headers })).json().data;
    expect(eligible.can_complete).toBe(true);
    const done = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${override.id}`, headers,
      payload: { version: eligible.version, status: 'done', occurrence_due_date: eligible.occurrence_due_date } });
    expect(done.statusCode).toBe(200);
    const following = (await app.inject({ method: 'GET', url: `/api/v1/tasks/${completed.json().data.next_task.id}`, headers })).json().data;
    expect(following.can_complete).toBe(true);
  });

  it('keeps split segments behind earlier unfinished work and preserves COUNT on the original schedule', async () => {
    const { headers, task } = await recurringFixture('FREQ=DAILY;COUNT=4');
    const split = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: task.version, scope: 'this_and_future', occurrence_due_date: '2020-01-03', title: 'Future segment' } });
    expect(split.statusCode).toBe(200);
    expect(split.json().data.can_complete).toBe(false);
    const denied = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${split.json().data.id}`, headers,
      payload: { version: split.json().data.version, status: 'done' } });
    expect(denied.statusCode).toBe(400);
    const range = (await app.inject({ method: 'GET', url: '/api/v1/tasks?due_from=2020-01-01&due_to=2020-01-10', headers })).json().data;
    expect(range.map((t: { due_date: string }) => t.due_date).sort()).toEqual(['2020-01-01', '2020-01-02', '2020-01-03', '2020-01-04']);
  });

  it.each(['this', 'this_and_future', 'all'])('deletes recurring tasks with scope %s', async (scope) => {
    const { headers, task } = await recurringFixture('FREQ=DAILY;COUNT=4');
    const deleted = await app.inject({ method: 'DELETE', headers,
      url: `/api/v1/tasks/${task.id}?scope=${scope}&occurrence_due_date=2020-01-02&version=${task.version}` });
    expect(deleted.statusCode).toBe(200);
    const range = (await app.inject({ method: 'GET', headers,
      url: '/api/v1/tasks?due_from=2020-01-01&due_to=2020-01-05' })).json().data;
    expect(range.map((t: { due_date: string }) => t.due_date)).toEqual(
      scope === 'this' ? ['2020-01-01', '2020-01-03', '2020-01-04'] : scope === 'all' ? [] : ['2020-01-01']);
  });

  it('deleting the earliest occurrence unlocks the next one without changing its scheduled date', async () => {
    const { headers, task } = await recurringFixture();
    const deleted = await app.inject({ method: 'DELETE', headers,
      url: `/api/v1/tasks/${task.id}?scope=this&occurrence_due_date=2020-01-01&version=${task.version}` });
    expect(deleted.statusCode).toBe(200);
    const range = (await app.inject({ method: 'GET', headers,
      url: '/api/v1/tasks?due_from=2020-01-01&due_to=2020-01-03' })).json().data;
    expect(range).toMatchObject([{ due_date: '2020-01-02', can_complete: true }, { due_date: '2020-01-03', can_complete: false }]);
    const completed = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: task.version + 1, status: 'done', occurrence_due_date: '2020-01-02' } });
    expect(completed.statusCode).toBe(200);
    expect(completed.json().data.next_task.due_date).toBe('2020-01-03');
  });

  it('applies due filters to the projected occurrence after deleting the earliest slot', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: ['Bearer', token].join(' ') };
    const today = new Date().toISOString().slice(0, 10);
    const yesterday = new Date(Date.now() - 24 * 60 * 60 * 1000).toISOString().slice(0, 10);
    const task = (await app.inject({ method: 'POST', url: '/api/v1/tasks', headers,
      payload: { title: 'Projected date', due_date: yesterday, recurrence_rule: 'FREQ=DAILY' } })).json().data;

    const removed = await app.inject({ method: 'DELETE', headers,
      url: `/api/v1/tasks/${task.id}?scope=this&occurrence_due_date=${yesterday}&version=${task.version}` });
    expect(removed.statusCode).toBe(200);
    const filtered = await app.inject({ method: 'GET', headers, url: '/api/v1/tasks?due=today' });
    expect(filtered.json().data).toContainEqual(expect.objectContaining({ id: task.id, due_date: today }));
  });

  it('retires a master after deleting its final occurrence', async () => {
    const { headers, task } = await recurringFixture('FREQ=DAILY;COUNT=1');
    const removed = await app.inject({ method: 'DELETE', headers,
      url: `/api/v1/tasks/${task.id}?scope=this&occurrence_due_date=2020-01-01&version=${task.version}` });
    expect(removed.statusCode).toBe(200);
    const list = await app.inject({ method: 'GET', headers, url: '/api/v1/tasks' });
    expect(list.json().data).toEqual([]);
  });

  it('deletes detached segments by series identity for all and future scopes', async () => {
    const allSeries = await recurringFixture('FREQ=DAILY;COUNT=4');
    const allSplit = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${allSeries.task.id}`, headers: allSeries.headers,
      payload: { version: allSeries.task.version, scope: 'this_and_future',
        occurrence_due_date: '2020-01-03', title: 'Detached future' } });
    expect(allSplit.statusCode).toBe(200);
    const currentRoot = (await app.inject({ method: 'GET', url: `/api/v1/tasks/${allSeries.task.id}`, headers: allSeries.headers })).json().data;
    const allDeleted = await app.inject({ method: 'DELETE', headers: allSeries.headers,
      url: `/api/v1/tasks/${allSeries.task.id}?scope=all&version=${currentRoot.version}` });
    expect(allDeleted.statusCode).toBe(200);
    expect((await app.inject({ method: 'GET', headers: allSeries.headers,
      url: '/api/v1/tasks?due_from=2020-01-01&due_to=2020-01-05' })).json().data).toEqual([]);

    const futureSeries = await recurringFixture('FREQ=DAILY;COUNT=4');
    const futureSplit = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${futureSeries.task.id}`, headers: futureSeries.headers,
      payload: { version: futureSeries.task.version, scope: 'this_and_future',
        occurrence_due_date: '2020-01-03', title: 'Detached future' } });
    expect(futureSplit.statusCode).toBe(200);
    const futureRoot = (await app.inject({ method: 'GET', url: `/api/v1/tasks/${futureSeries.task.id}`, headers: futureSeries.headers })).json().data;
    const futureDeleted = await app.inject({ method: 'DELETE', headers: futureSeries.headers,
      url: `/api/v1/tasks/${futureSeries.task.id}?scope=this_and_future&occurrence_due_date=2020-01-02&version=${futureRoot.version}` });
    expect(futureDeleted.statusCode).toBe(200);
    const remaining = (await app.inject({ method: 'GET', headers: futureSeries.headers,
      url: '/api/v1/tasks?due_from=2020-01-01&due_to=2020-01-05' })).json().data;
    expect(remaining.map((row: { due_date: string }) => row.due_date)).toEqual(['2020-01-01']);
  });

  it('preserves the current reminder when deleting a future preview', async () => {
    const { headers, task } = await recurringFixture();
    const withReminder = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: task.version, reminder_offsets: [15] } });
    const master = withReminder.json().data;
    const override = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: master.version, scope: 'this', occurrence_due_date: '2020-01-03' } });
    expect(override.statusCode).toBe(200);
    const removed = await app.inject({ method: 'DELETE', headers,
      url: `/api/v1/tasks/${task.id}?scope=this&occurrence_due_date=2020-01-03&version=${master.version + 1}` });
    expect(removed.statusCode).toBe(200);
    const reminders = await getTestDb()<{ reference_id: string; count: number }[]>`
      SELECT reference_id, count(*)::int AS count FROM notifications
      WHERE reference_type = 'task' AND type = 'reminder' AND sent_at IS NULL
      GROUP BY reference_id
    `;
    expect(reminders).toContainEqual({ reference_id: task.id, count: 1 });
    expect(reminders).toHaveLength(1);
  });

  it('moves the current reminder to the successor after deleting the earliest occurrence', async () => {
    const { headers, task } = await recurringFixture();
    const withReminder = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: task.version, reminder_offsets: [15] } });
    const master = withReminder.json().data;
    const removed = await app.inject({ method: 'DELETE', headers,
      url: `/api/v1/tasks/${task.id}?scope=this&occurrence_due_date=2020-01-01&version=${master.version}` });
    expect(removed.statusCode).toBe(200);
    const reminders = await getTestDb()<{ trigger_at: string }[]>`
      SELECT to_char(trigger_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS') AS trigger_at
      FROM notifications WHERE reference_type = 'task' AND reference_id = ${task.id}
        AND type = 'reminder' AND sent_at IS NULL
    `;
    expect(reminders).toEqual([{ trigger_at: '2020-01-01T23:45:00' }]);
  });

  it('validates deletion scope, occurrence dates, authentication, authorization and versions', async () => {
    const { headers, task } = await recurringFixture();
    for (const query of ['scope=invalid', 'scope=this', 'scope=this&occurrence_due_date=not-a-date', 'scope=this&occurrence_due_date=2019-01-01']) {
      expect((await app.inject({ method: 'DELETE', url: `/api/v1/tasks/${task.id}?${query}`, headers })).statusCode).toBe(400);
    }
    expect((await app.inject({ method: 'DELETE', url: `/api/v1/tasks/${task.id}?version=99`, headers })).statusCode).toBe(409);
    expect((await app.inject({ method: 'DELETE', url: `/api/v1/tasks/${task.id}` })).statusCode).toBe(401);
    const other = await recurringFixture();
    expect((await app.inject({ method: 'DELETE', url: `/api/v1/tasks/${task.id}`, headers: other.headers })).statusCode).toBe(403);
  });

  it('serializes competing completion requests without creating duplicate following tasks', async () => {
    const { headers, task } = await recurringFixture();
    const results = await Promise.all([1, 2].map(() => app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: task.version, status: 'done' } })));
    expect(results.map((r) => r.statusCode).sort()).toEqual([200, 409]);
    expect((await app.inject({ method: 'GET', url: '/api/v1/tasks', headers })).json().data).toHaveLength(2);
  });

  it('does not let a future split moved earlier bypass the original series order', async () => {
    const { headers, task } = await recurringFixture('FREQ=DAILY;COUNT=4');
    const split = (await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: task.version, scope: 'this_and_future', occurrence_due_date: '2020-01-03', due_date: '2019-12-01' } })).json().data;
    expect(split).toMatchObject({ due_date: '2019-12-01', series_order_date: '2020-01-03', can_complete: false });
    expect((await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${split.id}`, headers,
      payload: { version: split.version, status: 'done' } })).statusCode).toBe(400);
    let current = (await app.inject({ method: 'GET', url: `/api/v1/tasks/${task.id}`, headers })).json().data;
    for (let i = 0; i < 2; i++) {
      const done = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${current.id}`, headers,
        payload: { version: current.version, status: 'done' } });
      expect(done.statusCode).toBe(200);
      current = done.json().data.next_task;
    }
    const eligible = (await app.inject({ method: 'GET', url: `/api/v1/tasks/${split.id}`, headers })).json().data;
    expect(eligible.can_complete).toBe(true);
    const done = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${split.id}`, headers,
      payload: { version: eligible.version, status: 'done' } });
    expect(done.statusCode).toBe(200);
    expect(done.json().data.next_task).toMatchObject({ due_date: '2019-12-02', series_order_date: '2020-01-04' });
  });

  it('rejects forged override creation and converting an override into an independent series', async () => {
    const { headers, task } = await recurringFixture();
    expect((await app.inject({ method: 'POST', url: '/api/v1/tasks', headers,
      payload: { title: 'Forged preview', due_date: '2020-01-02', parent_task_id: task.id } })).statusCode).toBe(400);
    const override = (await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: task.version, scope: 'this', occurrence_due_date: '2020-01-02' } })).json().data;
    expect((await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${override.id}`, headers,
      payload: { version: override.version, recurrence_rule: 'FREQ=DAILY', due_date: '2019-01-01' } })).statusCode).toBe(400);
  });

  it.each(['this', 'this_and_future', 'all'])('edits from an override using scope %s without detaching the series', async (scope) => {
    const { headers, task } = await recurringFixture('FREQ=DAILY;COUNT=4');
    const override = (await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: task.version, scope: 'this', occurrence_due_date: '2020-01-03', title: 'Override' } })).json().data;
    const edited = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${override.id}`, headers,
      payload: { version: override.version, title: 'Edited', recurrence_rule: null, recurrence_until: null,
        parent_task_id: task.id, scope, occurrence_due_date: '2020-01-03' } });
    expect(edited.statusCode).toBe(200);
    expect(edited.json().data.recurrence_rule !== null).toBe(scope !== 'this');
    expect(edited.json().data.can_complete).toBe(scope === 'all');
    const range = (await app.inject({ method: 'GET', url: '/api/v1/tasks?due_from=2020-01-01&due_to=2020-01-05', headers })).json().data;
    expect(range).toHaveLength(4);
  });

  it('does not shift the master to a preview date on an all-scope edit and shifts a date change relative to the master', async () => {
    const { headers, task } = await recurringFixture('FREQ=WEEKLY;COUNT=4');
    const edited = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: task.version, title: 'Same schedule', due_date: '2020-01-15',
        recurrence_rule: 'DTSTART:20200101T000000Z\nRRULE:FREQ=WEEKLY;COUNT=4',
        scope: 'all', occurrence_due_date: '2020-01-15' } });
    expect(edited.statusCode).toBe(200);
    expect(edited.json().data.due_date).toBe('2020-01-01');
    const shifted = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: edited.json().data.version, due_date: '2020-01-16', recurrence_rule: edited.json().data.recurrence_rule,
        scope: 'all', occurrence_due_date: '2020-01-15' } });
    expect(shifted.statusCode).toBe(200);
    expect(shifted.json().data.due_date).toBe('2020-01-02');
    const range = (await app.inject({ method: 'GET', url: '/api/v1/tasks?due_from=2020-01-01&due_to=2020-02-01', headers })).json().data;
    expect(range.map((t: { due_date: string }) => t.due_date)).toEqual(['2020-01-02', '2020-01-09', '2020-01-16', '2020-01-23']);
  });

  it('does not shift a moved override parent on an unchanged all-scope title edit', async () => {
    const { headers, task } = await recurringFixture('FREQ=DAILY;COUNT=4');
    const override = (await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: task.version, scope: 'this', occurrence_due_date: '2020-01-03', due_date: '2020-01-10' } })).json().data;
    const edited = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${override.id}`, headers,
      payload: { version: override.version, title: 'Renamed series', due_date: override.due_date,
        scope: 'all', occurrence_due_date: override.occurrence_due_date } });
    expect(edited.statusCode).toBe(200);
    expect(edited.json().data.due_date).toBe('2020-01-01');
  });

  it('applies an override date change relative to its displayed date', async () => {
    const { headers, task } = await recurringFixture('FREQ=DAILY;COUNT=4');
    const override = (await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: task.version, scope: 'this', occurrence_due_date: '2020-01-03', due_date: '2020-01-10' } })).json().data;
    const edited = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${override.id}`, headers,
      payload: { version: override.version, due_date: '2020-01-11', scope: 'all',
        occurrence_due_date: override.occurrence_due_date } });
    expect(edited.statusCode).toBe(200);
    expect(edited.json().data.due_date).toBe('2020-01-02');
  });

  it('keeps an unscheduled recurring master completable as a standalone task', async () => {
    const { headers, task } = await recurringFixture();
    const unscheduled = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: task.version, scope: 'all', recurrence_rule: null, due_date: null } });
    expect(unscheduled.statusCode).toBe(200);
    expect(unscheduled.json().data).toMatchObject({ recurrence_rule: null, due_date: null, recurrence_series_id: null,
      can_complete: true });
    const completed = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: unscheduled.json().data.version, status: 'done' } });
    expect(completed.statusCode).toBe(200);
  });

  it('allows future edits and deletions from an override before the advanced master date', async () => {
    const editedSeries = await recurringFixture('FREQ=DAILY;COUNT=4');
    const editedOverride = (await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${editedSeries.task.id}`, headers: editedSeries.headers,
      payload: { version: editedSeries.task.version, scope: 'this', occurrence_due_date: '2020-01-02' } })).json().data;
    const firstMaster = (await app.inject({ method: 'GET', url: `/api/v1/tasks/${editedSeries.task.id}`, headers: editedSeries.headers })).json().data;
    const completed = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${editedSeries.task.id}`, headers: editedSeries.headers,
      payload: { version: firstMaster.version, status: 'done' } });
    expect(completed.statusCode).toBe(200);
    const currentOverride = (await app.inject({ method: 'GET', url: `/api/v1/tasks/${editedOverride.id}`, headers: editedSeries.headers })).json().data;
    const edited = await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${currentOverride.id}`, headers: editedSeries.headers,
      payload: { version: currentOverride.version, title: 'Updated future', scope: 'this_and_future',
        occurrence_due_date: '2020-01-02' } });
    expect(edited.statusCode).toBe(200);
    expect(edited.json().data.title).toBe('Updated future');

    const deletedSeries = await recurringFixture('FREQ=DAILY;COUNT=4');
    const deletedOverride = (await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${deletedSeries.task.id}`, headers: deletedSeries.headers,
      payload: { version: deletedSeries.task.version, scope: 'this', occurrence_due_date: '2020-01-02' } })).json().data;
    const deleteRoot = (await app.inject({ method: 'GET', url: `/api/v1/tasks/${deletedSeries.task.id}`, headers: deletedSeries.headers })).json().data;
    expect((await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${deletedSeries.task.id}`, headers: deletedSeries.headers,
      payload: { version: deleteRoot.version, status: 'done' } })).statusCode).toBe(200);
    const deleteTarget = (await app.inject({ method: 'GET', url: `/api/v1/tasks/${deletedOverride.id}`, headers: deletedSeries.headers })).json().data;
    const deleted = await app.inject({ method: 'DELETE', headers: deletedSeries.headers,
      url: `/api/v1/tasks/${deleteTarget.id}?scope=this_and_future&occurrence_due_date=2020-01-02&version=${deleteTarget.version}` });
    expect(deleted.statusCode).toBe(200);
    const open = await app.inject({ method: 'GET', headers: deletedSeries.headers, url: '/api/v1/tasks?status=open' });
    expect(open.json().data).toEqual([]);
  });

  it('keeps authorization queries runnable under more concurrent mutations than pool connections', async () => {
    const { headers, task } = await recurringFixture();
    const created = await Promise.all(Array.from({ length: 12 }, (_, i) => app.inject({
      method: 'POST', url: '/api/v1/tasks', headers,
      payload: { title: `Concurrent ${i}`, due_date: '2020-01-01', recurrence_rule: 'FREQ=DAILY;COUNT=2' },
    })));
    const tasks = [task, ...created.map((r) => r.json().data)];
    const results = await Promise.all(tasks.map((current) => app.inject({
      method: 'PATCH', url: `/api/v1/tasks/${current.id}`, headers,
      payload: { version: current.version, status: 'done' },
    })));
    expect(results.every((r) => r.statusCode === 200)).toBe(true);
  });

  it('keeps an override with a removed displayed due date ahead of later unfinished occurrences', async () => {
    const { headers, task } = await recurringFixture();
    const override = (await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: task.version, scope: 'this', occurrence_due_date: '2020-01-02' } })).json().data;
    expect((await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${override.id}`, headers,
      payload: { version: override.version, scope: 'this', due_date: null } })).statusCode).toBe(200);
    const master = (await app.inject({ method: 'GET', url: `/api/v1/tasks/${task.id}`, headers })).json().data;
    const completed = (await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: master.version, status: 'done' } })).json().data;
    expect(completed.next_task.can_complete).toBe(false);
    const current = (await app.inject({ method: 'GET', url: `/api/v1/tasks/${override.id}`, headers })).json().data;
    expect(current).toMatchObject({ due_date: null, occurrence_due_date: '2020-01-02', can_complete: true });
    expect((await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${override.id}`, headers,
      payload: { version: current.version, status: 'done' } })).statusCode).toBe(200);
  });

  it('migrates a uniquely identifiable moved override without trusting its edited displayed due date', async () => {
    const { headers, task } = await recurringFixture();
    const override = (await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: task.version, scope: 'this', occurrence_due_date: '2020-01-03', due_date: '2019-01-01' } })).json().data;
    const sql = getTestDb();
    await sql`UPDATE tasks SET recurrence_series_id = NULL, occurrence_due_date = NULL WHERE id IN (${task.id}, ${override.id})`;
    const migration = readFileSync('src/db/migrations/015_task_occurrence_identity.sql', 'utf8').split('-- down:')[0];
    await sql.unsafe(migration);
    const migrated = (await app.inject({ method: 'GET', url: `/api/v1/tasks/${override.id}`, headers })).json().data;
    expect(migrated).toMatchObject({ occurrence_due_date: '2020-01-03', can_complete: false });
  });

  it('leaves legacy overrides ambiguous when edited sibling dates can be swapped', async () => {
    const { headers, task } = await recurringFixture('FREQ=DAILY;COUNT=5');
    const first = (await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: task.version, scope: 'this', occurrence_due_date: '2020-01-02', due_date: '2020-01-03' } })).json().data;
    const master = (await app.inject({ method: 'GET', url: `/api/v1/tasks/${task.id}`, headers })).json().data;
    const second = (await app.inject({ method: 'PATCH', url: `/api/v1/tasks/${task.id}`, headers,
      payload: { version: master.version, scope: 'this', occurrence_due_date: '2020-01-03', due_date: '2020-01-04' } })).json().data;
    const sql = getTestDb();
    await sql`UPDATE tasks SET recurrence_series_id = NULL, occurrence_due_date = NULL
      WHERE id IN (${task.id}, ${first.id}, ${second.id})`;
    const migration = readFileSync('src/db/migrations/015_task_occurrence_identity.sql', 'utf8').split('-- down:')[0];
    await sql.unsafe(migration);
    const rows = await sql<{ occurrence_due_date: string | null }[]>`
      SELECT occurrence_due_date FROM tasks WHERE id IN (${first.id}, ${second.id}) ORDER BY id
    `;
    expect(rows.map((row) => row.occurrence_due_date)).toEqual([null, null]);
  });

});
