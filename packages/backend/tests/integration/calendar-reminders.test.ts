import { describe, it, expect, beforeAll, afterAll, beforeEach } from '@jest/globals';
import type { FastifyInstance } from 'fastify';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';
import { loginAndGetToken } from '../helpers/auth.js';
import { dispatchCalendarReminders } from '../../src/notifications/calendar-reminders.service.js';
import { createOccurrence, finishDelivery } from '../../src/notifications/calendar-reminders.repo.js';

let app: FastifyInstance;
beforeAll(async () => { app = await buildApp(); await app.ready(); });
afterAll(async () => { await app.close(); await closeTestDb(); });
beforeEach(cleanupTestDb);

async function fixture() {
  const user = await createTestUser();
  const token = await loginAndGetToken(app, user.username, user.password);
  const headers = { authorization: `Bearer ${token}` };
  const sql = getTestDb();
  const [calendar] = await sql<{ id: string }[]>`SELECT id FROM calendars WHERE personal_user_id = ${user.id}`;
  const start = new Date();
  start.setUTCHours(0, 0, 0, 0);
  start.setUTCDate(start.getUTCDate() + 1);
  const [event] = await sql<{ id: string }[]>`INSERT INTO events (calendar_id, created_by, title, all_day, start_at, end_at, recurrence_rule)
    VALUES (${calendar.id}, ${user.id}, 'Birthday', TRUE, ${start}, ${new Date(start.getTime() + 86_400_000)}, 'FREQ=YEARLY') RETURNING id`;
  const config = { days_before: 1, time_of_day: '00:00', repeat_minutes: 1440 };
  await app.inject({ method: 'PUT', url: `/api/v1/calendars/${calendar.id}/reminders`, headers, payload: config });
  await app.inject({ method: 'PUT', url: `/api/v1/calendars/${calendar.id}/reminders/subscription`, headers, payload: { enabled: true, timezone: 'UTC' } });
  await sql`UPDATE calendar_reminder_subscriptions SET activated_at = now() - interval '2 days', scanned_through = now() - interval '2 days' WHERE user_id = ${user.id}`;
  return { user, headers, calendar, event, start, config };
}

async function inbox(headers: { authorization: string }) {
  const response = await app.inject({ method: 'GET', url: '/api/v1/notifications', headers });
  expect(response.statusCode).toBe(200);
  return response.json().data;
}

describe('personal calendar reminders', () => {
  it('allows creating an occasion with an explicitly empty participant list', async () => {
    const { headers, calendar, start } = await fixture();
    const response = await app.inject({ method: 'POST', url: '/api/v1/events', headers,
      payload: { calendar_id: calendar.id, title: 'Memorial day', start_at: start.toISOString(), end_at: new Date(start.getTime() + 86_400_000).toISOString(), all_day: true, participant_ids: [] } });
    expect(response.statusCode).toBe(201);
    const attendees = await getTestDb()`SELECT id FROM event_attendees WHERE event_id = ${response.json().data.id}`;
    expect(attendees).toHaveLength(0);
  });

  it('catches an upcoming occasion when activated after its original reminder time', async () => {
    const { headers, user } = await fixture();
    await getTestDb()`UPDATE calendar_reminder_subscriptions SET activated_at = now() - interval '1 second', scanned_through = now() - interval '1 second' WHERE user_id = ${user.id}`;
    await dispatchCalendarReminders();
    expect(await inbox(headers)).toHaveLength(1);
  });

  it('accepts omitted nullable values from Android Gson when disabling reminders', async () => {
    const { headers, calendar } = await fixture();
    const response = await app.inject({ method: 'PUT', url: `/api/v1/calendars/${calendar.id}/reminders`, headers, payload: { time_of_day: '09:00' } });
    expect(response.statusCode).toBe(200);
    expect(response.json().data).toEqual({ days_before: null, time_of_day: '09:00', repeat_minutes: null });
    await dispatchCalendarReminders();
    expect(await inbox(headers)).toHaveLength(0);
  });

  it('keeps confirmation personal and closed after changing calendar defaults', async () => {
    const { headers, calendar, user } = await fixture();
    const other = await createTestUser();
    const otherHeaders = { authorization: `Bearer ${await loginAndGetToken(app, other.username, other.password)}` };
    await getTestDb()`INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at) VALUES (${calendar.id}, ${other.id}, 'member', now())`;
    await app.inject({ method: 'PUT', url: `/api/v1/calendars/${calendar.id}/reminders/subscription`, headers: otherHeaders, payload: { enabled: true, timezone: 'UTC' } });
    await getTestDb()`UPDATE calendar_reminder_subscriptions SET activated_at = now() - interval '2 days', scanned_through = now() - interval '2 days' WHERE calendar_id = ${calendar.id}`;
    await dispatchCalendarReminders();
    const [mine] = await inbox(headers);
    await app.inject({ method: 'POST', url: `/api/v1/notifications/${mine.id}/confirm`, headers });
    await app.inject({ method: 'PUT', url: `/api/v1/calendars/${calendar.id}/reminders`, headers, payload: { days_before: 1, time_of_day: '00:01', repeat_minutes: 60 } });
    await dispatchCalendarReminders();
    expect((await inbox(headers))[0].confirmed_at).not.toBeNull();
    expect((await inbox(otherHeaders))[0]).toMatchObject({ user_id: other.id, confirmed_at: null });
    expect((await inbox(headers))[0].user_id).toBe(user.id);
  });

  it('creates one occurrence without participants and does not duplicate on repeated scans', async () => {
    const { headers, event } = await fixture();
    await dispatchCalendarReminders();
    await dispatchCalendarReminders();
    const notifications = await inbox(headers);
    expect(notifications).toHaveLength(1);
    expect(notifications[0]).toMatchObject({ reference_id: event.id, calendar_reminder: true, payload: { title: 'Birthday', calendar_reminder: true } });
    const attendees = await getTestDb()`SELECT id FROM event_attendees WHERE event_id = ${event.id}`;
    expect(attendees).toHaveLength(0);
  });

  it('read-all is not confirmation; snooze persists and confirmation cannot be undone by stale snooze', async () => {
    const { headers } = await fixture();
    await dispatchCalendarReminders();
    const [notification] = await inbox(headers);
    await app.inject({ method: 'POST', url: '/api/v1/notifications/read-all', headers });
    expect((await inbox(headers))[0].confirmed_at).toBeNull();
    const until = new Date(Date.now() + 3_600_000).toISOString();
    const snooze = await app.inject({ method: 'POST', url: `/api/v1/notifications/${notification.id}/snooze`, headers, payload: { until } });
    expect(snooze.statusCode).toBe(200);
    expect((await inbox(headers))[0].next_reminder_at).toBe(until);
    const confirm = await app.inject({ method: 'POST', url: `/api/v1/notifications/${notification.id}/confirm`, headers });
    expect(confirm.statusCode).toBe(200);
    await app.inject({ method: 'POST', url: `/api/v1/notifications/${notification.id}/snooze`, headers, payload: { until } });
    await finishDelivery(notification.id, 1440, true);
    expect((await inbox(headers))[0]).toMatchObject({ confirmed_at: expect.any(String), next_reminder_at: null });
  });

  it('repeats after delivery until confirmed, with a distinct next-year state', async () => {
    const { headers, user, event, start } = await fixture();
    await dispatchCalendarReminders();
    const [notification] = await inbox(headers);
    await getTestDb()`UPDATE notifications SET delivery_claimed_at = now() WHERE id = ${notification.id}`;
    await finishDelivery(notification.id, 1440, true);
    expect(new Date((await inbox(headers))[0].next_reminder_at).getTime()).toBeGreaterThan(Date.now() + 23 * 3_600_000);
    await app.inject({ method: 'POST', url: `/api/v1/notifications/${notification.id}/confirm`, headers });
    const nextYear = new Date(start);
    nextYear.setUTCFullYear(nextYear.getUTCFullYear() + 1);
    await createOccurrence(user.id, event.id, nextYear, new Date(Date.now() - 1000));
    expect((await inbox(headers)).filter((row: { confirmed_at: string | null }) => row.confirmed_at === null)).toHaveLength(1);
  });

  it('does not enroll users automatically and respects personal event opt-out', async () => {
    const { user, headers, event, calendar } = await fixture();
    const preference = await app.inject({ method: 'PUT', url: `/api/v1/events/${event.id}/calendar-reminder`, headers,
      payload: { mode: 'off', days_before: 1, time_of_day: '09:00', repeat_minutes: null } });
    expect(preference.statusCode).toBe(200);
    await dispatchCalendarReminders();
    expect(await inbox(headers)).toHaveLength(0);
    const other = await createTestUser();
    await getTestDb()`INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at) VALUES (${calendar.id}, ${other.id}, 'member', now())`;
    const subscriptions = await getTestDb()`SELECT user_id FROM calendar_reminder_subscriptions WHERE calendar_id = ${calendar.id}`;
    expect(subscriptions.map((row) => row.user_id)).toEqual([user.id]);
  });

  it('protects defaults, personal actions and subscription timezones', async () => {
    const { headers, calendar, config } = await fixture();
    await dispatchCalendarReminders();
    const [notification] = await inbox(headers);
    const other = await createTestUser();
    const otherHeaders = { authorization: `Bearer ${await loginAndGetToken(app, other.username, other.password)}` };
    const denied = await app.inject({ method: 'PUT', url: `/api/v1/calendars/${calendar.id}/reminders`, headers: otherHeaders, payload: config });
    expect(denied.statusCode).toBe(403);
    const confirm = await app.inject({ method: 'POST', url: `/api/v1/notifications/${notification.id}/confirm`, headers: otherHeaders });
    expect(confirm.statusCode).toBe(404);
    const invalid = await app.inject({ method: 'PUT', url: `/api/v1/calendars/${calendar.id}/reminders/subscription`, headers, payload: { enabled: true, timezone: 'Not/AZone' } });
    expect(invalid.statusCode).toBe(400);
    const past = await app.inject({ method: 'POST', url: `/api/v1/notifications/${notification.id}/snooze`, headers, payload: { until: '2020-01-01T00:00:00Z' } });
    expect(past.statusCode).toBe(400);
  });

  it('stops delivery after access revocation or event cancellation', async () => {
    const { headers, event, user, calendar } = await fixture();
    await dispatchCalendarReminders();
    const [notification] = await inbox(headers);
    await getTestDb()`UPDATE events SET status = 'cancelled' WHERE id = ${event.id}`;
    await getTestDb()`UPDATE notifications SET next_reminder_at = now() - interval '1 minute' WHERE id = ${notification.id}`;
    await dispatchCalendarReminders();
    expect((await inbox(headers))[0].next_reminder_at).toBeNull();
    await getTestDb()`INSERT INTO calendar_access_revocations (calendar_id, user_id) VALUES (${calendar.id}, ${user.id})`;
    expect(await inbox(headers)).toHaveLength(0);
  });
});