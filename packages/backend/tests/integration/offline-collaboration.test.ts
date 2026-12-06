import { beforeAll, afterAll, beforeEach, describe, expect, it, jest } from '@jest/globals';
import type { FastifyInstance } from 'fastify';
import {
  EventAttendeeRosterReplaySchema,
  OFFLINE_COLLABORATION_EVENT_IDS_MAX,
  OfflineCollaborationSnapshotRequestSchema,
  OfflineCollaborationSnapshotSchema,
} from '@timeleaf/shared';
import { buildApp } from '../../src/app.js';
import * as eventsRepo from '../../src/events/events.repo.js';
import { cleanupTestDb, closeTestDb, getTestDb } from '../helpers/db.js';
import { createTestUser, type TestUser } from '../helpers/fixtures.js';
import { loginAndGetToken } from '../helpers/auth.js';

let app: FastifyInstance;

beforeAll(async () => {
  app = await buildApp();
  await app.ready();
});

afterAll(async () => {
  await app.close();
  await closeTestDb();
});

beforeEach(cleanupTestDb);

async function actor(username: string) {
  const user = await createTestUser({ username, display_name: username });
  const token = await loginAndGetToken(app, user.username, user.password);
  return { ...user, token };
}

function call(
  token: string,
  method: 'GET' | 'POST' | 'PATCH' | 'PUT' | 'DELETE',
  url: string,
  payload?: unknown,
) {
  return app.inject({
    method,
    url: `/api/v1${url}`,
    headers: { authorization: `Bearer ${token}` },
    payload,
  });
}

async function createSharedCalendar(owner: Awaited<ReturnType<typeof actor>>, member: Awaited<ReturnType<typeof actor>>) {
  const calendar = (await call(owner.token, 'POST', '/calendars', {
    name: 'Shared roster',
    default_event_assignment: 'none',
  })).json().data;
  const invite = (await call(owner.token, 'POST', `/calendars/${calendar.id}/invites`, {
    username: member.username,
    role: 'member',
  })).json().data;
  expect((await call(member.token, 'PATCH', `/calendars/${calendar.id}/invites/${invite.id}`, {
    action: 'accept',
  })).statusCode).toBe(200);
  return calendar.id as string;
}

describe('offline collaboration shared contracts', () => {
  it('strictly bounds client-supplied event ids', () => {
    const ids = Array.from(
      { length: OFFLINE_COLLABORATION_EVENT_IDS_MAX },
      (_, index) => `00000000-0000-4000-8000-${index.toString().padStart(12, '0')}`,
    );
    expect(OfflineCollaborationSnapshotRequestSchema.safeParse({
      event_ids: ids,
      include_metadata: true,
    }).success).toBe(true);
    expect(OfflineCollaborationSnapshotRequestSchema.safeParse({
      event_ids: [...ids, '10000000-0000-4000-8000-000000000000'],
      include_metadata: true,
    }).success).toBe(false);
    expect(OfflineCollaborationSnapshotRequestSchema.safeParse({
      event_ids: [ids[0], ids[0]],
      include_metadata: true,
    }).success).toBe(false);
  });

  it('validates the complete expected roster as the atomic replay precondition', () => {
    const valid = {
      expected_attendees: [{
        user_id: '00000000-0000-4000-8000-000000000001',
        response_status: 'pending',
        is_optional: false,
      }],
      additions: [{
        user_id: '00000000-0000-4000-8000-000000000002',
        is_optional: true,
      }],
      removals: ['00000000-0000-4000-8000-000000000001'],
    };
    expect(EventAttendeeRosterReplaySchema.safeParse(valid).success).toBe(true);
    expect(EventAttendeeRosterReplaySchema.safeParse({
      ...valid,
      removals: ['00000000-0000-4000-8000-000000000099'],
    }).success).toBe(false);
    expect(EventAttendeeRosterReplaySchema.safeParse({
      expected_attendees: Array.from({ length: 101 }, (_, index) => ({
        user_id: `00000000-0000-4000-8000-${index.toString().padStart(12, '0')}`,
        response_status: 'pending',
        is_optional: false,
      })),
      additions: [],
      removals: [],
    }).success).toBe(true);
  });
});

describe('offline collaboration cache', () => {
  it('rejects an event id batch over the documented endpoint bound', async () => {
    const owner = await actor('cache_bound_owner');
    const eventIds = Array.from(
      { length: OFFLINE_COLLABORATION_EVENT_IDS_MAX + 1 },
      (_, index) => `00000000-0000-4000-8000-${index.toString().padStart(12, '0')}`,
    );
    const response = await call(owner.token, 'POST', '/sync/offline-cache', {
      event_ids: eventIds,
      include_metadata: false,
    });
    expect(response.statusCode).toBe(400);
  });

  it('batches authorized event rosters and never returns attendees without full visibility', async () => {
    const owner = await actor('cache_owner');
    const member = await actor('cache_member');
    const outsider = await actor('cache_outsider');
    const calendarId = await createSharedCalendar(owner, member);
    const created = (await call(owner.token, 'POST', '/events', {
      calendar_id: calendarId,
      title: 'Offline full event',
      start_at: '2026-12-10T10:00:00Z',
      end_at: '2026-12-10T11:00:00Z',
      participant_ids: [owner.id, member.id],
      optional_participant_ids: [member.id],
    })).json().data;
    const privateCalendar = (await call(outsider.token, 'POST', '/calendars', {
      name: 'Restricted cache calendar',
      default_visibility: 'busy',
    })).json().data;
    const invite = (await call(outsider.token, 'POST', `/calendars/${privateCalendar.id}/invites`, {
      username: owner.username,
      role: 'reader',
    })).json().data;
    await call(owner.token, 'PATCH', `/calendars/${privateCalendar.id}/invites/${invite.id}`, {
      action: 'accept',
    });
    const busyEvent = (await call(outsider.token, 'POST', '/events', {
      calendar_id: privateCalendar.id,
      title: 'Busy detail',
      start_at: '2026-12-11T10:00:00Z',
      end_at: '2026-12-11T11:00:00Z',
      participant_ids: [outsider.id],
    })).json().data;
    const hiddenEvent = (await call(outsider.token, 'POST', '/events', {
      title: 'Never visible',
      start_at: '2026-12-12T10:00:00Z',
      end_at: '2026-12-12T11:00:00Z',
      participant_ids: [outsider.id],
    })).json().data;
    const deletedEvent = (await call(owner.token, 'POST', '/events', {
      calendar_id: calendarId,
      title: 'Deleted offline event',
      start_at: '2026-12-13T10:00:00Z',
      end_at: '2026-12-13T11:00:00Z',
      participant_ids: [owner.id],
    })).json().data;
    await call(owner.token, 'DELETE', `/events/${deletedEvent.id}?version=${deletedEvent.version}`);

    const findSpy = jest.spyOn(eventsRepo, 'findEventsByIds');
    const rosterSpy = jest.spyOn(eventsRepo, 'listAttendeesByEvents');
    try {
      const response = await call(owner.token, 'POST', '/sync/offline-cache', {
        event_ids: [created.id, busyEvent.id, hiddenEvent.id, deletedEvent.id],
        include_metadata: false,
      });
      expect(response.statusCode).toBe(200);
      expect(findSpy).toHaveBeenCalledTimes(1);
      expect(rosterSpy).toHaveBeenCalledTimes(1);
      expect(response.json().data.unavailable_event_ids).toEqual(
        expect.arrayContaining([busyEvent.id, hiddenEvent.id, deletedEvent.id]),
      );
      expect(response.json().data.event_attendees).toEqual([
        expect.objectContaining({
          event_id: created.id,
          attendees: expect.arrayContaining([
            expect.objectContaining({ user_id: owner.id, response_status: 'accepted' }),
            expect.objectContaining({ user_id: member.id, is_optional: true }),
          ]),
        }),
      ]);
      expect(response.json().data.event_attendees.map((row: { event_id: string }) => row.event_id))
        .not.toContain(busyEvent.id);
    } finally {
      findSpy.mockRestore();
      rosterSpy.mockRestore();
    }
  });

  it('returns metadata only for account-authorized manageable people and accepted groups', async () => {
    const owner = await actor('metadata_owner');
    const colleague = await actor('metadata_colleague');
    const calendarId = await createSharedCalendar(owner, colleague);
    const event = (await call(owner.token, 'POST', '/events', {
      calendar_id: calendarId,
      title: 'Metadata event',
      start_at: '2026-12-14T10:00:00Z',
      end_at: '2026-12-14T11:00:00Z',
      participant_ids: [owner.id],
    })).json().data;
    const managed = (await call(owner.token, 'POST', '/people', {
      display_name: 'Managed offline person',
    })).json().data;
    await call(owner.token, 'PUT', `/people/${managed.id}/shares`, {
      recipient_id: colleague.id,
      visibility: 'title',
    });
    const group = (await call(owner.token, 'POST', '/groups', {
      name: 'Offline group',
    })).json().data;
    await call(owner.token, 'POST', `/groups/${group.id}/members`, {
      person_id: managed.id,
      role: 'member',
      calendar_role: 'reader',
    });
    const pendingGroup = (await call(colleague.token, 'POST', '/groups', {
      name: 'Pending offline invitation',
    })).json().data;
    const pendingMember = (await call(colleague.token, 'POST', `/groups/${pendingGroup.id}/members`, {
      person_id: owner.id,
      role: 'member',
      calendar_role: 'reader',
    }));
    expect(pendingMember.statusCode).toBe(201);

    const noEventCalendar = (await call(owner.token, 'POST', '/calendars', {
      name: 'Authorized calendar without supplied event',
      default_event_assignment: 'none',
    })).json().data;
    const noEventInvite = (await call(owner.token, 'POST', `/calendars/${noEventCalendar.id}/invites`, {
      username: colleague.username,
      role: 'member',
    })).json().data;
    expect((await call(
      colleague.token,
      'PATCH',
      `/calendars/${noEventCalendar.id}/invites/${noEventInvite.id}`,
      { action: 'accept' },
    )).statusCode).toBe(200);

    const response = await call(owner.token, 'POST', '/sync/offline-cache', {
      event_ids: [event.id],
      include_metadata: true,
    });
    expect(response.statusCode).toBe(200);
    expect(OfflineCollaborationSnapshotSchema.safeParse(response.json().data).success).toBe(true);
    expect(response.json().data.person_details).toEqual(expect.arrayContaining([
      expect.objectContaining({
        person_id: managed.id,
        shares: [{ recipient_id: colleague.id, visibility: 'title' }],
        managers: [expect.objectContaining({ manager_id: owner.id })],
      }),
    ]));
    expect(response.json().data.group_members).toEqual(expect.arrayContaining([
      expect.objectContaining({
        group_id: group.id,
        members: expect.arrayContaining([
          expect.objectContaining({ person_id: owner.id }),
        ]),
      }),
    ]));
    expect(response.json().data.group_members
      .find((row: { group_id: string }) => row.group_id === group.id)
      .members.map((member: { person_id: string }) => member.person_id))
      .toContain(managed.id);
    expect(response.json().data.groups).toEqual(expect.arrayContaining([
      expect.objectContaining({
        id: pendingGroup.id,
        accepted_at: null,
      }),
    ]));
    expect(response.json().data.group_members.map((row: { group_id: string }) => row.group_id))
      .not.toContain(pendingGroup.id);
    expect(response.json().data.calendar_invitees).toEqual(expect.arrayContaining([
      expect.objectContaining({
        calendar_id: calendarId,
        people: expect.arrayContaining([expect.objectContaining({ id: colleague.id })]),
      }),
      expect.objectContaining({
        calendar_id: noEventCalendar.id,
        people: expect.arrayContaining([expect.objectContaining({ id: colleague.id })]),
      }),
    ]));
    expect(response.json().data.event_attendees.map((row: { event_id: string }) => row.event_id))
      .toEqual([event.id]);
  });

  it('normalizes a recurring override to the parent roster', async () => {
    const owner = await actor('override_owner');
    const added = await actor('override_added');
    const calendar = (await call(owner.token, 'POST', '/calendars', {
      name: 'Overrides',
      default_event_assignment: 'none',
    })).json().data;
    const invite = (await call(owner.token, 'POST', `/calendars/${calendar.id}/invites`, {
      username: added.username,
      role: 'member',
    })).json().data;
    await call(added.token, 'PATCH', `/calendars/${calendar.id}/invites/${invite.id}`, {
      action: 'accept',
    });
    const series = (await call(owner.token, 'POST', '/events', {
      calendar_id: calendar.id,
      title: 'Series',
      start_at: '2026-12-15T10:00:00Z',
      end_at: '2026-12-15T11:00:00Z',
      recurrence_rule: 'FREQ=DAILY;COUNT=2',
      participant_ids: [owner.id],
    })).json().data;
    const override = (await call(
      owner.token,
      'PATCH',
      `/events/${series.id}?scope=this&occurrence_start=${encodeURIComponent('2026-12-15T10:00:00Z')}`,
      { title: 'Changed occurrence', version: series.version },
    )).json().data;

    const response = await call(owner.token, 'POST', '/sync/offline-cache', {
      event_ids: [override.id],
      include_metadata: false,
    });
    expect(response.statusCode).toBe(200);
    expect(response.json().data.event_attendees).toEqual([
      expect.objectContaining({
        event_id: override.id,
        attendees: [expect.objectContaining({ user_id: owner.id })],
      }),
    ]);
    const replay = await call(owner.token, 'POST', `/events/${override.id}/attendees/mutations`, {
      expected_attendees: [{
        user_id: owner.id,
        response_status: 'accepted',
        is_optional: false,
      }],
      additions: [{ user_id: added.id, is_optional: false }],
      removals: [],
    });
    expect(replay.statusCode).toBe(200);
    const masterRoster = (await call(owner.token, 'GET', `/events/${series.id}/attendees`)).json().data;
    expect(masterRoster).toEqual(expect.arrayContaining([
      expect.objectContaining({ user_id: added.id }),
    ]));
  });
});

describe('atomic offline attendee roster replay', () => {
  async function rosterSetup() {
    const owner = await actor('replay_owner');
    const member = await actor('replay_member');
    const added = await actor('replay_added');
    const calendarId = await createSharedCalendar(owner, member);
    const invite = (await call(owner.token, 'POST', `/calendars/${calendarId}/invites`, {
      username: added.username,
      role: 'member',
    })).json().data;
    await call(added.token, 'PATCH', `/calendars/${calendarId}/invites/${invite.id}`, { action: 'accept' });
    const event = (await call(owner.token, 'POST', '/events', {
      calendar_id: calendarId,
      title: 'Replay roster',
      start_at: '2027-01-10T10:00:00Z',
      end_at: '2027-01-10T11:00:00Z',
      participant_ids: [owner.id, member.id],
    })).json().data;
    const attendees = (await call(owner.token, 'GET', `/events/${event.id}/attendees`)).json().data;
    return { owner, member, added, event, expected: attendees.map((attendee: {
      user_id: string;
      response_status: string | null;
      is_optional: boolean;
    }) => ({
      user_id: attendee.user_id,
      response_status: attendee.response_status,
      is_optional: attendee.is_optional,
    })) };
  }

  it('applies additions and removals atomically and returns the resulting roster', async () => {
    const { owner, member, added, event, expected } = await rosterSetup();
    const noticesBefore = await getTestDb()`
      SELECT id FROM notifications
      WHERE user_id = ${added.id} AND reference_id = ${event.id} AND type = 'new_event'
    `;
    const replay = await call(owner.token, 'POST', `/events/${event.id}/attendees/mutations`, {
      expected_attendees: expected,
      additions: [{ user_id: added.id, is_optional: true }],
      removals: [member.id],
    });
    expect(replay.statusCode).toBe(200);
    expect(replay.json().data).toEqual(expect.arrayContaining([
      expect.objectContaining({ user_id: owner.id }),
      expect.objectContaining({ user_id: added.id, is_optional: true }),
    ]));
    expect(replay.json().data.map((attendee: { user_id: string }) => attendee.user_id)).not.toContain(member.id);
    const persisted = await getTestDb()<Array<{ user_id: string; is_optional: boolean }>>`
      SELECT user_id, is_optional FROM event_attendees WHERE event_id = ${event.id}
    `;
    expect(persisted).toEqual(expect.arrayContaining([
      expect.objectContaining({ user_id: owner.id }),
      expect.objectContaining({ user_id: added.id, is_optional: true }),
    ]));
    expect(await getTestDb()`
      SELECT id FROM notifications
      WHERE user_id = ${added.id} AND reference_id = ${event.id} AND type = 'new_event'
    `).toHaveLength(noticesBefore.length + 1);
    expect(await getTestDb()`
      SELECT id FROM notifications
      WHERE user_id = ${member.id} AND reference_id = ${event.id} AND type = 'event_update'
    `).toHaveLength(1);
  });

  it.each(['status', 'optionality', 'membership'] as const)(
    'returns the complete current roster when %s changed after the mutation was queued',
    async (change) => {
      const { owner, member, added, event, expected } = await rosterSetup();
      if (change === 'status') {
        expect((await call(member.token, 'PATCH', `/events/${event.id}/attendees/me`, {
          response_status: 'accepted',
        })).statusCode).toBe(200);
      } else if (change === 'optionality') {
        expect((await call(owner.token, 'PATCH', `/events/${event.id}/attendees/${member.id}`, {
          is_optional: true,
        })).statusCode).toBe(200);
      } else {
        expect((await call(owner.token, 'POST', `/events/${event.id}/attendees`, {
          user_id: added.id,
          is_optional: false,
        })).statusCode).toBe(201);
      }

      const replay = await call(owner.token, 'POST', `/events/${event.id}/attendees/mutations`, {
        expected_attendees: expected,
        additions: [],
        removals: [member.id],
      });
      expect(replay.statusCode).toBe(409);
      expect(replay.json().error.details).toEqual(expect.objectContaining({
        reason: 'attendee_roster_conflict',
        current_attendees: expect.arrayContaining([
          expect.objectContaining({ user_id: member.id }),
        ]),
      }));
      expect(await getTestDb()`SELECT * FROM event_attendees
        WHERE event_id = ${event.id} AND user_id = ${member.id}`).toHaveLength(1);
    },
  );
});
