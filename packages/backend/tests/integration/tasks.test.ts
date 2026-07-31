import { describe, it, expect, beforeAll, afterAll, beforeEach } from '@jest/globals';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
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

async function loginAndGetToken(email: string, password: string): Promise<string> {
  const res = await app.inject({
    method: 'POST', url: '/api/v1/auth/login',
    payload: { email, password },
  });
  return JSON.parse(res.body).data.access_token;
}

describe('Tasks', () => {
  it('creates and lists tasks', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(user.email, user.password);

    const create = await app.inject({
      method: 'POST', url: '/api/v1/tasks',
      headers: { authorization: `Bearer ${token}` },
      payload: { title: 'Fix bug', priority: 'high' },
    });
    expect(create.statusCode).toBe(201);

    const list = await app.inject({
      method: 'GET', url: '/api/v1/tasks',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(list.statusCode).toBe(200);
    const body = JSON.parse(list.body);
    expect(body.data.length).toBeGreaterThan(0);
  });

  it("enforces versions for scoped recurring edits and reparents future overrides on split", async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(user.email, user.password);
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
