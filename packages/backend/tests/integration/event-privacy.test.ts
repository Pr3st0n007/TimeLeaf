import { describe, it, expect, beforeAll, afterAll, beforeEach } from '@jest/globals';
import type { FastifyInstance } from 'fastify';
import { buildApp } from '../../src/app.js';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createTestUser } from '../helpers/fixtures.js';
import { loginAndGetToken } from '../helpers/auth.js';

let app: FastifyInstance;
beforeAll(async () => { app = await buildApp(); await app.ready(); });
afterAll(async () => { await app.close(); await closeTestDb(); });
beforeEach(cleanupTestDb);

async function actor() {
  const user = await createTestUser();
  return { ...user, token: await loginAndGetToken(app, user.username, user.password) };
}
function call(token: string, method: 'GET' | 'POST' | 'PATCH' | 'PUT', url: string, payload?: object) {
  return app.inject({ method, url: `/api/v1${url}`, headers: { authorization: `Bearer ${token}` }, payload });
}
async function connect(owner: Awaited<ReturnType<typeof actor>>, member: Awaited<ReturnType<typeof actor>>) {
  const group = (await call(owner.token, 'POST', '/groups', { name: 'Team' })).json().data;
  await call(owner.token, 'POST', `/groups/${group.id}/members`, { username: member.username });
  await call(member.token, 'PATCH', `/groups/${group.id}/invitation`, { accept: true });
  return group;
}
async function event(token: string, calendarId: string, participantIds?: string[]) {
  const response = await call(token, 'POST', '/events', { calendar_id: calendarId,
    title: 'Secret appointment', description: 'Confidential diagnosis', location: 'Clinic',
    start_at: '2026-10-18T10:00:00Z', end_at: '2026-10-18T11:00:00Z', participant_ids: participantIds });
  expect(response.statusCode).toBe(201);
  return response.json().data;
}
const range = 'start=2026-10-01T00:00:00Z&end=2026-11-01T00:00:00Z';

describe('Event privacy and personal views', () => {
  it('lets participant managers inherit allowed viewing and respond without editing the shared event', async () => {
    const organizer = await actor(); const participant = await actor(); const guardian = await actor();
    const team = await connect(organizer, participant);
    await connect(participant, guardian);
    expect((await call(participant.token, 'POST', `/people/${participant.id}/managers`, { manager_id: guardian.id })).statusCode).toBe(200);
    const calendar = (await call(organizer.token, 'POST', '/calendars', { name: 'Team', group_id: team.id })).json().data;
    const created = await event(organizer.token, calendar.id, [participant.id]);
    expect((await call(guardian.token, 'GET', `/events/${created.id}`)).json().data).toMatchObject({ visibility: 'full', can_edit: false, can_manage_permissions: false });
    expect((await call(guardian.token, 'PATCH', `/events/${created.id}`, { version: 1, title: 'Hijack' })).statusCode).toBe(403);
    const attendance = await call(guardian.token, 'PATCH', `/events/${created.id}/attendees/${participant.id}`, { response_status: 'accepted' });
    expect(attendance.statusCode).toBe(200);
    expect(attendance.json().data).toMatchObject({ user_id: participant.id, display_name: 'Test User', response_status: 'accepted' });
    expect((await call(guardian.token, 'GET', `/events/${created.id}/attendees`)).json().data).toEqual([
      expect.objectContaining({ user_id: participant.id, response_status: 'accepted' }),
    ]);
    await call(organizer.token, 'PUT', `/events/${created.id}/permissions`, { person_id: participant.id, visibility: 'busy' });
    expect((await call(guardian.token, 'GET', `/events/${created.id}`)).json().data).toMatchObject({ visibility: 'title', description: null, can_edit: false });
  });

  it('projects personal shares, caps alternate access paths, and denies editing or hidden details', async () => {
    const owner = await actor(); const viewer = await actor();
    await connect(owner, viewer);
    const calendar = (await call(owner.token, 'POST', '/calendars', { name: 'Private' })).json().data;
    const created = await event(owner.token, calendar.id);
    expect((await call(viewer.token, 'GET', `/events/${created.id}`)).statusCode).toBe(404);
    await call(owner.token, 'PUT', `/people/${owner.id}/shares`, { recipient_id: viewer.id, visibility: 'full' });
    const full = await call(viewer.token, 'GET', `/events/${created.id}`);
    expect(full.json().data.description).toBe('Confidential diagnosis');
    expect((await call(viewer.token, 'GET', '/events/search?query=diagnosis')).json().data).toHaveLength(1);
    await call(owner.token, 'PUT', `/events/${created.id}/permissions`, { person_id: viewer.id, visibility: 'busy' });
    const busy = await call(viewer.token, 'GET', `/events/${created.id}`);
    expect(busy.json().data).toMatchObject({ title: 'Busy', description: null, location: null, can_edit: false });
    expect(JSON.stringify(busy.json().data)).not.toContain('Confidential');
    const listed = await call(viewer.token, 'GET', `/events/people?person_ids=${owner.id}&${range}`);
    expect(listed.json().data).toEqual([]);
    expect((await call(viewer.token, 'PATCH', `/events/${created.id}`, { version: 1, title: 'Hijack' })).statusCode).toBe(403);
    expect((await call(viewer.token, 'GET', '/events/search?query=diagnosis')).json().data).toEqual([]);
    expect((await call(viewer.token, 'GET', `/events/${created.id}/comments`)).statusCode).toBe(403);
    expect((await call(viewer.token, 'GET', `/events/${created.id}/attachments`)).statusCode).toBe(403);
    const sync = await call(viewer.token, 'GET', '/sync/changes?updated_after=2020-01-01T00:00:00Z');
    expect(sync.json().data.events).toEqual(expect.arrayContaining([expect.objectContaining({ id: created.id, title: 'Busy', description: null })]));
    await call(owner.token, 'PUT', `/events/${created.id}/permissions`, { person_id: viewer.id, visibility: 'none' });
    const snapshot = await call(viewer.token, 'GET', '/sync/changes?event_snapshot=true&updated_after=2099-01-01T00:00:00Z');
    expect(snapshot.json().data.event_snapshot).toBe(true);
    expect(snapshot.json().data.events).toEqual([]);
  });

  it('deduplicates shared events, keeps group membership separate from participation, and handles responses', async () => {
    const owner = await actor(); const member = await actor();
    const group = await connect(owner, member);
    const calendar = (await call(owner.token, 'POST', '/calendars', { name: 'Games', group_id: group.id })).json().data;
    expect(calendar.owner_id).toBeNull();
    const created = await event(owner.token, calendar.id, [owner.id, member.id]);
    await event(owner.token, calendar.id, []);
    const listed = await call(member.token, 'GET', `/events/people?person_ids=${owner.id},${member.id}&${range}`);
    expect(listed.statusCode).toBe(200);
    expect(listed.json().data).toHaveLength(1);
    expect(listed.json().data[0].response_status).toBe('pending');
    const sync = await call(member.token, 'GET', '/sync/changes?event_snapshot=true&updated_after=2099-01-01T00:00:00Z');
    const cachedEvent = sync.json().data.events.find((item: { id: string }) => item.id === created.id);
    expect(cachedEvent.filter_person_ids).toEqual(expect.arrayContaining([owner.id, member.id]));
    const roster = await call(member.token, 'GET', `/events/${created.id}/attendees`);
    expect(roster.json().data).toHaveLength(2);
    expect(roster.json().data).toEqual(expect.arrayContaining([
      expect.objectContaining({ user_id: owner.id, response_status: 'accepted' }),
      expect.objectContaining({ user_id: member.id, response_status: 'pending' }),
    ]));
    const hiddenRoster = await call(member.token, 'GET', `/events/people?person_ids=${owner.id},${member.id}&match=all&${range}`);
    expect(hiddenRoster.json().data).toHaveLength(1);
    await call(owner.token, 'PUT', `/people/${owner.id}/shares`, { recipient_id: member.id, visibility: 'title' });
    const personalShare = await call(member.token, 'GET', `/events/people?person_ids=${owner.id},${member.id}&match=all&${range}`);
    expect(personalShare.json().data).toHaveLength(1);
    await call(member.token, 'PATCH', `/events/${created.id}/attendees/me`, { response_status: 'declined' });
    const personal = await call(member.token, 'GET', `/events/people?person_ids=${member.id}&${range}`);
    expect(personal.json().data).toEqual([]);
    expect((await call(member.token, 'GET', `/events/${created.id}`)).statusCode).toBe(200);
  });

  it('shows person-filtered events by calendar access and hides RSVP statuses from non-participants', async () => {
    const owner = await actor(); const participant = await actor(); const viewer = await actor();
    const group = await connect(owner, participant);
    await call(owner.token, 'POST', `/groups/${group.id}/members`, { username: viewer.username });
    await call(viewer.token, 'PATCH', `/groups/${group.id}/invitation`, { accept: true });
    const calendar = (await call(owner.token, 'POST', '/calendars', { name: 'Shared', group_id: group.id })).json().data;
    const created = await event(owner.token, calendar.id, [participant.id]);
    const permission = await call(owner.token, 'PUT', `/events/${created.id}/permissions`, { person_id: viewer.id, visibility: 'full' });
    expect(permission.statusCode).toBe(200);
    expect((await call(viewer.token, 'GET', `/events/${created.id}`)).json().data.visibility).toBe('full');

    const matchingEvents = await call(viewer.token, 'GET', `/events/people?person_ids=${participant.id}&${range}`);
    expect(matchingEvents.statusCode).toBe(200);
    expect(matchingEvents.json().data.map((item: { id: string }) => item.id)).toContain(created.id);

    const roster = await call(viewer.token, 'GET', `/events/${created.id}/attendees`);
    expect(roster.json().data).toEqual([
      expect.objectContaining({ user_id: participant.id, response_status: null }),
    ]);
    const participantRoster = await call(participant.token, 'GET', `/events/${created.id}/attendees`);
    expect(participantRoster.json().data).toEqual(expect.arrayContaining([
      expect.objectContaining({ user_id: participant.id, response_status: 'pending' }),
    ]));
  });

  it('does not match person filters against attendee associations hidden from the viewer', async () => {
    const owner = await actor(); const participant = await actor(); const viewer = await actor();
    const group = await connect(owner, participant);
    await call(owner.token, 'POST', `/groups/${group.id}/members`, { username: viewer.username });
    await call(viewer.token, 'PATCH', `/groups/${group.id}/invitation`, { accept: true });
    const calendar = (await call(owner.token, 'POST', '/calendars', { name: 'Shared', group_id: group.id })).json().data;
    const created = await event(owner.token, calendar.id, [participant.id, viewer.id]);
    await call(owner.token, 'PUT', `/events/${created.id}/permissions`, { person_id: viewer.id, visibility: 'busy' });

    expect((await call(viewer.token, 'GET', `/events/${created.id}`)).json().data.visibility).toBe('title');
    const matchingEvents = await call(viewer.token, 'GET', `/events/people?person_ids=${participant.id}&${range}`);
    expect(matchingEvents.statusCode).toBe(200);
    expect(matchingEvents.json().data).toEqual([]);

    const sync = await call(viewer.token, 'GET', '/sync/changes?event_snapshot=true&updated_after=2099-01-01T00:00:00Z');
    const cachedEvent = sync.json().data.events.find((item: { id: string }) => item.id === created.id);
    expect(cachedEvent.filter_person_ids).toEqual([viewer.id]);
    expect(cachedEvent.filter_person_ids).not.toContain(participant.id);
  });

  it('limits event invitees to people on the selected calendar', async () => {
    const owner = await actor(); const member = await actor(); const outsider = await actor();
    const group = await connect(owner, member);
    await connect(owner, outsider);
    const calendar = (await call(owner.token, 'POST', '/calendars', { name: 'Shared', group_id: group.id })).json().data;

    const invitees = await call(owner.token, 'GET', `/events/invitees?calendar_id=${calendar.id}`);
    expect(invitees.statusCode).toBe(200);
    expect(invitees.json().data.map((person: { id: string }) => person.id)).toEqual(expect.arrayContaining([owner.id, member.id]));
    expect(invitees.json().data.map((person: { id: string }) => person.id)).not.toContain(outsider.id);

    const rejectedInvite = await call(owner.token, 'POST', '/events', {
      calendar_id: calendar.id,
      title: 'Shared event',
      start_at: '2026-10-18T10:00:00Z',
      end_at: '2026-10-18T11:00:00Z',
      participant_ids: [outsider.id],
    });
    expect(rejectedInvite.statusCode).toBe(404);
  });

  it('allows managed participation, keeps private notes private, and does not grant instance admins access', async () => {
    const owner = await actor(); const stranger = await actor();
    const sql = getTestDb();
    await sql`UPDATE users SET is_admin = TRUE WHERE id = ${stranger.id}`;
    const managed = (await call(owner.token, 'POST', '/people', { display_name: 'Managed' })).json().data;
    const calendar = (await call(owner.token, 'POST', '/calendars', { name: 'Managed calendar', owner_id: managed.id })).json().data;
    const created = await event(owner.token, calendar.id);
    const attendance = await call(owner.token, 'PATCH', `/events/${created.id}/attendees/${managed.id}`, { response_status: 'accepted' });
    expect(attendance.statusCode).toBe(200);
    await call(owner.token, 'PUT', `/events/${created.id}/private-note`, { private_note: 'Only mine' });
    expect((await call(owner.token, 'GET', `/events/${created.id}`)).json().data.private_note).toBe('Only mine');
    expect((await call(stranger.token, 'GET', `/events/${created.id}`)).statusCode).toBe(404);
    expect((await call(stranger.token, 'GET', `/events/people?person_ids=${managed.id}&${range}`)).statusCode).toBe(404);
  });
});