import { describe, it, expect, beforeAll, afterAll, beforeEach } from '@jest/globals';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';
import { loginAndGetToken } from '../helpers/auth.js';
import type { FastifyInstance } from 'fastify';
import fs from 'node:fs';
import path from 'node:path';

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

async function createCalendar(token: string, name: string): Promise<string> {
  const res = await app.inject({
    method: 'POST', url: '/api/v1/calendars',
    headers: { authorization: `Bearer ${token}` },
    payload: { name },
  });
  return JSON.parse(res.body).data.id;
}

describe('Events', () => {
  it('shares an event reminder default while allowing a full reader to keep a personal override', async () => {
    const creator = await createTestUser({ username: 'shared_reminder_creator' });
    const reader = await createTestUser({ username: 'shared_reminder_reader' });
    const creatorToken = await loginAndGetToken(app, creator.username, creator.password);
    const readerToken = await loginAndGetToken(app, reader.username, reader.password);
    const creatorHeaders = { authorization: `Bearer ${creatorToken}` };
    const readerHeaders = { authorization: `Bearer ${readerToken}` };
    const [calendar] = await getTestDb()<{ id: string }[]>`
      SELECT default_event_calendar_id AS id FROM users WHERE id = ${creator.id}
    `;
    const created = await app.inject({
      method: 'POST',
      url: '/api/v1/events',
      headers: creatorHeaders,
      payload: {
        calendar_id: calendar.id,
        title: 'Shared reminder',
        start_at: '2026-04-10T09:00:00Z',
        end_at: '2026-04-10T10:00:00Z',
        event_reminder_default: {
          mode: 'custom',
          reminder_offsets: [5, 15],
          time_of_day: '09:00',
          repeat_minutes: 60,
        },
      },
    });
    expect(created.statusCode).toBe(201);
    const event = created.json().data;
    await getTestDb()`INSERT INTO calendar_members (calendar_id, user_id, role, accepted_at)
      VALUES (${calendar.id}, ${reader.id}, 'reader', now())`;
    await getTestDb()`INSERT INTO calendar_reminder_subscriptions (calendar_id, user_id, enabled, timezone)
      VALUES (${calendar.id}, ${reader.id}, TRUE, 'America/New_York')`;
    await getTestDb()`INSERT INTO event_permissions (event_id, person_id, visibility, can_edit)
      VALUES (${event.id}, ${reader.id}, 'full', FALSE)`;

    const initial = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${event.id}`,
      headers: readerHeaders,
    });
    expect(initial.json().data).toMatchObject({
      can_edit: false,
      event_reminder_default: {
        mode: 'custom',
        reminder_offsets: [5, 15],
        time_of_day: '09:00',
        repeat_minutes: 60,
      },
      personal_reminder_override: null,
      effective_reminder: { reminder_offsets: [5, 15], timezone: 'America/New_York' },
    });

    const savedOverride = await app.inject({
      method: 'PUT',
      url: `/api/v1/events/${event.id}/calendar-reminder`,
      headers: readerHeaders,
      payload: {
        mode: 'custom',
        reminder_offsets: [30],
        time_of_day: '09:00',
        repeat_minutes: null,
      },
    });
    expect(savedOverride.statusCode).toBe(200);
    const overridden = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${event.id}`,
      headers: readerHeaders,
    });
    expect(overridden.json().data).toMatchObject({
      event_reminder_default: { reminder_offsets: [5, 15] },
      personal_reminder_override: { mode: 'custom', reminder_offsets: [30] },
      effective_reminder: { reminder_offsets: [30] },
    });

    const deniedDefaultChange = await app.inject({
      method: 'PATCH',
      url: `/api/v1/events/${event.id}`,
      headers: readerHeaders,
      payload: {
        event_reminder_default: {
          mode: 'custom',
          reminder_offsets: [60],
          time_of_day: '09:00',
          repeat_minutes: null,
        },
        version: event.version,
      },
    });
    expect(deniedDefaultChange.statusCode).toBe(403);

    const clearedOverride = await app.inject({
      method: 'PUT',
      url: `/api/v1/events/${event.id}/calendar-reminder`,
      headers: readerHeaders,
      payload: { mode: 'inherit' },
    });
    expect(clearedOverride.statusCode).toBe(200);
    const restored = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${event.id}`,
      headers: readerHeaders,
    });
    expect(restored.json().data).toMatchObject({
      personal_reminder_override: null,
      effective_reminder: { reminder_offsets: [5, 15] },
    });
  });

  it('rejects event reminder offsets outside the six supported values or more than three selections', async () => {
    const user = await createTestUser({ username: 'invalid_reminder_rule' });
    const token = await loginAndGetToken(app, user.username, user.password);
    const [calendar] = await getTestDb()<{ id: string }[]>`
      SELECT default_event_calendar_id AS id FROM users WHERE id = ${user.id}
    `;
    const response = await app.inject({
      method: 'POST',
      url: '/api/v1/events',
      headers: { authorization: `Bearer ${token}` },
      payload: {
        calendar_id: calendar.id,
        title: 'Invalid reminder',
        start_at: '2026-04-10T09:00:00Z',
        end_at: '2026-04-10T10:00:00Z',
        event_reminder_default: {
          mode: 'custom',
          reminder_offsets: [5, 15, 30, 60],
          time_of_day: '09:00',
          repeat_minutes: null,
        },
      },
    });
    expect(response.statusCode).toBe(400);
  });

  it('uses the user event-calendar default when calendar_id is omitted', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: `Bearer ${token}` };
    const calendarId = await createCalendar(token, 'Preferred Events');
    const updatedProfile = await app.inject({
      method: 'PATCH',
      url: '/api/v1/users/me',
      headers,
      payload: { default_event_calendar_id: calendarId },
    });
    expect(updatedProfile.statusCode).toBe(200);

    const create = await app.inject({
      method: 'POST',
      url: '/api/v1/events',
      headers,
      payload: {
        title: 'Defaulted event',
        start_at: '2025-06-02T10:00:00Z',
        end_at: '2025-06-02T11:00:00Z',
      },
    });
    expect(create.statusCode).toBe(201);
    expect(create.json().data.calendar_id).toBe(calendarId);
  });

  it('creates and updates an event with label color and url', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const calId = await createCalendar(token, 'Work');

    const create = await app.inject({
      method: 'POST', url: '/api/v1/events',
      headers: { authorization: `Bearer ${token}` },
      payload: {
        calendar_id: calId,
        title: 'Color Event',
        start_at: '2025-06-02T10:00:00Z',
        end_at: '2025-06-02T11:00:00Z',
        label_color: '#FF000080',
        url: 'https://example.com/meeting',
      },
    });
    expect(create.statusCode).toBe(201);
    const createdEvent = JSON.parse(create.body).data;
    expect(createdEvent.visibility).toBe('full');
    expect(createdEvent.can_edit).toBe(true);
    expect(createdEvent.can_manage_permissions).toBe(true);
    expect(createdEvent.private_note).toBe('');
    expect(createdEvent.label_color).toBe('#FF000080');
    expect(createdEvent.url).toBe('https://example.com/meeting');

    const update = await app.inject({
      method: 'PATCH',
      url: `/api/v1/events/${createdEvent.id}`,
      headers: { authorization: `Bearer ${token}` },
      payload: {
        label_color: '#00FF0000',
        url: 'https://example.com/updated',
        version: createdEvent.version,
      },
    });
    expect(update.statusCode).toBe(200);
    const updatedEvent = JSON.parse(update.body).data;
    expect(updatedEvent.visibility).toBe('full');
    expect(updatedEvent.can_edit).toBe(true);
    expect(updatedEvent.label_color).toBe('#00FF0000');
    expect(updatedEvent.url).toBe('https://example.com/updated');
  });

  it('removes label color for every recurring edit scope', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const calendarId = await createCalendar(token, 'Recurring colors');
    const headers = { authorization: `Bearer ${token}` };

    for (const scope of ['this', 'this_and_future', 'all'] as const) {
      const occurrenceStart = '2026-06-09T10:00:00.000Z';
      const create = await app.inject({
        method: 'POST',
        url: '/api/v1/events',
        headers,
        payload: {
          calendar_id: calendarId,
          title: `Remove color ${scope}`,
          start_at: '2026-06-02T10:00:00Z',
          end_at: '2026-06-02T11:00:00Z',
          recurrence_rule: 'FREQ=WEEKLY;COUNT=4',
          label_color: '#FF0000',
        },
      });
      expect(create.statusCode).toBe(201);
      const created = create.json().data;

      const update = await app.inject({
        method: 'PATCH',
        url: `/api/v1/events/${created.id}?scope=${scope}&occurrence_start=${encodeURIComponent(occurrenceStart)}`,
        headers,
        payload: {
          label_color: null,
          version: created.version,
        },
      });

      expect(update.statusCode).toBe(200);
      expect(update.json().data.label_color).toBeNull();
    }
  });

  it('inherits Editor write access unless an explicit event restriction overrides it', async () => {
    const owner = await createTestUser({ username: 'policy_owner' });
    const editor = await createTestUser({ username: 'policy_editor' });
    const ownerToken = await loginAndGetToken(app, owner.username, owner.password);
    const editorToken = await loginAndGetToken(app, editor.username, editor.password);
    const ownerHeaders = { authorization: `Bearer ${ownerToken}` };
    const editorHeaders = { authorization: `Bearer ${editorToken}` };
    const calendarId = await createCalendar(ownerToken, 'Editor calendar');
    const invite = await app.inject({
      method: 'POST', url: `/api/v1/calendars/${calendarId}/invites`, headers: ownerHeaders,
      payload: { username: editor.username, role: 'member' },
    });
    expect(invite.statusCode).toBe(201);
    const inviteId = invite.json().data.id as string;
    const accepted = await app.inject({
      method: 'PATCH', url: `/api/v1/calendars/${calendarId}/invites/${inviteId}`, headers: editorHeaders,
      payload: { action: 'accept' },
    });
    expect(accepted.statusCode).toBe(200);

    const created = await app.inject({
      method: 'POST', url: '/api/v1/events', headers: ownerHeaders,
      payload: { calendar_id: calendarId, title: 'Inherited edit', start_at: '2026-01-01T10:00:00Z', end_at: '2026-01-01T11:00:00Z' },
    });
    expect(created.statusCode).toBe(201);
    const eventId = created.json().data.id as string;
    const inherited = await app.inject({ method: 'GET', url: `/api/v1/events/${eventId}`, headers: editorHeaders });
    expect(inherited.json().data.can_edit).toBe(true);

    const readOnly = await app.inject({
      method: 'PUT', url: `/api/v1/events/${eventId}/permissions`, headers: ownerHeaders,
      payload: { person_id: editor.id, visibility: 'full', can_edit: false },
    });
    expect(readOnly.statusCode).toBe(200);
    const restricted = await app.inject({ method: 'GET', url: `/api/v1/events/${eventId}`, headers: editorHeaders });
    expect(restricted.json().data).toMatchObject({ visibility: 'full', can_edit: false });
    const deniedUpdate = await app.inject({
      method: 'PATCH', url: `/api/v1/events/${eventId}`, headers: editorHeaders,
      payload: { title: 'Should be denied', version: restricted.json().data.version },
    });
    expect(deniedUpdate.statusCode).toBe(403);

    const cleared = await app.inject({
      method: 'PUT', url: `/api/v1/events/${eventId}/permissions`, headers: ownerHeaders,
      payload: { person_id: editor.id, visibility: null, can_edit: null },
    });
    expect(cleared.statusCode).toBe(200);
    const inheritedAgain = await app.inject({ method: 'GET', url: `/api/v1/events/${eventId}`, headers: editorHeaders });
    expect(inheritedAgain.json().data.can_edit).toBe(true);
  });

  it('migration preserves legacy false event permissions as explicit read-only restrictions', async () => {
    const sql = getTestDb();
    const user = await createTestUser({ username: 'legacy_policy' });
    const [calendar] = await sql<{ id: string }[]>`SELECT default_event_calendar_id AS id FROM users WHERE id = ${user.id}`;
    const [event] = await sql<{ id: string }[]>`
      INSERT INTO events (calendar_id, created_by, title, start_at, end_at)
      VALUES (${calendar.id}, ${user.id}, 'Legacy restriction', '2026-01-01T10:00:00Z', '2026-01-01T11:00:00Z')
      RETURNING id
    `;
    await sql`ALTER TABLE event_permissions ALTER COLUMN can_edit SET DEFAULT FALSE`;
    await sql`ALTER TABLE event_permissions ALTER COLUMN can_edit SET NOT NULL`;
    await sql`INSERT INTO event_permissions (event_id, person_id, can_edit) VALUES (${event.id}, ${user.id}, FALSE)`;

    const migration = fs.readFileSync(path.resolve(process.cwd(), 'src/db/migrations/018_calendar_event_permissions.sql'), 'utf8');
    await sql.unsafe(migration.split('-- down:')[0].replace('-- up:', ''));

    const [permission] = await sql<{ can_edit: boolean | null }[]>`
      SELECT can_edit FROM event_permissions WHERE event_id = ${event.id} AND person_id = ${user.id}
    `;
    const [column] = await sql<{ is_nullable: string; column_default: string | null }[]>`
      SELECT is_nullable, column_default FROM information_schema.columns
      WHERE table_schema = 'public' AND table_name = 'event_permissions' AND column_name = 'can_edit'
    `;
    expect(permission.can_edit).toBe(false);
    expect(column).toMatchObject({ is_nullable: 'YES', column_default: null });
  });

  it('migration assigns the original slot to a uniquely identifiable moved legacy override', async () => {
    const sql = getTestDb();
    const user = await createTestUser();
    const [calendar] = await sql<{ id: string }[]>`
      SELECT default_event_calendar_id AS id FROM users WHERE id = ${user.id}
    `;
    const originalStart = '2026-08-10T10:00:00Z';
    const [master] = await sql<{ id: string }[]>`
      INSERT INTO events (
        calendar_id, created_by, title, start_at, end_at,
        recurrence_rule, recurrence_exceptions, recurrence_series_id
      )
      VALUES (
        ${calendar.id}, ${user.id}, 'Legacy moved series',
        '2026-08-03T10:00:00Z', '2026-08-03T11:00:00Z',
        'FREQ=WEEKLY', ARRAY[${originalStart}::timestamptz], NULL
      )
      RETURNING id
    `;
    const [override] = await sql<{ id: string }[]>`
      INSERT INTO events (
        calendar_id, created_by, parent_event_id, title, start_at, end_at
      )
      VALUES (
        ${calendar.id}, ${user.id}, ${master.id}, 'Moved occurrence',
        '2026-08-11T10:00:00Z', '2026-08-11T11:00:00Z'
      )
      RETURNING id
    `;

    const migration = fs.readFileSync(
      path.resolve(process.cwd(), 'src/db/migrations/023_event_occurrence_identity.sql'),
      'utf8',
    );
    await sql.unsafe(migration.split('-- down:')[0].replace('-- up:', ''));

    const [migratedMaster] = await sql<{ recurrence_series_id: string }[]>`
      SELECT recurrence_series_id FROM events WHERE id = ${master.id}
    `;
    const [migratedOverride] = await sql<{
      recurrence_series_id: string;
      occurrence_start: Date;
    }[]>`
      SELECT recurrence_series_id, occurrence_start FROM events WHERE id = ${override.id}
    `;
    expect(migratedMaster.recurrence_series_id).toBe(master.id);
    expect(migratedOverride.recurrence_series_id).toBe(master.id);
    expect(migratedOverride.occurrence_start.toISOString()).toBe('2026-08-10T10:00:00.000Z');
  });

  it.each(['example.com/meeting', '  example.com/family gathering  ', 'htps://example.com', 'https://'])
  ('stores event URL text without format validation: %s', async (url) => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: `Bearer ${token}` };
    const calendarId = await createCalendar(token, 'URL storage');
    const create = await app.inject({
      method: 'POST', url: '/api/v1/events', headers,
      payload: {
        calendar_id: calendarId, title: 'Plain URL text',
        start_at: '2026-10-21T10:00:00Z', end_at: '2026-10-21T11:00:00Z', url,
      },
    });
    expect(create.statusCode).toBe(201);
    expect(create.json().data.url).toBe(url);
    const event = create.json().data;
    const updatedUrl = `${url}/updated`;
    const update = await app.inject({
      method: 'PATCH', url: `/api/v1/events/${event.id}`, headers,
      payload: { version: event.version, url: updatedUrl },
    });
    expect(update.statusCode).toBe(200);
    expect(update.json().data.url).toBe(updatedUrl);
    const reload = await app.inject({ method: 'GET', url: `/api/v1/events/${event.id}`, headers });
    expect(reload.statusCode).toBe(200);
    expect(reload.json().data.url).toBe(updatedUrl);
  });

  it('rejects invalid label color', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const calId = await createCalendar(token, 'Work');

    const create = await app.inject({
      method: 'POST', url: '/api/v1/events',
      headers: { authorization: `Bearer ${token}` },
      payload: {
        calendar_id: calId,
        title: 'Invalid Color Event',
        start_at: '2025-06-03T10:00:00Z',
        end_at: '2025-06-03T11:00:00Z',
        label_color: 'notacolor',
      },
    });
    expect(create.statusCode).toBe(400);
  });

  it('creates an event with reminder_offsets', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const calId = await createCalendar(token, 'Work');

    const create = await app.inject({
      method: 'POST', url: '/api/v1/events',
      headers: { authorization: `Bearer ${token}` },
      payload: {
        calendar_id: calId,
        title: 'Reminder Event',
        start_at: '2025-06-05T09:00:00Z',
        end_at: '2025-06-05T10:00:00Z',
        reminder_offsets: [15, 60],
      },
    });
    expect(create.statusCode).toBe(201);
    expect(JSON.parse(create.body).data.id).toBeDefined();
  });

  it('rejects reminder_offsets with more than 3 entries', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const calId = await createCalendar(token, 'Work');

    const create = await app.inject({
      method: 'POST', url: '/api/v1/events',
      headers: { authorization: `Bearer ${token}` },
      payload: {
        calendar_id: calId,
        title: 'Too Many Reminders',
        start_at: '2025-06-05T09:00:00Z',
        end_at: '2025-06-05T10:00:00Z',
        reminder_offsets: [5, 15, 30, 60],
      },
    });
    expect(create.statusCode).toBe(400);
  });

  it('creates and retrieves an event', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const calId = await createCalendar(token, 'Work');

    const create = await app.inject({
      method: 'POST', url: '/api/v1/events',
      headers: { authorization: `Bearer ${token}` },
      payload: {
        calendar_id: calId,
        title: 'Team Meeting',
        start_at: '2025-06-01T10:00:00Z',
        end_at: '2025-06-01T11:00:00Z',
      },
    });
    expect(create.statusCode).toBe(201);
    const eventId = JSON.parse(create.body).data.id;

    const get = await app.inject({
      method: 'GET', url: `/api/v1/events/${eventId}`,
      headers: { authorization: `Bearer ${token}` },
    });
    expect(get.statusCode).toBe(200);
    expect(JSON.parse(get.body).data.title).toBe('Team Meeting');
  });

  it('returns the original event when an idempotent create request is retried', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: `Bearer ${token}` };
    const calId = await createCalendar(token, 'Offline creates');
    const payload = {
      client_request_id: '92766e2d-3d12-4e31-bd49-0c49246b7cdd',
      calendar_id: calId,
      title: 'Retry-safe event',
      start_at: '2026-06-02T10:00:00Z',
      end_at: '2026-06-02T11:00:00Z',
    };

    const first = await app.inject({ method: 'POST', url: '/api/v1/events', headers, payload });
    const retry = await app.inject({ method: 'POST', url: '/api/v1/events', headers, payload });

    expect(first.statusCode).toBe(201);
    expect(retry.statusCode).toBe(201);
    expect(retry.json().data.id).toBe(first.json().data.id);
  });

  it('creates attendee-free events on their calendar but excludes them from attendee filters', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: `Bearer ${token}` };
    const calendarId = await createCalendar(token, 'Work');
    const start = '2025-06-01T10:00:00Z';
    const end = '2025-06-01T11:00:00Z';

    const create = await app.inject({
      method: 'POST',
      url: '/api/v1/events',
      headers,
      payload: {
        calendar_id: calendarId,
        title: 'Focus time',
        start_at: start,
        end_at: end,
        participant_ids: [],
      },
    });
    expect(create.statusCode).toBe(201);
    const eventId = create.json().data.id;

    const attendees = await app.inject({
      method: 'GET',
      url: `/api/v1/events/${eventId}/attendees`,
      headers,
    });
    expect(attendees.statusCode).toBe(200);
    expect(attendees.json().data).toEqual([]);

    const calendarEvents = await app.inject({
      method: 'GET',
      url: `/api/v1/events?calendar_id=${calendarId}&start=${encodeURIComponent(start)}&end=${encodeURIComponent(end)}`,
      headers,
    });
    expect(calendarEvents.statusCode).toBe(200);
    expect(calendarEvents.json().data.map((event: { id: string }) => event.id)).toContain(eventId);

    const people = await app.inject({ method: 'GET', url: '/api/v1/people', headers });
    const creatorPerson = people.json().data.find((person: { user_id: string }) => person.user_id === user.id);
    expect(creatorPerson).toBeDefined();
    const filteredEvents = await app.inject({
      method: 'GET',
      url: `/api/v1/events/people?person_ids=${creatorPerson.id}&start=${encodeURIComponent(start)}&end=${encodeURIComponent(end)}&match=any`,
      headers,
    });
    expect(filteredEvents.statusCode).toBe(200);
    expect(filteredEvents.json().data.map((event: { id: string }) => event.id)).not.toContain(eventId);
  });

  it('removes an attendee after a scoped event update', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: `Bearer ${token}` };
    const calendarId = await createCalendar(token, 'Work');
    const start = '2026-10-21T00:00:00Z';
    const create = await app.inject({
      method: 'POST',
      url: '/api/v1/events',
      headers,
      payload: {
        calendar_id: calendarId,
        title: 'Attendee removal',
        start_at: start,
        end_at: '2026-10-22T00:00:00Z',
        all_day: true,
      },
    });
    expect(create.statusCode).toBe(201);
    const event = create.json().data;
    const attendeesBefore = await app.inject({
      method: 'GET', url: `/api/v1/events/${event.id}/attendees`, headers,
    });
    expect(attendeesBefore.statusCode).toBe(200);
    expect(attendeesBefore.json().data).toHaveLength(1);

    const update = await app.inject({
      method: 'PATCH',
      url: `/api/v1/events/${event.id}?scope=this&occurrence_start=${encodeURIComponent(start)}`,
      headers,
      payload: { attendee_group_id: null, version: event.version },
    });
    expect(update.statusCode).toBe(200);
    expect(update.json().data.version).toBe(event.version + 1);
    expect(update.json().data.attendee_group_id).toBeNull();

    const remove = await app.inject({
      method: 'DELETE',
      url: `/api/v1/events/${event.id}/attendees/${attendeesBefore.json().data[0].user_id}`,
      headers,
    });
    expect(remove.statusCode).toBe(200);

    const attendeesAfter = await app.inject({
      method: 'GET', url: `/api/v1/events/${event.id}/attendees`, headers,
    });
    expect(attendeesAfter.statusCode).toBe(200);
    expect(attendeesAfter.json().data).toEqual([]);
  });

  it('returns 409 on version conflict', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const calId = await createCalendar(token, 'Work');

    const create = await app.inject({
      method: 'POST', url: '/api/v1/events',
      headers: { authorization: `Bearer ${token}` },
      payload: { calendar_id: calId, title: 'Test', start_at: '2025-06-01T10:00:00Z', end_at: '2025-06-01T11:00:00Z' },
    });
    const event = JSON.parse(create.body).data;

    await app.inject({
      method: 'PATCH', url: `/api/v1/events/${event.id}`,
      headers: { authorization: `Bearer ${token}` },
      payload: { title: 'Updated', version: event.version },
    });

    const conflict = await app.inject({
      method: 'PATCH', url: `/api/v1/events/${event.id}`,
      headers: { authorization: `Bearer ${token}` },
      payload: { title: 'Stale Update', version: event.version },
    });
    expect(conflict.statusCode).toBe(409);
    const body = JSON.parse(conflict.body);
    expect(body.error.code).toBe('CONFLICT');
    expect(body.error.details.your_changes).toBeDefined();
    expect(body.error.details.current_server_state).toBeDefined();
  });

  it('rejects stale versioned event deletes and accepts the current version', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: `Bearer ${token}` };
    const calId = await createCalendar(token, 'Work');
    const create = await app.inject({
      method: 'POST',
      url: '/api/v1/events',
      headers,
      payload: {
        calendar_id: calId,
        title: 'Versioned delete',
        start_at: '2026-05-01T10:00:00Z',
        end_at: '2026-05-01T11:00:00Z',
      },
    });
    const event = create.json().data;
    const update = await app.inject({
      method: 'PATCH',
      url: `/api/v1/events/${event.id}`,
      headers,
      payload: { title: 'Updated before delete', version: event.version },
    });
    const currentVersion = update.json().data.version;

    const staleDelete = await app.inject({
      method: 'DELETE',
      url: `/api/v1/events/${event.id}?version=${event.version}`,
      headers,
    });
    expect(staleDelete.statusCode).toBe(409);
    expect(staleDelete.json().error.code).toBe('CONFLICT');
    expect(staleDelete.json().error.details.current_server_state.version).toBe(currentVersion);

    const currentDelete = await app.inject({
      method: 'DELETE',
      url: `/api/v1/events/${event.id}?version=${currentVersion}`,
      headers,
    });
    expect(currentDelete.statusCode).toBe(200);
  });

  it('rejects stale deletes of a recurring occurrence', async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: `Bearer ${token}` };
    const calId = await createCalendar(token, 'Recurring deletes');
    const create = await app.inject({
      method: 'POST',
      url: '/api/v1/events',
      headers,
      payload: {
        calendar_id: calId,
        title: 'Recurring event',
        start_at: '2026-06-03T10:00:00Z',
        end_at: '2026-06-03T11:00:00Z',
        recurrence_rule: 'FREQ=DAILY',
      },
    });
    const event = create.json().data;
    await app.inject({
      method: 'PATCH',
      url: `/api/v1/events/${event.id}`,
      headers,
      payload: { title: 'Updated series', version: event.version },
    });

    const staleDelete = await app.inject({
      method: 'DELETE',
      url: `/api/v1/events/${event.id}?scope=this&occurrence_start=2026-06-04T10%3A00%3A00Z&version=${event.version}`,
      headers,
    });

    expect(staleDelete.statusCode).toBe(409);
    expect(staleDelete.json().error.code).toBe('CONFLICT');
  });
});


describe("Event reminders, attendees, and scoped optimistic locking", () => {
  it("round-trips reminder offsets and rejects an invalid event range before persistence", async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const calId = await createCalendar(token, "Work");

    const invalid = await app.inject({
      method: "POST",
      url: "/api/v1/events",
      headers: { authorization: ["Bearer", token].join(" ") },
      payload: {
        calendar_id: calId,
        title: "Invalid range",
        start_at: "2026-07-01T10:00:00Z",
        end_at: "2026-07-01T10:00:00Z",
      },
    });
    expect(invalid.statusCode).toBe(400);

    const created = await app.inject({
      method: "POST",
      url: "/api/v1/events",
      headers: { authorization: ["Bearer", token].join(" ") },
      payload: {
        calendar_id: calId,
        title: "Reminder response",
        start_at: "2026-07-02T10:00:00Z",
        end_at: "2026-07-02T11:00:00Z",
        reminder_offsets: [60, 15],
      },
    });
    expect(created.statusCode).toBe(201);
    const event = JSON.parse(created.body).data;
    expect(event.reminder_offsets).toEqual([15, 60]);

    const fetched = await app.inject({
      method: "GET",
      url: `/api/v1/events/${event.id}`,
      headers: { authorization: ["Bearer", token].join(" ") },
    });
    expect(JSON.parse(fetched.body).data.reminder_offsets).toEqual([15, 60]);
  });

  it("lists attendees and only allows accepted calendar members to be added", async () => {
    const owner = await createTestUser();
    const member = await createTestUser();
    const outsider = await createTestUser();
    const ownerToken = await loginAndGetToken(app, owner.username, owner.password);
    const memberToken = await loginAndGetToken(app, member.username, member.password);
    const outsiderToken = await loginAndGetToken(app, outsider.username, outsider.password);
    const calId = await createCalendar(ownerToken, "Family");
    const eventResponse = await app.inject({
      method: "POST",
      url: "/api/v1/events",
      headers: { authorization: ["Bearer", ownerToken].join(" ") },
      payload: {
        calendar_id: calId,
        title: "Attendee event",
        start_at: "2026-07-03T10:00:00Z",
        end_at: "2026-07-03T11:00:00Z",
      },
    });
    const eventId = JSON.parse(eventResponse.body).data.id;

    const invite = await app.inject({
      method: "POST",
      url: `/api/v1/calendars/${calId}/invites`,
      headers: { authorization: ["Bearer", ownerToken].join(" ") },
      payload: { username: member.username },
    });
    const inviteId = JSON.parse(invite.body).data.id;

    const pendingAdd = await app.inject({
      method: "POST",
      url: `/api/v1/events/${eventId}/attendees`,
      headers: { authorization: ["Bearer", ownerToken].join(" ") },
      payload: { user_id: member.id },
    });
    expect(pendingAdd.statusCode).toBe(404);

    await app.inject({
      method: "PATCH",
      url: `/api/v1/calendars/${calId}/invites/${inviteId}`,
      headers: { authorization: ["Bearer", memberToken].join(" ") },
      payload: { action: "accept" },
    });
    const added = await app.inject({
      method: "POST",
      url: `/api/v1/events/${eventId}/attendees`,
      headers: { authorization: ["Bearer", ownerToken].join(" ") },
      payload: { user_id: member.id },
    });
    expect(added.statusCode).toBe(201);
    expect(added.json().data.is_optional).toBe(false);

    const list = await app.inject({
      method: "GET",
      url: `/api/v1/events/${eventId}/attendees`,
      headers: { authorization: ["Bearer", ownerToken].join(" ") },
    });
    expect(list.statusCode).toBe(200);
    expect(JSON.parse(list.body).data).toEqual(expect.arrayContaining([
      expect.objectContaining({ user_id: member.id, response_status: "pending", is_optional: false }),
      expect.objectContaining({ user_id: owner.id, response_status: "accepted" }),
    ]));

    const ownResponse = await app.inject({
      method: "PATCH",
      url: `/api/v1/events/${eventId}/attendees/me`,
      headers: { authorization: ["Bearer", memberToken].join(" ") },
      payload: { response_status: "accepted" },
    });
    expect(ownResponse.statusCode).toBe(200);

    const removed = await app.inject({
      method: "DELETE",
      url: `/api/v1/events/${eventId}/attendees/${member.id}`,
      headers: { authorization: ["Bearer", ownerToken].join(" ") },
    });
    expect(removed.statusCode).toBe(200);
    const remaining = await app.inject({
      method: "GET",
      url: `/api/v1/events/${eventId}/attendees`,
      headers: { authorization: ["Bearer", ownerToken].join(" ") },
    });
    expect(JSON.parse(remaining.body).data).not.toEqual(expect.arrayContaining([
      expect.objectContaining({ user_id: member.id }),
    ]));

    const forbiddenRemove = await app.inject({
      method: "DELETE",
      url: `/api/v1/events/${eventId}/attendees/${owner.id}`,
      headers: { authorization: ["Bearer", outsiderToken].join(" ") },
    });
    expect(forbiddenRemove.statusCode).toBe(404);

    const forbidden = await app.inject({
      method: "GET",
      url: `/api/v1/events/${eventId}/attendees`,
      headers: { authorization: ["Bearer", outsiderToken].join(" ") },
    });
    expect(forbidden.statusCode).toBe(404);
  });

  it("defaults invitees to required and lets event editors mark them optional", async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: ["Bearer", token].join(" ") };
    const calId = await createCalendar(token, "Optional attendees");
    const created = await app.inject({
      method: "POST",
      url: "/api/v1/events",
      headers,
      payload: {
        calendar_id: calId,
        title: "Optional attendee event",
        start_at: "2026-07-04T10:00:00Z",
        end_at: "2026-07-04T11:00:00Z",
        participant_ids: [user.id],
      },
    });
    expect(created.statusCode).toBe(201);
    const event = created.json().data;
    const initialAttendees = await app.inject({
      method: "GET",
      url: `/api/v1/events/${event.id}/attendees`,
      headers,
    });
    expect(initialAttendees.json().data).toEqual(expect.arrayContaining([
      expect.objectContaining({ user_id: user.id, is_optional: false, response_status: "accepted" }),
    ]));

    const requiredUpdate = await app.inject({
      method: "PATCH",
      url: `/api/v1/events/${event.id}`,
      headers,
      payload: { optional_attendee_ids: [user.id], version: event.version },
    });
    expect(requiredUpdate.statusCode).toBe(200);
    const markedRequired = await app.inject({
      method: "GET",
      url: `/api/v1/events/${event.id}/attendees`,
      headers,
    });
    expect(markedRequired.json().data).toEqual(expect.arrayContaining([
      expect.objectContaining({ user_id: user.id, is_optional: true }),
    ]));

    const optionalUpdate = await app.inject({
      method: "PATCH",
      url: `/api/v1/events/${event.id}/attendees/${user.id}`,
      headers,
      payload: { is_optional: false },
    });
    expect(optionalUpdate.statusCode).toBe(200);
    const rsvp = await app.inject({
      method: "PATCH",
      url: `/api/v1/events/${event.id}/attendees/me`,
      headers,
      payload: { response_status: "tentative" },
    });
    expect(rsvp.statusCode).toBe(200);
    expect(rsvp.json().data).toMatchObject({ is_optional: false, response_status: "tentative" });
  });

  it("returns a conflict for a stale scoped recurring event edit", async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const calId = await createCalendar(token, "Recurring");
    const created = await app.inject({
      method: "POST",
      url: "/api/v1/events",
      headers: { authorization: ["Bearer", token].join(" ") },
      payload: {
        calendar_id: calId,
        title: "Daily standup",
        start_at: "2026-07-10T10:00:00Z",
        end_at: "2026-07-10T11:00:00Z",
        recurrence_rule: "FREQ=DAILY",
      },
    });
    const event = JSON.parse(created.body).data;
    const query = "scope=this&occurrence_start=2026-07-11T10%3A00%3A00.000Z";

    const first = await app.inject({
      method: "PATCH",
      url: `/api/v1/events/${event.id}?${query}`,
      headers: { authorization: ["Bearer", token].join(" ") },
      payload: { title: "Changed once", version: event.version },
    });
    expect(first.statusCode).toBe(200);

    const stale = await app.inject({
      method: "PATCH",
      url: `/api/v1/events/${event.id}?${query}`,
      headers: { authorization: ["Bearer", token].join(" ") },
      payload: { title: "Stale change", version: event.version },
    });
    expect(stale.statusCode).toBe(409);
  });

  it("acknowledges a repeated scope=this write without creating a second override", async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: ["Bearer", token].join(" ") };
    const calId = await createCalendar(token, "Scoped retry");
    const created = await app.inject({
      method: "POST",
      url: "/api/v1/events",
      headers,
      payload: {
        calendar_id: calId,
        title: "Daily standup",
        start_at: "2026-08-03T10:00:00Z",
        end_at: "2026-08-03T11:00:00Z",
        recurrence_rule: "FREQ=DAILY",
      },
    });
    const master = created.json().data;
    const occurrence = "2026-08-04T10:00:00Z";
    const url = `/api/v1/events/${master.id}?scope=this&occurrence_start=${encodeURIComponent(occurrence)}`;
    const payload = { title: "One occurrence", version: master.version };

    const first = await app.inject({ method: "PATCH", url, headers, payload });
    const retry = await app.inject({ method: "PATCH", url, headers, payload });

    expect(first.statusCode).toBe(200);
    expect(first.json().data).toMatchObject({
      parent_event_id: master.id,
      occurrence_start: "2026-08-04T10:00:00.000Z",
      recurrence_series_id: master.id,
      version: 1,
      series_version: master.version + 1,
    });
    expect(retry.statusCode).toBe(200);
    expect(retry.json().data.id).toBe(first.json().data.id);
    const [count] = await getTestDb()< { count: string }[]>`
      SELECT count(*)::text AS count
      FROM events
      WHERE recurrence_series_id = ${master.id}
        AND occurrence_start = ${occurrence}
        AND deleted_at IS NULL
    `;
    expect(count.count).toBe("1");

    const nextOccurrence = await app.inject({
      method: "GET",
      url: `/api/v1/events?calendar_id=${calId}&start=2026-08-05T00%3A00%3A00Z&end=2026-08-06T00%3A00%3A00Z`,
      headers,
    });
    expect(nextOccurrence.json().data).toEqual(expect.arrayContaining([
      expect.objectContaining({
        id: master.id,
        start_at: "2026-08-05T10:00:00.000Z",
        occurrence_start: "2026-08-05T10:00:00.000Z",
      }),
    ]));
  });

  it("merges independent stale event fields and preserves same-field conflicts", async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: ["Bearer", token].join(" ") };
    const calId = await createCalendar(token, "Field merge");
    const created = await app.inject({
      method: "POST",
      url: "/api/v1/events",
      headers,
      payload: {
        calendar_id: calId,
        title: "Original title",
        location: "Original room",
        start_at: "2026-08-05T10:00:00Z",
        end_at: "2026-08-05T11:00:00Z",
      },
    });
    const original = created.json().data;
    const serverChange = await app.inject({
      method: "PATCH",
      url: `/api/v1/events/${original.id}`,
      headers,
      payload: { location: "Server room", version: original.version },
    });
    expect(serverChange.statusCode).toBe(200);

    const merged = await app.inject({
      method: "PATCH",
      url: `/api/v1/events/${original.id}`,
      headers,
      payload: {
        title: "Local title",
        version: original.version,
        base_values: { title: original.title },
      },
    });
    expect(merged.statusCode).toBe(200);
    expect(merged.json().data).toMatchObject({ title: "Local title", location: "Server room" });

    const conflicting = await app.inject({
      method: "PATCH",
      url: `/api/v1/events/${original.id}`,
      headers,
      payload: {
        title: "Another local title",
        version: original.version,
        base_values: { title: original.title },
      },
    });
    expect(conflicting.statusCode).toBe(409);
    expect(conflicting.json().error.details).toMatchObject({
      reason: "field_conflict",
      conflicting_fields: ["title"],
    });
  });

  it("follows a moved occurrence and retains its original identity", async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: ["Bearer", token].join(" ") };
    const calId = await createCalendar(token, "Moved occurrence");
    const created = await app.inject({
      method: "POST",
      url: "/api/v1/events",
      headers,
      payload: {
        calendar_id: calId,
        title: "Original title",
        start_at: "2026-08-10T10:00:00Z",
        end_at: "2026-08-10T11:00:00Z",
        recurrence_rule: "FREQ=DAILY",
      },
    });
    const master = created.json().data;
    const occurrence = "2026-08-11T10:00:00Z";
    const url = `/api/v1/events/${master.id}?scope=this&occurrence_start=${encodeURIComponent(occurrence)}`;
    const moved = await app.inject({
      method: "PATCH",
      url,
      headers,
      payload: {
        start_at: "2026-08-12T10:00:00Z",
        end_at: "2026-08-12T11:00:00Z",
        version: master.version,
      },
    });
    expect(moved.statusCode).toBe(200);

    const titleEdit = await app.inject({
      method: "PATCH",
      url,
      headers,
      payload: {
        title: "Title follows the occurrence",
        version: master.version,
        base_values: { title: master.title },
      },
    });
    expect(titleEdit.statusCode).toBe(200);
    expect(titleEdit.json().data).toMatchObject({
      id: moved.json().data.id,
      start_at: "2026-08-12T10:00:00.000Z",
      occurrence_start: "2026-08-11T10:00:00.000Z",
      title: "Title follows the occurrence",
    });

    const listed = await app.inject({
      method: "GET",
      url: `/api/v1/events?calendar_id=${calId}&start=2026-08-11T00%3A00%3A00Z&end=2026-08-13T00%3A00%3A00Z`,
      headers,
    });
    expect(listed.statusCode).toBe(200);
    const family = listed.json().data.filter((event: { recurrence_series_id: string }) =>
      event.recurrence_series_id === master.id);
    expect(family.filter((event: { id: string }) => event.id === moved.json().data.id)).toHaveLength(1);
    expect(family.some((event: { start_at: string }) =>
      new Date(event.start_at).getTime() === new Date(occurrence).getTime())).toBe(false);

    const oldSlot = await app.inject({
      method: "GET",
      url: `/api/v1/events?calendar_id=${calId}&start=2026-08-11T00%3A00%3A00Z&end=2026-08-12T00%3A00%3A00Z`,
      headers,
    });
    expect(oldSlot.statusCode).toBe(200);
    expect(oldSlot.json().data.filter((event: { recurrence_series_id: string }) =>
      event.recurrence_series_id === master.id)).toEqual([]);

    const movedSlot = await app.inject({
      method: "GET",
      url: `/api/v1/events?calendar_id=${calId}&start=2026-08-12T00%3A00%3A00Z&end=2026-08-13T00%3A00%3A00Z`,
      headers,
    });
    expect(movedSlot.json().data).toEqual(expect.arrayContaining([
      expect.objectContaining({
        id: moved.json().data.id,
        occurrence_start: "2026-08-11T10:00:00.000Z",
      }),
    ]));

    const deleteMoved = await app.inject({
      method: "DELETE",
      url: `/api/v1/events/${master.id}?scope=this&occurrence_start=${encodeURIComponent(occurrence)}&version=${moved.json().data.series_version}`,
      headers,
    });
    expect(deleteMoved.statusCode).toBe(200);
    const afterDelete = await app.inject({
      method: "GET",
      url: `/api/v1/events?calendar_id=${calId}&start=2026-08-12T00%3A00%3A00Z&end=2026-08-13T00%3A00%3A00Z`,
      headers,
    });
    expect(afterDelete.json().data.filter((event: { id: string }) =>
      event.id === moved.json().data.id)).toEqual([]);
  });

  it("reports a deleted occurrence instead of recreating it from a stale edit", async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: ["Bearer", token].join(" ") };
    const calId = await createCalendar(token, "Deleted occurrence");
    const created = await app.inject({
      method: "POST",
      url: "/api/v1/events",
      headers,
      payload: {
        calendar_id: calId,
        title: "Disposable occurrence",
        start_at: "2026-08-20T10:00:00Z",
        end_at: "2026-08-20T11:00:00Z",
        recurrence_rule: "FREQ=DAILY",
      },
    });
    const master = created.json().data;
    const occurrence = "2026-08-21T10:00:00Z";
    const deleted = await app.inject({
      method: "DELETE",
      url: `/api/v1/events/${master.id}?scope=this&occurrence_start=${encodeURIComponent(occurrence)}&version=${master.version}`,
      headers,
    });
    expect(deleted.statusCode).toBe(200);

    const staleEdit = await app.inject({
      method: "PATCH",
      url: `/api/v1/events/${master.id}?scope=this&occurrence_start=${encodeURIComponent(occurrence)}`,
      headers,
      payload: {
        title: "Do not restore",
        version: master.version,
        base_values: { title: master.title },
      },
    });
    expect(staleEdit.statusCode).toBe(409);
    expect(staleEdit.json().error.details).toMatchObject({
      reason: "target_deleted",
      occurrence_start: "2026-08-21T10:00:00.000Z",
    });
  });

  it("reports a repeated delete of a deleted event as target_deleted to editors only", async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: ["Bearer", token].join(" ") };
    const outsider = await createTestUser();
    const outsiderToken = await loginAndGetToken(app, outsider.username, outsider.password);
    const calId = await createCalendar(token, "Repeated delete");
    const created = await app.inject({
      method: "POST",
      url: "/api/v1/events",
      headers,
      payload: {
        calendar_id: calId,
        title: "Delete twice",
        start_at: "2026-08-20T10:00:00Z",
        end_at: "2026-08-20T11:00:00Z",
      },
    });
    const event = created.json().data;
    const url = `/api/v1/events/${event.id}?version=${event.version}`;
    expect((await app.inject({ method: "DELETE", url, headers })).statusCode).toBe(200);

    const repeated = await app.inject({ method: "DELETE", url, headers });
    expect(repeated.statusCode).toBe(409);
    expect(repeated.json().error).toMatchObject({
      code: "CONFLICT",
      details: { reason: "target_deleted", current_server_state: { id: event.id } },
    });
    expect(repeated.json().error.details.current_server_state.deleted_at).not.toBeNull();

    const unauthorized = await app.inject({
      method: "DELETE",
      url,
      headers: { authorization: ["Bearer", outsiderToken].join(" ") },
    });
    expect(unauthorized.statusCode).toBe(403);
    const unknown = await app.inject({
      method: "DELETE",
      url: "/api/v1/events/00000000-0000-4000-8000-000000000000",
      headers,
    });
    expect(unknown.statusCode).toBe(404);
  });

  it("merges an occurrence title after an independent recurrence-rule change", async () => {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: ["Bearer", token].join(" ") };
    const calId = await createCalendar(token, "Rule merge");
    const created = await app.inject({
      method: "POST",
      url: "/api/v1/events",
      headers,
      payload: {
        calendar_id: calId,
        title: "Rule target",
        start_at: "2026-09-01T10:00:00Z",
        end_at: "2026-09-01T11:00:00Z",
        recurrence_rule: "FREQ=DAILY",
      },
    });
    const master = created.json().data;
    const ruleChange = await app.inject({
      method: "PATCH",
      url: `/api/v1/events/${master.id}?scope=all`,
      headers,
      payload: { recurrence_rule: "FREQ=WEEKLY", version: master.version },
    });
    expect(ruleChange.statusCode).toBe(200);

    const titleEdit = await app.inject({
      method: "PATCH",
      url: `/api/v1/events/${master.id}?scope=this&occurrence_start=${encodeURIComponent(master.start_at)}`,
      headers,
      payload: {
        title: "Merged title",
        version: master.version,
        base_values: { title: master.title },
      },
    });
    expect(titleEdit.statusCode).toBe(200);
    expect(titleEdit.json().data).toMatchObject({
      title: "Merged title",
      series_version: ruleChange.json().data.version + 1,
    });
    const reloaded = await app.inject({
      method: "GET",
      url: `/api/v1/events/${master.id}`,
      headers,
    });
    expect(reloaded.json().data.recurrence_rule).toBe("FREQ=WEEKLY");
  });
});

describe("Recurring series edits keep scoped field changes (#270)", () => {
  type Row = { start_at: string; title: string; location: string | null; url: string | null };

  async function setup() {
    const user = await createTestUser();
    const token = await loginAndGetToken(app, user.username, user.password);
    const headers = { authorization: ["Bearer", token].join(" ") };
    const calendarId = await createCalendar(token, "Series");
    const created = await app.inject({
      method: "POST",
      url: "/api/v1/events",
      headers,
      payload: {
        calendar_id: calendarId,
        title: "Weekly",
        start_at: "2026-09-01T10:00:00.000Z",
        end_at: "2026-09-01T11:00:00.000Z",
        recurrence_rule: "FREQ=WEEKLY",
        location: "Old room",
        url: "https://old.example",
      },
    });
    const master = created.json().data;
    return { headers, calendarId, master };
  }

  // Android sends its complete form; base_values are the values of the opened occurrence.
  function androidPayload(event: Record<string, unknown>, startAt: string, version: number, changes: Record<string, unknown>) {
    const endAt = new Date(new Date(startAt).getTime() + 3_600_000).toISOString();
    const base = {
      calendar_id: event.calendar_id, title: event.title, description: event.description ?? null,
      start_at: startAt, end_at: endAt, all_day: event.all_day, location: event.location ?? null,
      url: event.url ?? null, label_color: event.label_color ?? null, recurrence_rule: event.recurrence_rule ?? null,
      recurrence_until: null, reminder_offsets: [], pinned: event.pinned, status: event.status,
      attendee_group_id: event.attendee_group_id ?? null,
    };
    return { ...base, ...changes, version, base_values: base };
  }

  async function editOccurrenceTitle(headers: Record<string, string>, masterId: string, occurrence: string, title: string) {
    const master = (await app.inject({ method: "GET", url: `/api/v1/events/${masterId}`, headers })).json().data;
    const response = await app.inject({
      method: "PATCH",
      url: `/api/v1/events/${masterId}?scope=this&occurrence_start=${encodeURIComponent(occurrence)}`,
      headers,
      payload: androidPayload(master, occurrence, master.version, { title }),
    });
    expect(response.statusCode).toBe(200);
    return response.json().data;
  }

  async function occurrences(headers: Record<string, string>, calendarId: string): Promise<Record<string, Row>> {
    const response = await app.inject({
      method: "GET",
      url: `/api/v1/events?calendar_id=${calendarId}&start=2026-08-25T00:00:00Z&end=2026-09-30T00:00:00Z`,
      headers,
    });
    expect(response.statusCode).toBe(200);
    return Object.fromEntries((response.json().data as Row[]).map((row) => [
      new Date(row.start_at).toISOString(),
      { start_at: row.start_at, title: row.title, location: row.location, url: row.url },
    ]));
  }

  it.each(["all", "this_and_future"])(
    "applies an Android %s edit to individually edited occurrences without moving the series",
    async (scope) => {
      const { headers, calendarId, master } = await setup();
      await editOccurrenceTitle(headers, master.id, "2026-09-01T10:00:00.000Z", "First special");
      await editOccurrenceTitle(headers, master.id, "2026-09-22T10:00:00.000Z", "Later special");
      const current = (await app.inject({ method: "GET", url: `/api/v1/events/${master.id}`, headers })).json().data;
      const selected = "2026-09-08T10:00:00.000Z";
      const query = scope === "all" ? "scope=all" : `scope=this_and_future&occurrence_start=${encodeURIComponent(selected)}`;

      const response = await app.inject({
        method: "PATCH",
        url: `/api/v1/events/${master.id}?${query}`,
        headers,
        payload: androidPayload(current, selected, current.version, { location: "New room", url: null }),
      });
      expect(response.statusCode).toBe(200);

      const rows = await occurrences(headers, calendarId);
      const firstChanged = scope === "all";
      expect(rows["2026-09-01T10:00:00.000Z"]).toMatchObject({
        title: "First special",
        location: firstChanged ? "New room" : "Old room",
        url: firstChanged ? null : "https://old.example",
      });
      expect(rows["2026-09-08T10:00:00.000Z"]).toMatchObject({ title: "Weekly", location: "New room", url: null });
      expect(rows["2026-09-15T10:00:00.000Z"]).toMatchObject({ title: "Weekly", location: "New room", url: null });
      expect(rows["2026-09-22T10:00:00.000Z"]).toMatchObject({ title: "Later special", location: "New room", url: null });
      expect(rows["2026-09-29T10:00:00.000Z"]).toMatchObject({ title: "Weekly", location: "New room", url: null });
    },
  );

  it("applies a series edit opened from an individually edited occurrence to that occurrence", async () => {
    const { headers, calendarId, master } = await setup();
    const override = await editOccurrenceTitle(headers, master.id, "2026-09-15T10:00:00.000Z", "Special");

    // Android targets the override row itself.
    const androidEdit = await app.inject({
      method: "PATCH",
      url: `/api/v1/events/${override.id}?scope=all`,
      headers,
      payload: androidPayload(override, override.start_at, override.version, { url: "https://new.example" }),
    });
    expect(androidEdit.statusCode).toBe(200);

    // Web targets the series and uses the series values as baseline.
    const series = (await app.inject({ method: "GET", url: `/api/v1/events/${master.id}`, headers })).json().data;
    const webEdit = await app.inject({
      method: "PATCH",
      url: `/api/v1/events/${master.id}?scope=all`,
      headers,
      payload: { location: null, base_values: { location: series.location }, version: series.version },
    });
    expect(webEdit.statusCode).toBe(200);

    const rows = await occurrences(headers, calendarId);
    expect(rows["2026-09-01T10:00:00.000Z"]).toMatchObject({ title: "Weekly", location: null, url: "https://new.example" });
    expect(rows["2026-09-15T10:00:00.000Z"]).toMatchObject({ title: "Special", location: null, url: "https://new.example" });
  });

  it("applies an all-occurrences edit to earlier segments of a split series", async () => {
    const { headers, calendarId, master } = await setup();
    const split = await app.inject({
      method: "PATCH",
      url: `/api/v1/events/${master.id}?scope=this_and_future&occurrence_start=${encodeURIComponent("2026-09-15T10:00:00.000Z")}`,
      headers,
      payload: { title: "Renamed", base_values: { title: "Weekly" }, version: master.version },
    });
    expect(split.statusCode).toBe(200);
    const future = split.json().data;

    const response = await app.inject({
      method: "PATCH",
      url: `/api/v1/events/${future.id}?scope=all`,
      headers,
      payload: { location: "Added room", base_values: { location: "Old room" }, version: future.version },
    });
    expect(response.statusCode).toBe(200);

    const rows = await occurrences(headers, calendarId);
    expect(rows["2026-09-01T10:00:00.000Z"]).toMatchObject({ title: "Weekly", location: "Added room" });
    expect(rows["2026-09-29T10:00:00.000Z"]).toMatchObject({ title: "Renamed", location: "Added room" });
  });
});
