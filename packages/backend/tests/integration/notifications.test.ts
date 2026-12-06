import { describe, it, expect, beforeAll, afterAll, beforeEach, jest } from '@jest/globals';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';
import { loginAndGetToken } from '../helpers/auth.js';
import * as notificationsRepo from '../../src/notifications/notifications.repo.js';
import { findEventById } from '../../src/events/events.repo.js';
import {
  notifyCalendarMembershipChange,
  notifyEventParticipants,
  notifyTaskAssignmentChanges,
} from '../../src/notifications/notification-activity.service.js';
import { createAndDispatch, markAllRead } from '../../src/notifications/notifications.service.js';
import * as sse from '../../src/sync/sse.js';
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
      method: 'GET', url: '/api/v1/notifications?limit=100',
      headers: { authorization: `Bearer ${token}` },
    });
    expect(res.statusCode).toBe(200);
    const body = JSON.parse(res.body);
    expect(body.data.items.length).toBeGreaterThanOrEqual(1);
    expect(body.data.items[0].user_id).toBe(user.id);
  });

  it('prioritizes reminder history without dropping newer notifications from later pages', async () => {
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
      method: 'GET', url: '/api/v1/notifications?limit=100',
      headers: { authorization: 'Bearer ' + token },
    });

    expect(res.statusCode).toBe(200);
    const notifications = res.json().data.items;
    expect(notifications).toHaveLength(100);
    expect(notifications.filter((notification: { calendar_reminder: boolean }) => notification.calendar_reminder))
      .toHaveLength(100);
    expect(notifications.filter((notification: { type: string }) => notification.type === 'invite'))
      .toHaveLength(0);
  });

  it('keeps reminder priority pagination stable when reminder state changes between pages', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const sql = getTestDb();
    await sql`
      INSERT INTO notifications (
        user_id, reference_type, reference_id, type, channel, trigger_at, created_at, calendar_reminder
      )
      SELECT ${user.id}, 'calendar', ${user.id}::uuid, 'reminder', 'browser',
        now(), now() - make_interval(mins => i), TRUE
      FROM generate_series(1, 60) AS gs(i)
    `;
    await sql`
      INSERT INTO notifications (user_id, reference_type, reference_id, type, channel, trigger_at, created_at)
      SELECT ${user.id}, 'calendar', ${user.id}::uuid, 'invite', 'browser',
        now(), now() - make_interval(mins => i)
      FROM generate_series(1, 10) AS gs(i)
    `;
    const first = await app.inject({
      method: 'GET',
      url: '/api/v1/notifications?limit=50',
      headers: { authorization: ['Bearer', token].join(' ') },
    });
    const firstPage = first.json().data;
    await sql`
      UPDATE notifications SET confirmed_at = now()
      WHERE id = ANY(${firstPage.items.map((item: { id: string }) => item.id)}::uuid[])
    `;
    const second = await app.inject({
      method: 'GET',
      url: `/api/v1/notifications?limit=50&cursor=${encodeURIComponent(firstPage.next_cursor)}`,
      headers: { authorization: ['Bearer', token].join(' ') },
    });
    const secondPage = second.json().data;
    expect(new Set([
      ...firstPage.items.map((item: { id: string }) => item.id),
      ...secondPage.items.map((item: { id: string }) => item.id),
    ]).size).toBe(70);
    expect(secondPage.items.slice(0, 10).every((item: { type: string }) => item.type === 'reminder')).toBe(true);
    expect(secondPage.items.slice(10).every((item: { type: string }) => item.type === 'invite')).toBe(true);
  });

  it('returns 401 without a token', async () => {
    const res = await app.inject({ method: 'GET', url: '/api/v1/notifications' });
    expect(res.statusCode).toBe(401);
  });

  it('paginates complete history beyond 100 notifications', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const sql = getTestDb();
    await sql`
      INSERT INTO notifications (user_id, reference_type, reference_id, type, channel, trigger_at, created_at)
      SELECT ${user.id}, 'calendar', ${user.id}::uuid, 'invite', 'browser',
        now() - make_interval(mins => i), now() - make_interval(mins => i)
      FROM generate_series(1, 215) AS gs(i)
    `;

    const first = await app.inject({
      method: 'GET', url: '/api/v1/notifications?limit=100',
      headers: { authorization: ['Bearer', token].join(' ') },
    });
    const firstPage = first.json().data;
    expect(firstPage.items).toHaveLength(100);
    expect(firstPage.next_cursor).toEqual(expect.any(String));
    const second = await app.inject({
      method: 'GET',
      url: `/api/v1/notifications?limit=100&cursor=${encodeURIComponent(firstPage.next_cursor)}`,
      headers: { authorization: ['Bearer', token].join(' ') },
    });
    const secondPage = second.json().data;
    expect(secondPage.items).toHaveLength(100);
    const third = await app.inject({
      method: 'GET',
      url: `/api/v1/notifications?limit=100&cursor=${encodeURIComponent(secondPage.next_cursor)}`,
      headers: { authorization: ['Bearer', token].join(' ') },
    });
    const thirdPage = third.json().data;
    expect(thirdPage.items).toHaveLength(15);
    expect(new Set([...firstPage.items, ...secondPage.items, ...thirdPage.items].map((item: { id: string }) => item.id)).size).toBe(215);
    expect(thirdPage.next_cursor).toBeNull();
  });

  it('notifies all authorized event viewers, including nonparticipant calendar members, and never the actor', async () => {
    const owner = await createTestUser();
    const attendee = await createTestUser();
    const declinedAttendee = await createTestUser();
    const revokedAttendee = await createTestUser();
    const calendarMember = await createTestUser();
    const busyMember = await createTestUser();
    const noneMember = await createTestUser();
    const groupMember = await createTestUser();
    const sharedPerson = await createTestUser();
    const explicitViewer = await createTestUser();
    const profileManager = await createTestUser();
    const sql = getTestDb();
    const [group] = await sql<{ id: string }[]>`
      INSERT INTO groups (name, created_by) VALUES ('Recipient group', ${owner.id}) RETURNING id
    `;
    const [calendar] = await sql<{ id: string }[]>`
      INSERT INTO calendars (group_id, name)
      VALUES (${group.id}, 'Recipient test') RETURNING id
    `;
    await sql`
      INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at)
      VALUES
        (${calendar.id}, ${owner.id}, 'owner', now()),
        (${calendar.id}, ${calendarMember.id}, 'member', now()),
        (${calendar.id}, ${busyMember.id}, 'member', now()),
        (${calendar.id}, ${noneMember.id}, 'member', now())
    `;
    const [event] = await sql<{ id: string }[]>`
      INSERT INTO events (calendar_id, created_by, title, start_at, end_at, recurrence_rule)
      VALUES (${calendar.id}, ${owner.id}, 'Assigned event', now(), now() + interval '1 hour', 'FREQ=DAILY')
      RETURNING id
    `;
    await sql`
      INSERT INTO event_attendees (event_id, user_id, response_status)
      VALUES
        (${event.id}, ${attendee.id}, 'accepted'),
        (${event.id}, ${declinedAttendee.id}, 'declined'),
        (${event.id}, ${revokedAttendee.id}, 'accepted')
    `;
    await sql`
      INSERT INTO event_permissions (event_id, person_id, visibility)
      VALUES (${event.id}, ${busyMember.id}, 'busy'), (${event.id}, ${noneMember.id}, 'none')
    `;
    await sql`
      INSERT INTO calendar_access_revocations (calendar_id, user_id)
      VALUES (${calendar.id}, ${revokedAttendee.id})
    `;
    await sql`
      INSERT INTO group_members (group_id, person_id, role, accepted_at)
      VALUES (${group.id}, ${groupMember.id}, 'member', now())
    `;
    await sql`
      INSERT INTO person_shares (person_id, recipient_id, visibility)
      VALUES (${owner.id}, ${sharedPerson.id}, 'full')
    `;
    await sql`
      INSERT INTO person_managers (person_id, manager_id)
      VALUES (${owner.id}, ${profileManager.id})
    `;
    await sql`
      INSERT INTO event_permissions (event_id, person_id, visibility)
      VALUES (${event.id}, ${explicitViewer.id}, 'full')
    `;
    const storedEvent = await findEventById(event.id);
    if (!storedEvent) throw new Error('Expected event fixture');
    await notifyEventParticipants(storedEvent, owner.id, 'new_event', { recurrenceScope: 'series' });

    const rows = await sql<{ user_id: string; payload: Record<string, unknown> }[]>`
      SELECT user_id, payload FROM notifications WHERE reference_id = ${event.id} AND type = 'new_event'
    `;
    expect(rows.map((row) => row.user_id)).toHaveLength(7);
    expect(rows.map((row) => row.user_id)).toEqual(expect.arrayContaining([
      attendee.id, declinedAttendee.id, calendarMember.id, groupMember.id,
      explicitViewer.id, profileManager.id, busyMember.id,
    ]));
    expect(rows.map((row) => row.user_id)).not.toContain(owner.id);
    expect(rows.map((row) => row.user_id)).not.toContain(noneMember.id);
    expect(rows.map((row) => row.user_id)).not.toContain(revokedAttendee.id);
    expect(rows.map((row) => row.user_id)).not.toContain(sharedPerson.id);
    expect(rows.every((row) => row.payload.series === true && row.payload.recurrence_scope === 'series')).toBe(true);
    expect(rows.find((row) => row.user_id === attendee.id)?.payload).toMatchObject({
      participant: true,
      response_status: 'accepted',
    });
    expect(rows.find((row) => row.user_id === calendarMember.id)?.payload).toMatchObject({
      participant: false,
      response_status: null,
    });
    const busyToken = await loginAndGetToken(app, busyMember.username, busyMember.password);
    const busyInbox = await app.inject({
      method: 'GET',
      url: '/api/v1/notifications?limit=100',
      headers: { authorization: ['Bearer', busyToken].join(' ') },
    });
    expect(busyInbox.json().data.items).toEqual(expect.arrayContaining([
      expect.objectContaining({
        reference_id: event.id,
        payload: expect.objectContaining({ title: 'Busy', participant: false }),
      }),
    ]));
  });

  it('returns the event target and exact occurrence for an accessible reminder', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const sql = getTestDb();
    const [calendar] = await sql<{ id: string }[]>`
      INSERT INTO calendars (owner_id, name) VALUES (${user.id}, 'Notification test') RETURNING id
    `;
    await sql`
      INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at)
      VALUES (${calendar.id}, ${user.id}, 'owner', now())
    `;
    const [event] = await sql<{ id: string }[]>`
      INSERT INTO events (calendar_id, created_by, title, start_at, end_at, recurrence_rule)
      VALUES (${calendar.id}, ${user.id}, 'Recurring standup', '2026-11-16T09:00:00Z',
        '2026-11-16T09:30:00Z', 'FREQ=DAILY')
      RETURNING id
    `;
    const occurrenceStart = '2026-11-17T09:00:00.000Z';
    await sql`
      INSERT INTO notifications (
        user_id, reference_type, reference_id, type, channel, payload, trigger_at,
        calendar_reminder, occurrence_start
      )
      VALUES (
        ${user.id}, 'event', ${event.id}, 'reminder', 'push',
        ${sql.json({ occurrence_start: occurrenceStart, title: 'stale title' })},
        now(), TRUE, ${occurrenceStart}
      )
    `;

    const res = await app.inject({
      method: 'GET',
      url: '/api/v1/notifications?limit=100',
      headers: { authorization: ['Bearer', token].join(' ') },
    });

    expect(res.statusCode).toBe(200);
    const notification = res.json().data.items[0];
    expect(notification.reference_type).toBe('event');
    expect(notification.reference_id).toBe(event.id);
    expect(notification.payload.title).toBe('Recurring standup');
    expect(notification.payload.occurrence_start).toBe(occurrenceStart);
  });

  it('omits recurrence labels on ordinary edits and labels this-and-future recurring changes accurately', async () => {
    const owner = await createTestUser();
    const viewer = await createTestUser();
    const token = await loginAndGetToken(app, owner.username, owner.password);
    const sql = getTestDb();
    const [calendar] = await sql<{ id: string }[]>`
      INSERT INTO calendars (owner_id, name) VALUES (${owner.id}, 'Recurrence notification test') RETURNING id
    `;
    await sql`
      INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at)
      VALUES (${calendar.id}, ${owner.id}, 'owner', now()), (${calendar.id}, ${viewer.id}, 'member', now())
    `;
    const [ordinary] = await sql<{ id: string }[]>`
      INSERT INTO events (calendar_id, created_by, title, start_at, end_at)
      VALUES (${calendar.id}, ${owner.id}, 'Ordinary event', now() + interval '1 day', now() + interval '1 day 1 hour')
      RETURNING id
    `;
    const ordinaryUpdate = await app.inject({
      method: 'PATCH',
      url: `/api/v1/events/${ordinary.id}`,
      headers: { authorization: ['Bearer', token].join(' ') },
      payload: { version: 1, title: 'Ordinary event updated' },
    });
    expect(ordinaryUpdate.statusCode).toBe(200);
    const [ordinaryNotice] = await sql<{ payload: Record<string, unknown> }[]>`
      SELECT payload FROM notifications WHERE user_id = ${viewer.id} AND reference_id = ${ordinary.id} AND type = 'event_update'
    `;
    expect(ordinaryNotice.payload).not.toHaveProperty('recurrence_scope');
    expect(ordinaryNotice.payload).not.toHaveProperty('series');

    const [recurring] = await sql<{ id: string; start_at: Date }[]>`
      INSERT INTO events (calendar_id, created_by, title, start_at, end_at, recurrence_rule)
      VALUES (${calendar.id}, ${owner.id}, 'Recurring event', now() + interval '2 days',
        now() + interval '2 days 1 hour', 'FREQ=DAILY')
      RETURNING id, start_at
    `;
    const occurrenceStart = recurring.start_at.toISOString();
    const futureUpdate = await app.inject({
      method: 'PATCH',
      url: `/api/v1/events/${recurring.id}?scope=this_and_future&occurrence_start=${encodeURIComponent(occurrenceStart)}`,
      headers: { authorization: ['Bearer', token].join(' ') },
      payload: { version: 1, title: 'Future series title' },
    });
    expect(futureUpdate.statusCode).toBe(200);
    const [futureNotice] = await sql<{ payload: Record<string, unknown> }[]>`
      SELECT payload FROM notifications
      WHERE user_id = ${viewer.id} AND reference_id = ${futureUpdate.json().data.id} AND type = 'event_update'
    `;
    expect(futureNotice.payload.recurrence_scope).toBe('this_and_future');
    expect(futureNotice.payload.occurrence_start).toBe(occurrenceStart);
  });

  it('creates a single neutral non-navigable notice when an event is deleted', async () => {
    const owner = await createTestUser();
    const viewer = await createTestUser();
    const token = await loginAndGetToken(app, owner.username, owner.password);
    const sql = getTestDb();
    const [calendar] = await sql<{ id: string }[]>`
      INSERT INTO calendars (owner_id, name) VALUES (${owner.id}, 'Deletion notification test') RETURNING id
    `;
    await sql`
      INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at)
      VALUES (${calendar.id}, ${owner.id}, 'owner', now()), (${calendar.id}, ${viewer.id}, 'member', now())
    `;
    const [event] = await sql<{ id: string }[]>`
      INSERT INTO events (calendar_id, created_by, title, start_at, end_at)
      VALUES (${calendar.id}, ${owner.id}, 'Private deletion title', now(), now() + interval '1 hour')
      RETURNING id
    `;
    const deleted = await app.inject({
      method: 'DELETE',
      url: `/api/v1/events/${event.id}`,
      headers: { authorization: ['Bearer', token].join(' ') },
    });
    expect(deleted.statusCode).toBe(200);
    const rows = await sql<{ type: string; payload: Record<string, unknown> }[]>`
      SELECT type, payload FROM notifications WHERE user_id = ${viewer.id} AND reference_id = ${event.id}
    `;
    expect(rows).toEqual([{ type: 'event_unavailable', payload: {} }]);
  });

  it('keeps inaccessible history non-navigable without converting every old item into an availability notice', async () => {
    const user = await createTestUser();
    const owner = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const sql = getTestDb();
    const [calendar] = await sql<{ id: string }[]>`
      INSERT INTO calendars (owner_id, name) VALUES (${owner.id}, 'Private calendar') RETURNING id
    `;
    await sql`
      INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at)
      VALUES (${calendar.id}, ${owner.id}, 'owner', now())
    `;
    const [event] = await sql<{ id: string }[]>`
      INSERT INTO events (calendar_id, created_by, title, start_at, end_at)
      VALUES (${calendar.id}, ${owner.id}, 'Private event title', now(), now() + interval '1 hour')
      RETURNING id
    `;
    await sql`
      INSERT INTO notifications (user_id, reference_type, reference_id, type, channel, payload, trigger_at)
      VALUES (
        ${user.id}, 'event', ${event.id}, 'reminder', 'push',
        ${sql.json({ title: 'Private event title' })}, now()
      )
    `;

    const res = await app.inject({
      method: 'GET',
      url: '/api/v1/notifications?limit=100',
      headers: { authorization: ['Bearer', token].join(' ') },
    });

    expect(res.statusCode).toBe(200);
    expect(res.json().data.items).toEqual([
      expect.objectContaining({
        type: 'reminder',
        reference_type: 'event',
        reference_id: event.id,
        payload: {},
        target_unavailable: true,
      }),
    ]);
    expect(res.json().data.items[0].type).toBe('reminder');
  });

  it('returns a validation error for malformed pagination cursors', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const res = await app.inject({
      method: 'GET',
      url: '/api/v1/notifications?cursor=e30',
      headers: { authorization: ['Bearer', token].join(' ') },
    });
    expect(res.statusCode).toBe(400);
    expect(res.json().error.code).toBe('VALIDATION_ERROR');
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

describe('calendar invitation outcome projection', () => {
  async function createInvite() {
    const owner = await createTestUser();
    const invitee = await createTestUser();
    const ownerToken = await loginAndGetToken(app, owner.username, owner.password);
    const inviteeToken = await loginAndGetToken(app, invitee.username, invitee.password);
    const calendar = await app.inject({
      method: 'POST',
      url: '/api/v1/calendars',
      headers: { authorization: ['Bearer', ownerToken].join(' ') },
      payload: { name: 'Invitation outcomes' },
    });
    const calendarId = calendar.json().data.id as string;
    const invitation = await app.inject({
      method: 'POST',
      url: `/api/v1/calendars/${calendarId}/invites`,
      headers: { authorization: ['Bearer', ownerToken].join(' ') },
      payload: { username: invitee.username, role: 'reader' },
    });
    return {
      owner,
      ownerToken,
      invitee,
      inviteeToken,
      calendarId,
      invitationId: invitation.json().data.id as string,
    };
  }

  async function inbox(token: string) {
    return app.inject({
      method: 'GET',
      url: '/api/v1/notifications?limit=100',
      headers: { authorization: ['Bearer', token].join(' ') },
    });
  }

  it('projects a currently pending invitation as actionable', async () => {
    const fixture = await createInvite();
    expect((await inbox(fixture.inviteeToken)).json().data.items[0]).toMatchObject({
      invitation_outcome: 'pending',
      target_unavailable: false,
    });
  });

  it.each([
    ['accept', 'accepted'],
    ['decline', 'declined'],
  ] as const)('projects a durable %s decision on the original notification', async (action, outcome) => {
    const fixture = await createInvite();
    const responded = await app.inject({
      method: 'PATCH',
      url: `/api/v1/calendars/${fixture.calendarId}/invites/${fixture.invitationId}`,
      headers: { authorization: ['Bearer', fixture.inviteeToken].join(' ') },
      payload: { action },
    });
    expect(responded.statusCode).toBe(200);

    const response = await inbox(fixture.inviteeToken);
    expect(response.json().data.items).toEqual([
      expect.objectContaining({
        reference_id: fixture.calendarId,
        payload: { member_id: fixture.invitationId },
        invitation_outcome: outcome,
        target_unavailable: true,
      }),
    ]);
  });

  it('distinguishes withdrawal without allowing the invitee to act as an owner', async () => {
    const fixture = await createInvite();
    const forbidden = await app.inject({
      method: 'DELETE',
      url: `/api/v1/calendars/${fixture.calendarId}/members/${fixture.invitationId}`,
      headers: { authorization: ['Bearer', fixture.inviteeToken].join(' ') },
    });
    expect(forbidden.statusCode).toBe(403);

    const withdrawn = await app.inject({
      method: 'DELETE',
      url: `/api/v1/calendars/${fixture.calendarId}/members/${fixture.invitationId}`,
      headers: { authorization: ['Bearer', fixture.ownerToken].join(' ') },
    });
    expect(withdrawn.statusCode).toBe(204);
    const invitationNotice = (await inbox(fixture.inviteeToken)).json().data.items.find(
      (item: { type: string }) => item.type === 'calendar_invite',
    );
    expect(invitationNotice).toMatchObject({
      invitation_outcome: 'withdrawn',
      target_unavailable: true,
    });
  });

  it('projects a pending invitation deleted with its calendar as deleted_calendar', async () => {
    const fixture = await createInvite();
    const deleted = await app.inject({
      method: 'DELETE',
      url: `/api/v1/calendars/${fixture.calendarId}`,
      headers: { authorization: ['Bearer', fixture.ownerToken].join(' ') },
    });
    expect(deleted.statusCode).toBe(200);
    expect((await inbox(fixture.inviteeToken)).json().data.items[0]).toMatchObject({
      invitation_outcome: 'deleted_calendar',
      target_unavailable: true,
    });
  });

  it('uses an unknown fallback for ambiguous legacy invitation rows', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const sql = getTestDb();
    const [calendar] = await sql<{ id: string }[]>`
      INSERT INTO calendars (owner_id, name) VALUES (${user.id}, 'Legacy invite') RETURNING id
    `;
    const [member] = await sql<{ id: string }[]>`
      INSERT INTO calendar_members (calendar_id, user_id, role)
      VALUES (${calendar.id}, ${user.id}, 'reader') RETURNING id
    `;
    await sql`
      INSERT INTO notifications (
        user_id, reference_type, reference_id, type, channel, payload, trigger_at
      )
      VALUES (
        ${user.id}, 'calendar', ${calendar.id}, 'calendar_invite', 'browser',
        ${sql.json({ member_id: member.id })}, now()
      )
    `;

    const response = await inbox(token);
    expect(response.json().data.items[0]).toMatchObject({
      invitation_outcome: 'unknown',
      target_unavailable: true,
    });
  });

  it('includes invitation outcome changes in reconnect recovery', async () => {
    const fixture = await createInvite();
    const initial = (await inbox(fixture.inviteeToken)).json().data.items[0];
    await app.inject({
      method: 'PATCH',
      url: `/api/v1/calendars/${fixture.calendarId}/invites/${fixture.invitationId}`,
      headers: { authorization: ['Bearer', fixture.inviteeToken].join(' ') },
      payload: { action: 'accept' },
    });

    const since = new Date(new Date(initial.updated_at).getTime() - 1).toISOString();
    const changes = await app.inject({
      method: 'GET',
      url: `/api/v1/sync/changes?updated_after=${encodeURIComponent(since)}`,
      headers: { authorization: ['Bearer', fixture.inviteeToken].join(' ') },
    });
    expect(changes.statusCode).toBe(200);
    expect(changes.json().data.notifications).toEqual([
      expect.objectContaining({
        invitation_outcome: 'accepted',
        target_unavailable: true,
      }),
    ]);
  });
});

describe('notification live updates and read semantics', () => {
  it('does not mark inbox notifications read merely by listing them', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const id = await seedNotification(user.id);

    const response = await app.inject({
      method: 'GET',
      url: '/api/v1/notifications',
      headers: { authorization: ['Bearer', token].join(' ') },
    });
    expect(response.statusCode).toBe(200);
    const [stored] = await getTestDb()<{ read_at: Date | null }[]>`
      SELECT read_at FROM notifications WHERE id = ${id}
    `;
    expect(stored.read_at).toBeNull();
  });

  it('broadcasts creation and read-all invalidation only to the notification owner', async () => {
    const owner = await createTestUser();
    const unrelated = await createTestUser();
    const broadcast = jest.spyOn(sse, 'broadcastToUser');

    try {
      await createAndDispatch({
        user_id: owner.id,
        reference_type: 'calendar',
        reference_id: owner.id,
        type: 'calendar_membership',
        channel: 'browser',
        payload: {},
        trigger_at: new Date(),
      });
      await markAllRead(owner.id);

      const recipients = broadcast.mock.calls.map(([userId]) => userId);
      expect(recipients).toEqual([owner.id, owner.id]);
      expect(recipients).not.toContain(unrelated.id);
      expect(broadcast.mock.calls[0][1]).toMatchObject({
        type: 'notification_created',
        payload: { action: 'created', type: 'calendar_membership' },
      });
      expect(broadcast.mock.calls[1][1]).toMatchObject({
        type: 'notification_created',
        payload: { action: 'invalidate' },
      });
    } finally {
      broadcast.mockRestore();
    }
  });
});

describe('notification push preferences', () => {
  it('defaults every push category on and synchronizes account-wide choices', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: ['Bearer', token].join(' ') };
    const defaults = await app.inject({
      method: 'GET', url: '/api/v1/notifications/preferences', headers,
    });

    expect(defaults.statusCode).toBe(200);
    expect(defaults.json().data.push).toEqual({
      new_event: true,
      event_update: true,
      calendar_invite: true,
      reminder: true,
      task_assignment: true,
      event_activity: true,
      calendar_membership: true,
    });

    const push = { ...defaults.json().data.push, event_activity: false, reminder: false };
    const saved = await app.inject({
      method: 'PUT',
      url: '/api/v1/notifications/preferences',
      headers,
      payload: { push },
    });
    expect(saved.statusCode).toBe(200);
    expect(saved.json().data.push).toEqual(push);
    const reloaded = await app.inject({
      method: 'GET', url: '/api/v1/notifications/preferences', headers,
    });
    expect(reloaded.json().data.push).toEqual(push);
  });

  it('rejects preference payloads with unknown categories', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const res = await app.inject({
      method: 'PUT',
      url: '/api/v1/notifications/preferences',
      headers: { authorization: ['Bearer', token].join(' ') },
      payload: { push: { event_activity: false } },
    });
    expect(res.statusCode).toBe(400);
  });
});

describe('calendar membership notification recipients', () => {
  it('creates one membership notice only for the affected non-actor', async () => {
    const actor = await createTestUser();
    const affected = await createTestUser();
    const unrelated = await createTestUser();
    const sql = getTestDb();
    const [calendar] = await sql<{ id: string }[]>`
      INSERT INTO calendars (owner_id, name) VALUES (${actor.id}, 'Membership test') RETURNING id
    `;

    await notifyCalendarMembershipChange(calendar.id, actor.id, affected.id);

    const rows = await sql<{ user_id: string; type: string }[]>`
      SELECT user_id, type FROM notifications WHERE reference_type = 'calendar' AND reference_id = ${calendar.id}
    `;
    expect(rows).toEqual([{ user_id: affected.id, type: 'calendar_membership' }]);
    expect(rows.map((row) => row.user_id)).not.toContain(actor.id);
    expect(rows.map((row) => row.user_id)).not.toContain(unrelated.id);
  });
});

describe('task assignment notifications', () => {
  it('notifies newly assigned and unassigned users but never the actor', async () => {
    const actor = await createTestUser();
    const assignee = await createTestUser();
    const taskId = 'c0000000-0000-4000-8000-000000000001';
    await notifyTaskAssignmentChanges({ id: taskId, assignee_ids: [assignee.id, actor.id] }, actor.id);
    await notifyTaskAssignmentChanges({ id: taskId, assignee_ids: [] }, actor.id, [assignee.id, actor.id]);

    const rows = await getTestDb()<{
      user_id: string;
      payload: Record<string, unknown>;
    }[]>`
      SELECT user_id, payload FROM notifications
      WHERE reference_type = 'task' AND reference_id = ${taskId}
    `;
    expect(rows).toHaveLength(2);
    expect(rows).toEqual(expect.arrayContaining([
      { user_id: assignee.id, payload: { assignment_action: 'assigned' } },
      { user_id: assignee.id, payload: { assignment_action: 'unassigned' } },
    ]));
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
    expect(JSON.parse(list.body).data).toEqual({ items: [], next_cursor: null });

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
