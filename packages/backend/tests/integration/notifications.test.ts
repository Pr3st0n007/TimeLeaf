import { describe, it, expect, beforeAll, afterAll, beforeEach } from '@jest/globals';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';
import { loginAndGetToken } from '../helpers/auth.js';
import * as notificationsRepo from '../../src/notifications/notifications.repo.js';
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

async function seedNotification(userId: string) {
  const sql = getTestDb();
  const rows = await sql<{ id: string }[]>`
    INSERT INTO notifications (user_id, reference_type, reference_id, type, channel, trigger_at)
    VALUES (
      ${userId}, 'calendar', ${userId}::uuid, 'invite', 'browser', now()
    )
    RETURNING id
  `;
  return rows[0].id;
}

describe('GET /api/v1/notifications', () => {
  it('lists notifications for the authenticated user', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    await seedNotification(user.id);

    const res = await app.inject({
      method: 'GET', url: '/api/v1/notifications',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(res.statusCode).toBe(200);
    const body = JSON.parse(res.body);
    expect(body.data.length).toBeGreaterThanOrEqual(1);
    expect(body.data[0].user_id).toBe(user.id);
  });

  it('limits pinned reminders so newer notifications remain in the inbox', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const sql = getTestDb();
    await sql`
      INSERT INTO notifications (user_id, reference_type, reference_id, type, channel, trigger_at, created_at,
        calendar_reminder, occurrence_start, next_reminder_at)
      SELECT ${user.id}, 'calendar', ${user.id}::uuid, 'reminder', 'browser',
        now() - make_interval(mins => i), now() - make_interval(mins => i),
        TRUE, now() + make_interval(days => i), now()
      FROM generate_series(1, 110) AS gs(i)
    `;
    await sql`
      INSERT INTO notifications (user_id, reference_type, reference_id, type, channel, trigger_at, created_at)
      SELECT ${user.id}, 'calendar', ${user.id}::uuid, 'invite', 'browser',
        now() - make_interval(mins => i), now() - make_interval(mins => i)
      FROM generate_series(1, 110) AS gs(i)
    `;

    const res = await app.inject({
      method: 'GET', url: '/api/v1/notifications',
      headers: { authorization: 'Bearer ' + token },
    });

    expect(res.statusCode).toBe(200);
    const notifications = res.json().data;
    expect(notifications).toHaveLength(100);
    expect(notifications.filter((notification: { calendar_reminder: boolean }) => notification.calendar_reminder))
      .toHaveLength(50);
    expect(notifications.filter((notification: { type: string }) => notification.type === 'invite'))
      .toHaveLength(50);
  });

  it('returns 401 without a token', async () => {
    const res = await app.inject({ method: 'GET', url: '/api/v1/notifications' });
    expect(res.statusCode).toBe(401);
  });
});

describe('GET /api/v1/notifications/unread-count', () => {
  it('returns the unread notification count', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    await seedNotification(user.id);
    await seedNotification(user.id);

    const res = await app.inject({
      method: 'GET', url: '/api/v1/notifications/unread-count',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(res.statusCode).toBe(200);
    expect(JSON.parse(res.body).data.count).toBe(2);
  });
});

describe('PATCH /api/v1/notifications/:id/read', () => {
  it('marks a notification as read', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const notifId = await seedNotification(user.id);

    const res = await app.inject({
      method: 'PATCH', url: `/api/v1/notifications/${notifId}/read`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(res.statusCode).toBe(200);
    expect(JSON.parse(res.body).data.read_at).not.toBeNull();
  });

  it('returns 404 for a notification owned by another user', async () => {
    const owner = await createTestUser();
    const other = await createTestUser();
    const otherToken = await loginAndGetToken(app, other.username, other.password);
    const notifId = await seedNotification(owner.id);

    const res = await app.inject({
      method: 'PATCH', url: `/api/v1/notifications/${notifId}/read`,
      headers: { authorization: `Bearer ${otherToken}` },
    });
    expect(res.statusCode).toBe(404);
  });
});

describe('POST /api/v1/notifications/read-all', () => {
  it('marks all notifications read for the user', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    await seedNotification(user.id);
    await seedNotification(user.id);

    const res = await app.inject({
      method: 'POST', url: '/api/v1/notifications/read-all',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(res.statusCode).toBe(200);
    expect(JSON.parse(res.body).data.success).toBe(true);

    const countRes = await app.inject({
      method: 'GET', url: '/api/v1/notifications/unread-count',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(JSON.parse(countRes.body).data.count).toBe(0);
  });

  it('does not affect notifications of other users', async () => {
    const user1 = await createTestUser();
    const user2 = await createTestUser();
    const token1 = await loginAndGetToken(app, user1.username, user1.password);
    const token2 = await loginAndGetToken(app, user2.username, user2.password);
    await seedNotification(user2.id);

    // user1 marks all read — user2's notification must remain unread
    await app.inject({
      method: 'POST', url: '/api/v1/notifications/read-all',
      headers: { authorization: `Bearer ${token1}` },
    });

    const countRes = await app.inject({
      method: 'GET', url: '/api/v1/notifications/unread-count',
      headers: { authorization: `Bearer ${token2}` },
    });
    expect(JSON.parse(countRes.body).data.count).toBe(1);
  });
});


describe("scheduled notification visibility", () => {
  it("excludes rows whose created_at is still in the future from inbox and unread count", async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const sql = getTestDb();
    await sql`
      INSERT INTO notifications (
        user_id, reference_type, reference_id, type, channel, trigger_at, created_at
      )
      VALUES (
        ${user.id}, 'calendar', ${user.id}::uuid, 'invite', 'browser', now(), now() + make_interval(hours => 1)
      )
    `;

    const list = await app.inject({
      method: "GET",
      url: "/api/v1/notifications",
      headers: { authorization: ["Bearer", token].join(" ") },
    });
    expect(JSON.parse(list.body).data).toEqual([]);

    const unread = await app.inject({
      method: "GET",
      url: "/api/v1/notifications/unread-count",
      headers: { authorization: ["Bearer", token].join(" ") },
    });
    expect(JSON.parse(unread.body).data.count).toBe(0);
  });
});


describe("event reminder dispatch ownership", () => {
  it("excludes notification rows linked to event reminder deliveries from generic due selection", async () => {
    const user = await createTestUser();
    const sql = getTestDb();
    const calendarRows = await sql<{ id: string }[]>`
      INSERT INTO calendars (owner_id, name)
      VALUES (${user.id}, 'Reminder calendar')
      RETURNING id
    `;
    const calendarId = calendarRows[0].id;
    await sql`
      INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at)
      VALUES (${calendarId}, ${user.id}, 'owner', now())
    `;
    const eventRows = await sql<{ id: string }[]>`
      INSERT INTO events (calendar_id, created_by, title, start_at, end_at)
      VALUES (${calendarId}, ${user.id}, 'Reminder event', now() + make_interval(hours => 1), now() + make_interval(hours => 2))
      RETURNING id
    `;
    const eventId = eventRows[0].id;
    const reminderRows = await sql<{ id: string }[]>`
      INSERT INTO event_reminders (event_id, user_id, offset_min)
      VALUES (${eventId}, ${user.id}, 15)
      RETURNING id
    `;
    const linkedNotificationRows = await sql<{ id: string }[]>`
      INSERT INTO notifications (user_id, reference_type, reference_id, type, channel, trigger_at)
      VALUES (${user.id}, 'event', ${eventId}, 'reminder', 'push', now())
      RETURNING id
    `;
    await sql`
      INSERT INTO event_reminder_deliveries (event_reminder_id, occurrence_start, notification_id)
      VALUES (${reminderRows[0].id}, now() + make_interval(hours => 1), ${linkedNotificationRows[0].id})
    `;
    const genericNotificationId = await seedNotification(user.id);

    const due = await notificationsRepo.listDueNotifications();
    const dueIds = due.map((notification) => notification.id);
    expect(dueIds).toContain(genericNotificationId);
    expect(dueIds).not.toContain(linkedNotificationRows[0].id);
  });
});
