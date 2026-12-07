import { RRule } from 'rrule';
import { AppError, ErrorCodes, ConflictError } from '@timeleaf/shared';
import * as repo from './events.repo.js';
import { findMemberByCalendarAndUser, listCalendarsForUser, findCalendarById } from '../calendars/calendars.repo.js';
import * as accessRepo from './event-access.repo.js';
import { assertVisiblePerson, listPeople } from '../people/people.service.js';
import type { Visibility } from './event-policy.js';
import * as peopleRepo from '../people/people.repo.js';
import { canManage } from '../people/people.repo.js';
import { addGroupEventAttendees } from '../people/group-assignments.repo.js';
import * as reminderRepo from './event-reminders.repo.js';
import { ReminderOffsetsSchema, ReminderRuleSchema, type ReminderRule } from '@timeleaf/shared';
import { getDb } from '../db/index.js';
import type {
  EventAttendeeRosterEntry,
  EventAttendeeRosterReplay,
} from '@timeleaf/shared';
import type postgres from 'postgres';

function parseRuleWithDtstart(ruleString: string, dtstart: Date): RRule {
  // RRule.fromString silently defaults dtstart to `new Date()` ("today") when the
  // rule string omits DTSTART, which makes every series appear to start today.
  // Force the master event's start_at as the anchor instead.
  const opts = RRule.parseString(ruleString);
  return new RRule({ ...opts, dtstart });
}

type EventWithReminderOffsets = repo.DbEvent & { reminder_offsets: number[] };

async function withReminderOffsets(event: repo.DbEvent, userId: string): Promise<EventWithReminderOffsets> {
  const [projected] = await projectEvents([event], userId);
  if (!projected) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Event not found', 404);
  return projected;
}

export async function setEventAttendeeOptional(
  eventId: string,
  userId: string,
  attendeeUserId: string,
  isOptional: boolean,
) {
  return getDb().begin(async (tx) => {
    const { event, rosterEvent } = await repo.lockEventRosterTarget(eventId, tx);
    const access = await assertRosterEventAccess(userId, event, rosterEvent, tx);
    if (!access.canEdit) throw new AppError(ErrorCodes.FORBIDDEN, 'Event editing permission required', 403);
    await assertVisiblePersonInTransaction(userId, attendeeUserId, tx);
    const attendee = await repo.setAttendeeOptional(rosterEvent!.id, attendeeUserId, isOptional, tx);
    if (!attendee) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Attendee not found', 404);
    return attendee;
  });
}

async function assertRosterEventAccess(
  userId: string,
  event: repo.DbEvent | null,
  rosterEvent: repo.DbEvent | null,
  tx: postgres.TransactionSql,
) {
  if (!event || event.deleted_at || !rosterEvent || rosterEvent.deleted_at) {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Event not found', 404);
  }
  const access = (await accessRepo.eventAccess(userId, [event], true, tx)).get(event.id);
  if (!access || access.visibility === 'none') {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Event not found', 404);
  }
  return access;
}

async function assertVisiblePersonInTransaction(
  actorId: string,
  personId: string,
  tx: postgres.TransactionSql,
) {
  const people = await peopleRepo.listPeople(actorId, tx);
  if (!people.some((person) => person.id === personId)) {
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Person not found', 404);
  }
}

export async function assertEventEdit(event: repo.DbEvent, userId: string) {
  const access = (await accessRepo.eventAccess(userId, [event])).get(event.id);
  if (!access?.canEdit) throw new AppError(ErrorCodes.FORBIDDEN, 'Event editing permission required', 403);
}

export async function assertEventDetails(eventId: string, userId: string) {
  const event = await repo.findEventById(eventId);
  if (!event) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Event not found', 404);
  const access = (await accessRepo.eventAccess(userId, [event])).get(event.id);
  if (access?.visibility !== 'full') throw new AppError(ErrorCodes.FORBIDDEN, 'Full event details required', 403);
  return event;
}

export async function projectEvents(events: repo.DbEvent[], userId: string) {
  const permissions = await accessRepo.eventAccess(userId, events);
  const reminderProjections = await reminderRepo.projections(events.map((event) => event.id), userId);
  const attendees = await repo.listAttendeeIdsForEvents(events.map((event) => event.id));
  const parents = new Map(
    (await repo.findEventsByIds([...new Set(
      events.map((event) => event.parent_event_id).filter((id): id is string => Boolean(id)),
    )])).map((event) => [event.id, event]),
  );
  const attendeesByEvent = new Map<string, string[]>();
  for (const attendee of attendees) {
    const ids = attendeesByEvent.get(attendee.event_id) ?? [];
    ids.push(attendee.user_id);
    attendeesByEvent.set(attendee.event_id, ids);
  }
  const result = [];
  for (const event of events) {
    const access = permissions.get(event.id);
    if (!access || access.visibility === 'none') continue;
    const projected = access.visibility === 'full' ? { ...event } : {
      id: event.id, calendar_id: event.calendar_id, attendee_group_id: event.attendee_group_id,
      start_at: event.start_at, end_at: event.end_at,
      all_day: event.all_day, title: access.visibility === 'busy' ? 'Busy' : event.title,
      created_by: '00000000-0000-0000-0000-000000000000', description: null, location: null,
      url: null, label_color: null, recurrence_rule: event.recurrence_rule, recurrence_until: event.recurrence_until, parent_event_id: event.parent_event_id,
      recurrence_exceptions: event.recurrence_exceptions, status: event.status, pinned: false,
      version: 1, created_at: event.start_at, updated_at: event.updated_at, deleted_at: event.deleted_at,
    };
    const filterPersonIds = (attendeesByEvent.get(event.id) ?? []).filter((personId) =>
      access.visibility === 'full' || personId === userId || access.managedParticipantIds.includes(personId));
    const seriesVersion = event.parent_event_id
      ? parents.get(event.parent_event_id)?.version ?? event.version
      : event.version;
    const reminder = reminderProjections.get(event.id);
    result.push({ ...projected, filter_person_ids: filterPersonIds, can_edit: access.canEdit, visibility: access.visibility,
      can_manage_permissions: access.canManagePermissions,
      participant: access.participant,
      private_note: access.private_note, response_status: access.response_status,
      reminder_offsets: access.visibility === 'full'
        ? reminder?.effective_reminder.reminder_offsets ?? access.reminder_offsets
        : [],
      ...(access.visibility === 'full' && reminder ? {
        event_reminder_default: reminder.event_reminder_default,
        personal_reminder_override: reminder.personal_reminder_override,
        effective_reminder: reminder.effective_reminder,
      } : {}),
      recurrence_series_id: event.recurrence_series_id ?? event.id,
      occurrence_start: event.occurrence_start,
      series_version: seriesVersion,
    });
  }
  return result;
}

function assertEndAfterStart(startAt: Date, endAt: Date): void {
  if (endAt.getTime() <= startAt.getTime()) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, "end_at must be after start_at", 400);
  }
}

function throwEventConflict(
  params: Record<string, unknown>,
  current: repo.DbEvent | null,
  details: Record<string, unknown> = {},
): never {
  throw new ConflictError("Version conflict", {
    your_changes: params,
    current_server_state: current as unknown as Record<string, unknown>,
    ...details,
  });
}

const MERGEABLE_EVENT_FIELDS = [
  'calendar_id',
  'attendee_group_id',
  'title',
  'description',
  'start_at',
  'end_at',
  'all_day',
  'location',
  'label_color',
  'url',
  'recurrence_rule',
  'recurrence_until',
  'status',
  'pinned',
  'reminder_offsets',
  'event_reminder_default',
  'optional_attendee_ids',
] as const;

function comparableEventValue(value: unknown): unknown {
  if (value instanceof Date) return value.getTime();
  if (Array.isArray(value)) return JSON.stringify([...value].map(comparableEventValue));
  if (typeof value === 'string' && /^\d{4}-\d{2}-\d{2}T/.test(value)) {
    const time = Date.parse(value);
    if (!Number.isNaN(time)) return time;
  }
  return value;
}

function eventValuesEqual(left: unknown, right: unknown): boolean {
  return JSON.stringify(comparableEventValue(left)) === JSON.stringify(comparableEventValue(right));
}

/**
 * A field whose desired value equals the value the client edited from was not
 * changed by the user. Clients that send their complete form (Android) would
 * otherwise apply occurrence-relative values such as `start_at`, or values of
 * an individually edited occurrence, to the whole series.
 */
function withoutUnchangedFields(
  params: Record<string, unknown>,
  baseValues: Record<string, unknown> | undefined,
): Record<string, unknown> {
  if (!baseValues) return params;
  const changed: Record<string, unknown> = {};
  for (const [field, value] of Object.entries(params)) {
    if ((MERGEABLE_EVENT_FIELDS as readonly string[]).includes(field) &&
      Object.prototype.hasOwnProperty.call(baseValues, field) &&
      eventValuesEqual(value, baseValues[field])) {
      continue;
    }
    changed[field] = value;
  }
  return changed;
}

/**
 * Non-temporal fields that a series edit also writes to individually edited
 * occurrences and other segments of the same series within the edit scope.
 */
const SERIES_PROPAGATED_FIELDS = [
  'title',
  'description',
  'location',
  'url',
  'label_color',
  'status',
  'pinned',
] as const;

async function propagateSeriesChanges(
  seriesId: string,
  excludedEventIds: string[],
  fromOccurrence: Date | null,
  changes: Record<string, unknown>,
  userId: string,
): Promise<void> {
  const contentChanges: repo.SeriesContentChanges = {};
  for (const field of SERIES_PROPAGATED_FIELDS) {
    if (Object.prototype.hasOwnProperty.call(changes, field)) {
      (contentChanges as Record<string, unknown>)[field] = changes[field];
    }
  }
  const reminderOffsets = Array.isArray(changes.reminder_offsets)
    ? ReminderOffsetsSchema.parse(changes.reminder_offsets)
    : null;
  const reminderDefault = changes.event_reminder_default === undefined
    ? null
    : ReminderRuleSchema.parse(changes.event_reminder_default);
  if (Object.keys(contentChanges).length > 0) {
    await repo.applySeriesContentChanges(seriesId, excludedEventIds, fromOccurrence, contentChanges);
  }
  if (!reminderOffsets && !reminderDefault) return;
  const eventIds = await repo.listSeriesEventIds(seriesId, excludedEventIds, fromOccurrence);
  for (const eventId of eventIds) {
    if (reminderOffsets) await saveLegacyPersonalReminderOffsets(eventId, userId, reminderOffsets);
    if (reminderDefault) await reminderRepo.saveDefault(eventId, reminderDefault);
  }
}

async function saveLegacyPersonalReminderOffsets(
  eventId: string,
  userId: string,
  offsets: ReminderRule['reminder_offsets'],
): Promise<void> {
  const projection = (await reminderRepo.projections([eventId], userId)).get(eventId);
  const timeOfDay = projection?.personal_reminder_override?.time_of_day
    ?? projection?.effective_reminder.time_of_day
    ?? '09:00';
  await reminderRepo.saveOverride(eventId, userId, {
    mode: offsets.length > 0 ? 'custom' : 'off',
    reminder_offsets: offsets,
    time_of_day: timeOfDay,
    repeat_minutes: null,
  });
  await repo.upsertEventReminders(eventId, userId, offsets);
}

async function copyPersonalReminderOverride(sourceEventId: string, targetEventId: string, userId: string): Promise<void> {
  const override = (await reminderRepo.projections([sourceEventId], userId))
    .get(sourceEventId)?.personal_reminder_override;
  if (override) await reminderRepo.saveOverride(targetEventId, userId, override);
}

async function mergeEventChanges(
  existing: repo.DbEvent,
  expectedVersion: number,
  params: Record<string, unknown>,
  baseValues?: Record<string, unknown>,
  userId?: string,
): Promise<Record<string, unknown>> {
  if (existing.version === expectedVersion) return { ...params };

  const conflictingFields: string[] = [];
  const merged: Record<string, unknown> = {};
  const currentValues: Record<string, unknown> = { ...existing };
  if (params.reminder_offsets !== undefined && userId) {
    currentValues.reminder_offsets = (await reminderRepo.projections([existing.id], userId))
      .get(existing.id)?.effective_reminder.reminder_offsets
      ?? await repo.listEventReminderOffsets(existing.id, userId);
  }
  if (params.optional_attendee_ids !== undefined) {
    currentValues.optional_attendee_ids = (await repo.listAttendeesByEvent(existing.parent_event_id ?? existing.id))
      .filter((attendee) => attendee.is_optional)
      .map((attendee) => attendee.user_id);
  }

  for (const field of MERGEABLE_EVENT_FIELDS) {
    if (!Object.prototype.hasOwnProperty.call(params, field)) continue;
    const desired = params[field];
    const current = currentValues[field];
    if (eventValuesEqual(desired, current)) continue;
    if (baseValues && Object.prototype.hasOwnProperty.call(baseValues, field) &&
      eventValuesEqual(desired, baseValues[field])) {
      continue;
    }
    if (!baseValues || !Object.prototype.hasOwnProperty.call(baseValues, field) ||
      !eventValuesEqual(baseValues[field], current)) {
      conflictingFields.push(field);
      continue;
    }
    merged[field] = desired;
  }
  for (const [field, value] of Object.entries(params)) {
    if (!(MERGEABLE_EVENT_FIELDS as readonly string[]).includes(field)) merged[field] = value;
  }
  if (conflictingFields.length > 0) {
    throwEventConflict(params, existing, {
      reason: 'field_conflict',
      conflicting_fields: conflictingFields,
      base_values: baseValues ?? null,
    });
  }
  return merged;
}

export async function listEvents(userId: string, calendarId: string, start: string, end: string) {
  const member = await findMemberByCalendarAndUser(calendarId, userId);
  if (!member || !member.accepted_at) {
    throw new AppError(ErrorCodes.FORBIDDEN, 'Not a member of this calendar', 403);
  }
  return expandAndProject(await repo.listEvents({ calendarIds: [calendarId], start: new Date(start), end: new Date(end) }), userId, start, end);
}

async function expandAndProject(events: repo.DbEvent[], userId: string, start: string, end: string) {
  const startDate = new Date(start);
  const endDate = new Date(end);

  // Build a set of overridden occurrences per parent, so we don't render both the
  // recurring occurrence AND its single-occurrence override on the same date.
  const overridesByParent = new Map<string, Set<number>>();
  for (const event of events) {
    if (event.parent_event_id && !event.recurrence_rule) {
      let set = overridesByParent.get(event.parent_event_id);
      if (!set) {
        set = new Set<number>();
        overridesByParent.set(event.parent_event_id, set);
      }
      const occurrenceStart = event.occurrence_start ?? event.start_at;
      set.add(new Date(occurrenceStart).getTime());
    }
  }

  const expanded: repo.DbEvent[] = [];
  for (const event of events) {
    if (event.recurrence_rule) {
      try {
        const rule = parseRuleWithDtstart(event.recurrence_rule, new Date(event.start_at));
        const until = event.recurrence_until ?? endDate;
        const occurrences = rule.between(startDate, until < endDate ? until : endDate, true);
        const duration = new Date(event.end_at).getTime() - new Date(event.start_at).getTime();
        const overrides = overridesByParent.get(event.id);
        const exceptions = new Set<number>(
          (event.recurrence_exceptions ?? []).map((d) => new Date(d).getTime()),
        );
        for (const occ of occurrences) {
          const occMs = occ.getTime();
          if (overrides && overrides.has(occMs)) continue;
          if (exceptions.has(occMs)) continue;
          expanded.push({
            ...event,
            start_at: occ,
            end_at: new Date(occMs + duration),
            occurrence_start: occ,
          });
        }
      } catch {
        expanded.push(event);
      }
    } else {
      const overlapsRange = new Date(event.start_at) < endDate && new Date(event.end_at) > startDate;
      if (overlapsRange) expanded.push(event);
    }
  }
  return projectEvents(expanded, userId);
}

export async function listPeopleEvents(userId: string, personIds: string[], start: string, end: string, match: 'any' | 'all') {
  const people = await listPeople(userId);
  const visible = new Set(people.map((person) => person.id));
  if (personIds.some((id) => !visible.has(id))) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Person not found', 404);
  const events = await accessRepo.candidateEventsForPeople(personIds, new Date(start), new Date(end), match);
  const [permissions, attendees] = await Promise.all([
    accessRepo.eventAccess(userId, events),
    repo.listAttendeeIdsForEvents(events.map((event) => event.id)),
  ]);
  const managedIds = new Set(people.filter((person) => person.can_manage && person.id !== userId).map((person) => person.id));
  const attendeesByEvent = new Map<string, Set<string>>();
  for (const attendee of attendees) {
    const access = permissions.get(attendee.event_id);
    if (access?.visibility !== 'full' && attendee.user_id !== userId && !managedIds.has(attendee.user_id)) continue;
    const eventAttendees = attendeesByEvent.get(attendee.event_id) ?? new Set<string>();
    eventAttendees.add(attendee.user_id);
    attendeesByEvent.set(attendee.event_id, eventAttendees);
  }
  const requested = new Set(personIds);
  const required = match === 'all' ? requested.size : 1;
  const disclosedMatches = events.filter((event) => {
    const eventAttendees = attendeesByEvent.get(event.id);
    return eventAttendees ? [...eventAttendees].filter((id) => requested.has(id)).length >= required : false;
  });
  return expandAndProject(disclosedMatches, userId, start, end);
}

export async function listEventInvitees(calendarId: string, userId: string) {
  const member = await findMemberByCalendarAndUser(calendarId, userId);
  if (!member || !member.accepted_at) throw new AppError(ErrorCodes.FORBIDDEN, 'Not a member of this calendar', 403);
  const inviteableIds = new Set(await repo.listCalendarInviteeIds(calendarId));
  return (await listPeople(userId)).filter((person) => inviteableIds.has(person.id));
}

export async function getEvent(id: string, userId: string) {
  const event = await repo.findEventById(id);
  if (!event) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Event not found', 404);
  const [projected] = await projectEvents([event], userId);
  if (!projected) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Event not found', 404);
  return projected;
}

export async function listEventAttendees(eventId: string, userId: string) {
  const event = await getEvent(eventId, userId);
  const attendees = await repo.listAttendeesByEvent(event.parent_event_id ?? eventId);
  const people = await listPeople(userId);
  const managedIds = new Set(people.filter((person) => person.can_manage && person.id !== userId).map((person) => person.id));
  const canSeeRoster = event.visibility === 'full';
  const visibleIds = canSeeRoster
    ? new Set(attendees.map((attendee) => attendee.user_id))
    : new Set([userId, ...managedIds]);
  return attendees
    .filter((attendee) => visibleIds.has(attendee.user_id))
    .map((attendee) => event.can_edit || event.response_status !== null || managedIds.has(attendee.user_id)
      ? attendee
      : { ...attendee, response_status: null });
}

export async function addEventAttendee(eventId: string, userId: string, attendeeUserId: string, isOptional = true) {
  return getDb().begin(async (tx) => {
    const { event, rosterEvent } = await repo.lockEventRosterTarget(eventId, tx);
    const access = await assertRosterEventAccess(userId, event, rosterEvent, tx);
    if (!access.canEdit) throw new AppError(ErrorCodes.FORBIDDEN, 'Event editing permission required', 403);
    await assertVisiblePersonInTransaction(userId, attendeeUserId, tx);
    if (!(await repo.listCalendarInviteeIds(event!.calendar_id, tx)).includes(attendeeUserId)) {
      throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Person not found', 404);
    }
    return repo.addAttendee({
      event_id: rosterEvent!.id,
      user_id: attendeeUserId,
      is_optional: isOptional,
    }, tx);
  });
}

export async function removeEventAttendee(eventId: string, userId: string, attendeeUserId: string) {
  return getDb().begin(async (tx) => {
    const { event, rosterEvent } = await repo.lockEventRosterTarget(eventId, tx);
    const access = await assertRosterEventAccess(userId, event, rosterEvent, tx);
    if (!access.canEdit) throw new AppError(ErrorCodes.FORBIDDEN, 'Event editing permission required', 403);
    await assertVisiblePersonInTransaction(userId, attendeeUserId, tx);
    await repo.removeAttendee(rosterEvent!.id, attendeeUserId, tx);
    return { success: true };
  });
}

export async function updateOwnEventAttendance(
  eventId: string,
  userId: string,
  responseStatus: string,
) {
  return getDb().begin(async (tx) => {
    const { event, rosterEvent } = await repo.lockEventRosterTarget(eventId, tx);
    await assertRosterEventAccess(userId, event, rosterEvent, tx);
    const attendee = await repo.updateAttendeeResponse(rosterEvent!.id, userId, responseStatus, tx);
    if (!attendee) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, "Attendee not found", 404);
    return attendee;
  });
}

export async function updateManagedAttendance(eventId: string, userId: string, personId: string, responseStatus: string) {
  return getDb().begin(async (tx) => {
    const { event, rosterEvent } = await repo.lockEventRosterTarget(eventId, tx);
    await assertRosterEventAccess(userId, event, rosterEvent, tx);
    if (!await peopleRepo.canManageWithSql(userId, personId, tx)) {
      throw new AppError(ErrorCodes.FORBIDDEN, 'Person management required', 403);
    }
    const attendee = await repo.updateAttendeeResponse(rosterEvent!.id, personId, responseStatus, tx);
    if (!attendee) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Attendee not found', 404);
    return attendee;
  });
}

function rosterSignature(attendees: EventAttendeeRosterEntry[]) {
  return [...attendees]
    .sort((left, right) => left.user_id.localeCompare(right.user_id))
    .map((attendee) => ({
      user_id: attendee.user_id,
      response_status: attendee.response_status,
      is_optional: attendee.is_optional,
    }));
}

function rosterEntries(attendees: Array<{ user_id: string; response_status: string; is_optional: boolean }>) {
  return attendees.map((attendee) => ({
    user_id: attendee.user_id,
    response_status: attendee.response_status as EventAttendeeRosterEntry['response_status'],
    is_optional: attendee.is_optional,
  }));
}

export async function replayEventAttendeeRoster(
  eventId: string,
  userId: string,
  mutation: EventAttendeeRosterReplay,
) {
  return getDb().begin(async (tx) => {
    const { event, rosterEvent } = await repo.lockEventRosterTarget(eventId, tx);
    const access = await assertRosterEventAccess(userId, event, rosterEvent, tx);
    if (!access.canEdit) throw new AppError(ErrorCodes.FORBIDDEN, 'Event editing permission required', 403);

    const current = rosterEntries(await repo.listAttendeesByEvent(rosterEvent!.id, tx));
    if (JSON.stringify(rosterSignature(current)) !== JSON.stringify(rosterSignature(mutation.expected_attendees))) {
      throw new ConflictError('The event attendee roster changed after the offline mutation was queued', {
        reason: 'attendee_roster_conflict',
        current_attendees: current,
        your_changes: {
          additions: mutation.additions,
          removals: mutation.removals,
        },
        current_server_state: { event_id: eventId, attendees: current },
      });
    }

    const visiblePeople = await peopleRepo.listPeople(userId, tx);
    const visiblePersonIds = new Set(visiblePeople.map((person) => person.id));
    const inviteeIds = new Set(await repo.listCalendarInviteeIds(event!.calendar_id, tx));
    for (const attendeeId of [...mutation.additions.map((item) => item.user_id), ...mutation.removals]) {
      if (!visiblePersonIds.has(attendeeId)) {
        throw new AppError(ErrorCodes.ATTENDEE_NOT_FOUND, 'Person not found or no longer visible', 404);
      }
    }
    for (const addition of mutation.additions) {
      if (!inviteeIds.has(addition.user_id)) {
        throw new AppError(ErrorCodes.ATTENDEE_NOT_FOUND, 'Person is no longer an invitee', 404);
      }
    }

    return repo.applyAttendeeRosterMutations(
      rosterEvent!.id,
      mutation.additions,
      mutation.removals,
      tx,
    );
  });
}

export async function getOfflineCollaborationSnapshot(
  userId: string,
  eventIds: string[],
  includeMetadata: boolean,
) {
  const requestedEvents = await repo.findEventsByIds(eventIds);
  const eventById = new Map(requestedEvents.map((event) => [event.id, event]));
  const availableCandidates = eventIds
    .map((eventId) => eventById.get(eventId))
    .filter((event): event is repo.DbEvent => Boolean(event && !event.deleted_at));
  const access = await accessRepo.eventAccess(userId, availableCandidates);
  const visibleEvents = availableCandidates.filter((event) => {
    const visibility = access.get(event.id)?.visibility;
    return Boolean(visibility && visibility !== 'none');
  });
  const fullEvents = visibleEvents.filter((event) => access.get(event.id)?.visibility === 'full');
  const fullIds = new Set(fullEvents.map((event) => event.id));
  const unavailableEventIds = eventIds.filter((eventId) => !fullIds.has(eventId));
  const rosterEventIds = [...new Set(fullEvents.map((event) => event.parent_event_id ?? event.id))];
  const rosterRows = await repo.listAttendeesByEvents(rosterEventIds);
  const rosterByEvent = new Map<string, repo.DbEventAttendee[]>();
  for (const attendee of rosterRows) {
    const rows = rosterByEvent.get(attendee.event_id) ?? [];
    rows.push(attendee);
    rosterByEvent.set(attendee.event_id, rows);
  }
  const eventAttendees = fullEvents.map((event) => ({
    event_id: event.id,
    attendees: (rosterByEvent.get(event.parent_event_id ?? event.id) ?? []).map((attendee) => ({
      ...attendee,
      event_id: event.id,
    })),
  }));

  const emptyMetadata = {
    people: [],
    groups: [],
    person_details: [],
    group_members: [],
    calendar_invitees: [],
  };
  if (!includeMetadata) {
    return { ...emptyMetadata, event_attendees: eventAttendees, unavailable_event_ids: unavailableEventIds };
  }

  const people = await peopleRepo.listPeople(userId);
  const authorizedCalendars = await listCalendarsForUser(userId);
  const authorizedCalendarIds = authorizedCalendars.map((calendar) => calendar.id);
  const [groups, manageablePeopleIds, calendarInviteeRows] = await Promise.all([
    peopleRepo.listGroups(userId),
    Promise.resolve(people.filter((person) => person.can_manage).map((person) => person.id)),
    repo.listCalendarInviteeIdsByCalendars(authorizedCalendarIds),
  ]);
  const acceptedGroups = groups.filter((group) => group.accepted_at !== null);
  const [members, shares, managers] = await Promise.all([
    peopleRepo.listAcceptedGroupMembersByGroups(acceptedGroups.map((group) => group.id)),
    peopleRepo.listOfflineShares(manageablePeopleIds),
    peopleRepo.listOfflineManagers(manageablePeopleIds),
  ]);
  const peopleById = new Map(people.map((person) => [person.id, person]));
  const memberRowsByGroup = new Map<string, Array<Omit<(typeof members)[number], 'group_id'>>>();
  for (const member of members) {
    const { group_id, ...memberDto } = member;
    const rows = memberRowsByGroup.get(group_id) ?? [];
    rows.push(memberDto);
    memberRowsByGroup.set(group_id, rows);
  }
  const sharesByPerson = new Map<string, Array<{ recipient_id: string; visibility: typeof shares[number]['visibility'] }>>();
  const managersByPerson = new Map<string, Array<Omit<typeof managers[number], 'person_id'>>>();
  for (const share of shares) {
    const rows = sharesByPerson.get(share.person_id) ?? [];
    rows.push({ recipient_id: share.recipient_id, visibility: share.visibility });
    sharesByPerson.set(share.person_id, rows);
  }
  for (const manager of managers) {
    const { person_id, ...managerDto } = manager;
    const rows = managersByPerson.get(person_id) ?? [];
    rows.push(managerDto);
    managersByPerson.set(person_id, rows);
  }
  const inviteesByCalendar = new Map<string, typeof people>();
  for (const row of calendarInviteeRows) {
    const person = peopleById.get(row.person_id);
    if (!person) continue;
    const rows = inviteesByCalendar.get(row.calendar_id) ?? [];
    rows.push(person);
    inviteesByCalendar.set(row.calendar_id, rows);
  }

  return {
    people,
    groups,
    person_details: manageablePeopleIds.map((personId) => ({
      person_id: personId,
      shares: sharesByPerson.get(personId) ?? [],
      managers: managersByPerson.get(personId) ?? [],
    })),
    group_members: acceptedGroups.map((group) => ({
      group_id: group.id,
      members: memberRowsByGroup.get(group.id) ?? [],
    })),
    calendar_invitees: authorizedCalendarIds.map((calendarId) => ({
      calendar_id: calendarId,
      people: inviteesByCalendar.get(calendarId) ?? [],
    })),
    event_attendees: eventAttendees,
    unavailable_event_ids: unavailableEventIds,
  };
}

async function assertPolicyOwner(eventId: string, userId: string) {
  const event = await repo.findEventById(eventId);
  if (!event) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Event not found', 404);
  const calendar = await findCalendarById(event.calendar_id);
  if (!await canManage(userId, event.created_by) && !(calendar?.owner_id && await canManage(userId, calendar.owner_id))) {
    throw new AppError(ErrorCodes.FORBIDDEN, 'Only the organizer or profile manager can set permissions', 403);
  }
  return event;
}

export async function listEventPermissions(eventId: string, userId: string) {
  const event = await assertPolicyOwner(eventId, userId);
  return accessRepo.listPermissions(event.parent_event_id ?? event.id);
}

export async function setEventPermission(eventId: string, userId: string, personId: string, visibility: Visibility | null, canEdit: boolean | null) {
  const event = await assertPolicyOwner(eventId, userId);
  await assertVisiblePerson(userId, personId);
  return accessRepo.setPermission(event.parent_event_id ?? event.id, personId, visibility, canEdit);
}

export async function setEventPrivateNote(eventId: string, userId: string, note: string) {
  const event = await getEvent(eventId, userId);
  return accessRepo.setPrivateNote(event.parent_event_id ?? event.id, userId, note);
}

export const SEARCH_MAX_LIMIT = 50;
export const SEARCH_DEFAULT_LIMIT = 20;

/**
 * Case-insensitive substring search over title, description, and location
 * across all calendars the user is an accepted member of.
 */
export async function searchEvents(userId: string, query: string, limit: number) {
  const trimmed = query.trim();
  if (trimmed.length === 0) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'query must not be empty', 400);
  }
  const cap = Math.min(Math.max(1, Math.floor(limit)), SEARCH_MAX_LIMIT);
  const calendars = await listCalendarsForUser(userId);
  const events = await repo.searchEvents({
    userId,
    calendarIds: calendars.map((c) => c.id),
    query: trimmed,
    limit: cap,
  });
  const projected = await projectEvents(events, userId);
  return projected.filter((event) => event.visibility !== 'busy' &&
    [event.title, event.description, event.location].some((value) => value?.toLowerCase().includes(trimmed.toLowerCase())));
}

export async function createEvent(userId: string, params: {
  client_request_id?: string;
  calendar_id?: string;
  attendee_group_id?: string | null;
  title: string;
  description?: string | null;
  start_at: string;
  end_at: string;
  all_day?: boolean;
  location?: string | null;
  label_color?: string | null;
  url?: string | null;
  recurrence_rule?: string | null;
  recurrence_until?: string | null;
  status?: string;
  pinned?: boolean;
  reminder_offsets?: number[];
  event_reminder_default?: ReminderRule;
  participant_ids?: string[];
  optional_participant_ids?: string[];
}) {
  const sql = getDb();
  const [userDefaults] = await sql<{ default_event_calendar_id: string | null }[]>`
    SELECT default_event_calendar_id FROM users WHERE id = ${userId}
  `;
  const calendarId = params.calendar_id ?? userDefaults?.default_event_calendar_id;
  if (!calendarId) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Default event calendar not found', 404);
  const member = await findMemberByCalendarAndUser(calendarId, userId);
  if (!member || !member.accepted_at) throw new AppError(ErrorCodes.FORBIDDEN, 'Not a member of this calendar', 403);
  if (member.role === 'reader') throw new AppError(ErrorCodes.FORBIDDEN, 'Calendar readers cannot create events', 403);
  assertEndAfterStart(new Date(params.start_at), new Date(params.end_at));
  const calendar = await findCalendarById(calendarId);
  if (!calendar) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Calendar not found', 404);
  const inviteableIds = new Set(await repo.listCalendarInviteeIds(calendarId));
  const hasExplicitAssignment = params.attendee_group_id !== undefined || params.participant_ids !== undefined;
  const attendeeGroupId = params.attendee_group_id ?? null;
  const participantIds = new Set(params.participant_ids ?? []);
  const optionalParticipantIds = new Set(params.optional_participant_ids ?? []);
  if (!hasExplicitAssignment) {
    switch (calendar.default_event_assignment) {
      case 'creator':
        if (inviteableIds.has(userId)) participantIds.add(userId);
        break;
      case 'all':
        for (const person of await listEventInvitees(calendarId, userId)) participantIds.add(person.id);
        break;
    }
  }
  if ([...optionalParticipantIds].some((personId) => !participantIds.has(personId))) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Optional participants must also be selected participants', 400);
  }
  if (attendeeGroupId && attendeeGroupId !== calendar.group_id) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Attendee group must match the calendar group', 400);
  }
  if (attendeeGroupId && participantIds.size > 0) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Choose a group or individual participants', 400);
  }
  for (const personId of participantIds) {
    await assertVisiblePerson(userId, personId);
    if (!inviteableIds.has(personId)) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Person not found', 404);
  }
  const result = await repo.createEventWithResult({
    calendar_id: calendarId,
    client_request_id: params.client_request_id,
    attendee_group_id: attendeeGroupId,
    created_by: userId,
    title: params.title,
    description: params.description,
    start_at: new Date(params.start_at),
    end_at: new Date(params.end_at),
    all_day: params.all_day,
    location: params.location,
    label_color: params.label_color,
    url: params.url,
    recurrence_rule: params.recurrence_rule,
    recurrence_until: params.recurrence_until ? new Date(params.recurrence_until) : null,
    status: params.status,
    pinned: params.pinned,
  });
  const event = result.event;
  if (!result.created) return withReminderOffsets(event, userId);
  const defaultRule = params.event_reminder_default ?? {
    mode: 'inherit' as const,
    reminder_offsets: [],
    time_of_day: '09:00',
    repeat_minutes: null,
  };
  await reminderRepo.saveDefault(event.id, defaultRule);
  for (const personId of participantIds) {
    await repo.addAttendee({ event_id: event.id, user_id: personId, is_optional: optionalParticipantIds.has(personId) });
    if (personId === userId || (calendar?.owner_id === personId && await canManage(userId, personId))) {
      await repo.updateAttendeeResponse(event.id, personId, 'accepted');
    }
  }
  if (attendeeGroupId) await addGroupEventAttendees(sql, event.id, attendeeGroupId, userId);
  if (attendeeGroupId) await addGroupEventAttendees(sql, event.id, attendeeGroupId, userId);
  if (params.reminder_offsets !== undefined) {
    await saveLegacyPersonalReminderOffsets(event.id, userId, ReminderOffsetsSchema.parse(params.reminder_offsets));
  }
  return withReminderOffsets(event, userId);
}

export async function updateEvent(
  id: string,
  userId: string,
  version: number,
  params: Record<string, unknown>,
  scope: string = "this",
  occurrenceStartIso?: string,
  baseValues?: Record<string, unknown>,
) {
  const existing = await repo.findEventById(id);
  if (!existing) {
    const deleted = await repo.findEventByIdIncludingDeleted(id);
    if (deleted) {
      await assertEventEdit(deleted, userId);
      throwEventConflict(params, deleted, {
        reason: 'target_deleted',
        conflicting_fields: [],
      });
    }
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, "Event not found", 404);
  }
  await assertEventEdit(existing, userId);
  const requestedStartAt = params.start_at;
  params = withoutUnchangedFields(params, baseValues);
  const optionalAttendeeIds = params.optional_attendee_ids;
  if (Array.isArray(optionalAttendeeIds) && (existing.recurrence_rule || existing.parent_event_id) && scope !== 'all') {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Attendee changes can only be applied to the complete series', 400);
  }
  if (Array.isArray(optionalAttendeeIds)) {
    const participationEventId = existing.parent_event_id ?? existing.id;
    const current = await repo.listAttendeesByEvent(participationEventId);
    const attendeeIds = new Set(current.map((attendee) => attendee.user_id));
    if (optionalAttendeeIds.some((personId) => typeof personId !== 'string' || !attendeeIds.has(personId))) {
      throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Optional attendees must already be invited to the event', 400);
    }
  }
  const updateOptionalAttendees = async (eventId: string) => {
    if (!Array.isArray(optionalAttendeeIds)) return;
    await getDb().begin(async (tx) => {
      const { rosterEvent } = await repo.lockEventRosterTarget(eventId, tx);
      if (!rosterEvent || rosterEvent.deleted_at) {
        throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Event not found', 404);
      }
      await repo.setEventOptionalAttendees(rosterEvent.id, optionalAttendeeIds as string[], tx);
    });
  };
  const targetCalendarId = typeof params.calendar_id === "string" ? params.calendar_id : undefined;
  const effectiveCalendarId = targetCalendarId ?? existing.calendar_id;
  const targetCalendar = await findCalendarById(effectiveCalendarId);
  if (!targetCalendar) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, "Calendar not found", 404);
  if (targetCalendarId && targetCalendarId !== existing.calendar_id) {
    if (scope !== "all" && (existing.recurrence_rule || existing.parent_event_id)) {
      throw new AppError(
        ErrorCodes.VALIDATION_ERROR,
        "Changing the calendar is only supported for the entire series.",
        400,
      );
    }
    const targetMember = await findMemberByCalendarAndUser(targetCalendarId, userId);
    if (!targetMember || !targetMember.accepted_at) {
      throw new AppError(ErrorCodes.FORBIDDEN, "You are not a member of the target calendar", 403);
    }
    const targetCalendar = await findCalendarById(targetCalendarId);
    if (existing.attendee_group_id && targetCalendar?.group_id !== existing.attendee_group_id) {
      params.attendee_group_id = null;
    }
  } else {
    delete params.calendar_id;
  }
  if (params.attendee_group_id !== undefined && params.attendee_group_id !== null && params.attendee_group_id !== targetCalendar.group_id) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, "Attendee group must match the calendar group", 400);
  }
  if (targetCalendarId && existing.attendee_group_id && existing.attendee_group_id !== targetCalendar.group_id) {
    params.attendee_group_id = null;
  }

  if (existing.parent_event_id && !existing.recurrence_rule && scope !== "this") {
    if (existing.version !== version) throwEventConflict(params, existing);
    const parent = await repo.findEventById(existing.parent_event_id);
    if (parent?.recurrence_rule) {
      const overrideStartIso = new Date(existing.start_at).toISOString();
      return updateEvent(parent.id, userId, parent.version, params, scope, occurrenceStartIso ?? overrideStartIso);
    }
  }

  if (existing.recurrence_rule && scope !== "all") {
    const originalOccurrence = occurrenceStartIso
      ? new Date(occurrenceStartIso)
      : requestedStartAt
        ? new Date(requestedStartAt as string)
        : new Date(existing.start_at);
    const newStart = params.start_at ? new Date(params.start_at as string) : originalOccurrence;
    const duration = new Date(existing.end_at).getTime() - new Date(existing.start_at).getTime();
    const newEnd = params.end_at
      ? new Date(params.end_at as string)
      : new Date(newStart.getTime() + duration);
    assertEndAfterStart(newStart, newEnd);

    if (scope === "this") {
      const seriesId = existing.recurrence_series_id ?? existing.id;
      const mappedOverride = await repo.findOverrideByOccurrence(seriesId, originalOccurrence, true);
      if (mappedOverride?.deleted_at) {
        await assertEventEdit(mappedOverride, userId);
        throwEventConflict(params, mappedOverride, {
          reason: 'target_deleted',
          occurrence_start: originalOccurrence.toISOString(),
          conflicting_fields: [],
        });
      }
      if (mappedOverride) {
        await assertEventEdit(mappedOverride, userId);
        delete params.recurrence_rule;
        delete params.recurrence_until;
        const mergedOverrideChanges = await mergeEventChanges(
          mappedOverride,
          mappedOverride.id === id ? version : Number.NaN,
          params,
          baseValues,
          userId,
        );
        if (Object.keys(mergedOverrideChanges).length === 0) {
          return withReminderOffsets(mappedOverride, userId);
        }
        return updateEvent(
          mappedOverride.id,
          userId,
          mappedOverride.version,
          mergedOverrideChanges,
          "this",
          originalOccurrence.toISOString(),
        );
      }

      const targetDeleted = (existing.recurrence_exceptions ?? []).some(
        (excluded) => new Date(excluded).getTime() === originalOccurrence.getTime(),
      );
      const rule = parseRuleWithDtstart(existing.recurrence_rule, new Date(existing.start_at));
      const targetExists = rule.between(originalOccurrence, originalOccurrence, true).length > 0
        && (!existing.recurrence_until || originalOccurrence <= existing.recurrence_until);
      if (targetDeleted || !targetExists) {
        throwEventConflict(params, existing, {
          reason: 'target_deleted',
          occurrence_start: originalOccurrence.toISOString(),
          conflicting_fields: [],
        });
      }

      const effectiveOccurrence = {
        ...existing,
        start_at: originalOccurrence,
        end_at: new Date(originalOccurrence.getTime() + duration),
      };
      const mergedParams = await mergeEventChanges(
        effectiveOccurrence,
        version,
        params,
        baseValues,
        userId,
      );
      const mergedStart = mergedParams.start_at
        ? new Date(mergedParams.start_at as string)
        : originalOccurrence;
      const mergedEnd = mergedParams.end_at
        ? new Date(mergedParams.end_at as string)
        : new Date(mergedStart.getTime() + duration);
      assertEndAfterStart(mergedStart, mergedEnd);
      const createdResult = await repo.createOccurrenceOverrideWithVersionCheck(
        id,
        existing.version,
        originalOccurrence,
        {
          recurrence_series_id: seriesId,
          calendar_id: existing.calendar_id,
          attendee_group_id: existing.attendee_group_id,
          created_by: existing.created_by,
          title: (mergedParams.title as string | undefined) ?? existing.title,
          description: mergedParams.description !== undefined
            ? mergedParams.description as string | null
            : existing.description,
          start_at: mergedStart,
          end_at: mergedEnd,
          all_day: (mergedParams.all_day as boolean | undefined) ?? existing.all_day,
          location: mergedParams.location !== undefined
            ? mergedParams.location as string | null
            : existing.location,
          label_color: mergedParams.label_color !== undefined
            ? mergedParams.label_color as string | null
            : existing.label_color,
          url: mergedParams.url !== undefined
            ? mergedParams.url as string | null
            : existing.url,
          status: (mergedParams.status as string | undefined) ?? existing.status,
          pinned: (mergedParams.pinned as boolean | undefined) ?? existing.pinned,
        },
      );
      if (!createdResult) throwEventConflict(params, await repo.findEventById(id));
      const created = createdResult.event;
      if (mergedParams.event_reminder_default !== undefined) {
        await reminderRepo.saveDefault(created.id, ReminderRuleSchema.parse(mergedParams.event_reminder_default));
      } else {
        await reminderRepo.copyDefault(existing.id, created.id);
      }
      if (Array.isArray(mergedParams.reminder_offsets)) {
        await saveLegacyPersonalReminderOffsets(created.id, userId, ReminderOffsetsSchema.parse(mergedParams.reminder_offsets));
      } else {
        await copyPersonalReminderOverride(existing.id, created.id, userId);
      }
      await updateOptionalAttendees(existing.id);
      return withReminderOffsets(created, userId);
    }

    if (scope === "this_and_future") {
      const truncateAt = new Date(originalOccurrence.getTime() - 1);
      const mergedParams = await mergeEventChanges(existing, version, params, baseValues, userId);
      const mergedStart = mergedParams.start_at ? new Date(mergedParams.start_at as string) : newStart;
      const mergedEnd = mergedParams.end_at
        ? new Date(mergedParams.end_at as string)
        : new Date(mergedStart.getTime() + duration);
      assertEndAfterStart(mergedStart, mergedEnd);
      const master = await repo.updateEventWithVersionCheck(id, existing.version, { recurrence_until: truncateAt });
      if (!master) throwEventConflict(params, await repo.findEventById(id));
      const created = await repo.createEvent({
        calendar_id: existing.calendar_id,
        attendee_group_id: existing.attendee_group_id,
        created_by: existing.created_by,
        recurrence_series_id: existing.recurrence_series_id ?? existing.id,
        parent_event_id: null,
        title: (mergedParams.title as string | undefined) ?? existing.title,
        description: mergedParams.description !== undefined
          ? mergedParams.description as string | null
          : existing.description,
        start_at: mergedStart,
        end_at: mergedEnd,
        all_day: (mergedParams.all_day as boolean | undefined) ?? existing.all_day,
        location: mergedParams.location !== undefined
          ? mergedParams.location as string | null
          : existing.location,
        label_color: mergedParams.label_color !== undefined
          ? mergedParams.label_color as string | null
          : existing.label_color,
        url: mergedParams.url !== undefined ? mergedParams.url as string | null : existing.url,
        recurrence_rule: (mergedParams.recurrence_rule as string | null | undefined) ?? existing.recurrence_rule,
        recurrence_until: mergedParams.recurrence_until !== undefined
          ? mergedParams.recurrence_until ? new Date(mergedParams.recurrence_until as string) : null
          : existing.recurrence_until,
        status: (mergedParams.status as string | undefined) ?? existing.status,
        pinned: (mergedParams.pinned as boolean | undefined) ?? existing.pinned,
      });
      await accessRepo.copyParticipation(existing.id, created.id);
      await updateOptionalAttendees(created.id);
      await repo.reparentOverrides(id, created.id, originalOccurrence);
      if (mergedParams.event_reminder_default !== undefined) {
        await reminderRepo.saveDefault(created.id, ReminderRuleSchema.parse(mergedParams.event_reminder_default));
      } else {
        await reminderRepo.copyDefault(existing.id, created.id);
      }
      if (Array.isArray(mergedParams.reminder_offsets)) {
        await saveLegacyPersonalReminderOffsets(created.id, userId, ReminderOffsetsSchema.parse(mergedParams.reminder_offsets));
      } else {
        await copyPersonalReminderOverride(existing.id, created.id, userId);
      }
      await propagateSeriesChanges(
        existing.recurrence_series_id ?? existing.id,
        [id, created.id],
        originalOccurrence,
        mergedParams,
        userId,
      );
      return withReminderOffsets(created, userId);
    }
  }

  const mergedParams = await mergeEventChanges(existing, version, params, baseValues, userId);
  const startAt = mergedParams.start_at ? new Date(mergedParams.start_at as string) : new Date(existing.start_at);
  const endAt = mergedParams.end_at ? new Date(mergedParams.end_at as string) : new Date(existing.end_at);
  assertEndAfterStart(startAt, endAt);

  const updateParams: Parameters<typeof repo.updateEventWithVersionCheck>[2] = {};
  if (mergedParams.calendar_id !== undefined) updateParams.calendar_id = mergedParams.calendar_id as string;
  if (mergedParams.attendee_group_id !== undefined) updateParams.attendee_group_id = mergedParams.attendee_group_id as string | null;
  if (mergedParams.title !== undefined) updateParams.title = mergedParams.title as string;
  if (mergedParams.description !== undefined) updateParams.description = mergedParams.description as string | null;
  if (mergedParams.start_at !== undefined) updateParams.start_at = startAt;
  if (mergedParams.end_at !== undefined) updateParams.end_at = endAt;
  if (mergedParams.all_day !== undefined) updateParams.all_day = mergedParams.all_day as boolean;
  if (mergedParams.location !== undefined) updateParams.location = mergedParams.location as string | null;
  if (mergedParams.label_color !== undefined) updateParams.label_color = mergedParams.label_color as string | null;
  if (mergedParams.url !== undefined) updateParams.url = mergedParams.url as string | null;
  if (mergedParams.recurrence_rule !== undefined) updateParams.recurrence_rule = mergedParams.recurrence_rule as string | null;
  if (mergedParams.recurrence_until !== undefined) updateParams.recurrence_until = mergedParams.recurrence_until ? new Date(mergedParams.recurrence_until as string) : null;
  if (mergedParams.status !== undefined) updateParams.status = mergedParams.status as string;
  if (mergedParams.pinned !== undefined) updateParams.pinned = mergedParams.pinned as boolean;
  if (Object.keys(mergedParams).length === 0) {
    return withReminderOffsets(existing, userId);
  }
  const updated = await repo.updateEventWithVersionCheck(id, existing.version, updateParams);
  if (!updated) throwEventConflict(params, await repo.findEventById(id));
  if (updated.attendee_group_id && mergedParams.attendee_group_id !== undefined) {
    await addGroupEventAttendees(getDb(), updated.id, updated.attendee_group_id, updated.created_by);
  }
  await updateOptionalAttendees(existing.parent_event_id ?? updated.id);
  if (mergedParams.event_reminder_default !== undefined) {
    await reminderRepo.saveDefault(updated.id, ReminderRuleSchema.parse(mergedParams.event_reminder_default));
  }
  if (Array.isArray(mergedParams.reminder_offsets)) {
    await saveLegacyPersonalReminderOffsets(updated.id, userId, ReminderOffsetsSchema.parse(mergedParams.reminder_offsets));
  }
  if (scope === "all" && existing.recurrence_rule) {
    await propagateSeriesChanges(
      existing.recurrence_series_id ?? existing.id,
      [updated.id],
      null,
      mergedParams,
      userId,
    );
  }
  return withReminderOffsets(updated, userId);
}

export async function deleteEvent(
  id: string,
  userId: string,
  scope: string = 'this',
  occurrenceStart?: string,
  version?: number,
) {
  const conflictParams = { delete: true, scope, occurrence_start: occurrenceStart, version };
  const event = await repo.findEventById(id);
  if (!event) {
    const deleted = await repo.findEventByIdIncludingDeleted(id);
    if (deleted) {
      await assertEventEdit(deleted, userId);
      throwEventConflict(conflictParams, deleted, {
        reason: 'target_deleted',
        conflicting_fields: [],
      });
    }
    throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Event not found', 404);
  }
  await assertEventEdit(event, userId);
  const deleteWithVersionCheck = async (target: repo.DbEvent) => {
    const deleted = version === undefined
      ? (await repo.softDeleteEvent(target.id), target)
      : await repo.softDeleteEventWithVersionCheck(target.id, version);
    if (!deleted) throwEventConflict(conflictParams, await repo.findEventById(target.id));
    return deleted;
  };

  // Recurring master event: scope decides what to do.
  if (event.recurrence_rule) {
    if (scope === 'all') {
      await deleteWithVersionCheck(event);
      await repo.softDeleteEventsByParent(id);
      return event;
    }
    if (!occurrenceStart) {
      throw new AppError(
        ErrorCodes.VALIDATION_ERROR,
        'occurrence_start is required for scope=this or scope=this_and_future on a recurring event',
        400,
      );
    }
    const occDate = new Date(occurrenceStart);
    const mappedOverride = scope === 'this'
      ? await repo.findOverrideByOccurrence(event.recurrence_series_id ?? event.id, occDate, true)
      : null;
    if (mappedOverride) {
      if (mappedOverride.deleted_at) {
        throwEventConflict(conflictParams, mappedOverride, {
          reason: 'target_deleted',
          occurrence_start: occDate.toISOString(),
          conflicting_fields: [],
        });
      }
      if (version !== undefined && event.version !== version) {
        throwEventConflict(conflictParams, event);
      }
      const deleted = version === undefined
        ? (await repo.softDeleteEvent(mappedOverride.id), mappedOverride)
        : await repo.softDeleteEventWithVersionCheck(mappedOverride.id, mappedOverride.version);
      if (!deleted) throwEventConflict(conflictParams, await repo.findEventById(mappedOverride.id));
      return mappedOverride;
    }
    if (scope === 'this_and_future') {
      // Truncate the parent's recurrence one millisecond before this occurrence,
      // and remove any later child overrides.
      const truncateAt = new Date(occDate.getTime() - 1);
      if (version === undefined) {
        await repo.truncateRecurrence(id, truncateAt);
      } else {
        const updated = await repo.truncateRecurrenceWithVersionCheck(id, truncateAt, version);
        if (!updated) throwEventConflict(conflictParams, await repo.findEventById(id));
      }
      await repo.softDeleteEventsByParent(id, occDate);
      return event;
    }
    // scope === 'this': just exclude this occurrence; do NOT delete the master.
    if (version === undefined) {
      await repo.appendRecurrenceException(id, occDate);
    } else {
      const updated = await repo.appendRecurrenceExceptionWithVersionCheck(id, occDate, version);
      if (!updated) throwEventConflict(conflictParams, await repo.findEventById(id));
    }
    return event;
  }

  // Child override row: just delete the row; the parent series stays intact.
  if (event.parent_event_id) {
    if (scope === 'this_and_future') {
      // Cascade: also truncate the parent series at this point.
      const occDate = new Date(occurrenceStart ?? event.start_at);
      const truncateAt = new Date(occDate.getTime() - 1);
      await deleteWithVersionCheck(event);
      await repo.truncateRecurrence(event.parent_event_id, truncateAt);
      await repo.softDeleteEventsByParent(event.parent_event_id, occDate);
      return event;
    }
    await deleteWithVersionCheck(event);
    return event;
  }

  // Non-recurring single event.
  await deleteWithVersionCheck(event);
  return event;
}

/**
 * Restore previously deleted occurrences of a recurring series within an
 * (optional) [from, to] window. Performs three operations on the master:
 *   1. Removes EXDATE entries (single-occurrence deletes via scope='this')
 *      that fall in the window.
 *   2. Restores soft-deleted child overrides whose `start_at` falls in the
 *      window (these were created by scope='this' edits and then deleted, or
 *      removed by a `this_and_future` delete).
 *   3. If the window extends past the master's `recurrence_until`, extends
 *      (or clears) it so future occurrences are regenerated.
 *
 * Both `from` and `to` are optional ISO strings — omit either to extend the
 * window to -∞/+∞ ("seit immer", "bis immer"). For "single day" the caller
 * passes the same date for both bounds at start-of-day / end-of-day.
 */
export async function restoreOccurrences(
  id: string,
  userId: string,
  fromIso?: string | null,
  toIso?: string | null,
): Promise<repo.DbEvent> {
  const event = await repo.findEventById(id);
  if (!event) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Event not found', 404);
  // If the caller passed an override, operate on its master.
  const masterId = event.recurrence_rule ? event.id : event.parent_event_id ?? event.id;
  const master = masterId === event.id ? event : await repo.findEventById(masterId);
  if (!master) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Series master not found', 404);
  if (!master.recurrence_rule) {
    throw new AppError(ErrorCodes.VALIDATION_ERROR, 'Event is not a recurring series', 400);
  }
  await assertEventEdit(master, userId);

  const from = fromIso ? new Date(fromIso) : null;
  const to = toIso ? new Date(toIso) : null;

  await repo.clearRecurrenceExceptionsInRange(master.id, from, to);
  await repo.restoreSoftDeletedOverrides(master.id, from, to);
  // If the user wants occurrences past the current end (or "bis immer"),
  // extend the master's recurrence_until accordingly.
  if (master.recurrence_until && (to === null || to > master.recurrence_until)) {
    await repo.extendRecurrenceUntil(master.id, to);
  }
  const updated = await repo.findEventById(master.id);
  return withReminderOffsets(updated ?? master, userId);
}

/**
 * Duplicate a single event or an entire series.
 *
 * - Single event: creates a copy with the same fields, suffix " (Kopie)" on
 *   the title, no parent_event_id, no recurrence_exceptions.
 * - Series master: copies the master and ALL active child overrides, re-pointing
 *   each override's `parent_event_id` to the new master so the cloned series
 *   keeps the user's per-occurrence customizations.
 * - Override (single instance of a series): only that override is cloned, with
 *   the parent link cleared (the duplicate becomes a standalone event).
 */
export async function duplicateEvent(id: string, userId: string): Promise<repo.DbEvent> {
  const source = await repo.findEventById(id);
  if (!source) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Event not found', 404);
  await assertEventEdit(source, userId);

  const titleCopy = `${source.title} (Kopie)`;
  const isSeriesMaster = Boolean(source.recurrence_rule);

  const created = await repo.createEvent({
    calendar_id: source.calendar_id,
    attendee_group_id: source.attendee_group_id,
    created_by: userId,
    parent_event_id: null,
    title: titleCopy,
    description: source.description,
    start_at: source.start_at,
    end_at: source.end_at,
    all_day: source.all_day,
    location: source.location,
    label_color: source.label_color,
    url: source.url,
    recurrence_rule: isSeriesMaster ? source.recurrence_rule : null,
    recurrence_until: isSeriesMaster ? source.recurrence_until : null,
    status: source.status,
    pinned: source.pinned,
  });

  if (isSeriesMaster) {
    const overrides = await repo.listOverridesByParent(source.id, false);
    for (const ov of overrides) {
      await repo.createEvent({
        calendar_id: ov.calendar_id,
        attendee_group_id: ov.attendee_group_id,
        created_by: userId,
        parent_event_id: created.id,
        recurrence_series_id: created.recurrence_series_id ?? created.id,
        occurrence_start: ov.occurrence_start,
        title: ov.title,
        description: ov.description,
        start_at: ov.start_at,
        end_at: ov.end_at,
        all_day: ov.all_day,
        location: ov.location,
        label_color: ov.label_color,
        url: ov.url,
        recurrence_rule: null,
        recurrence_until: null,
        status: ov.status,
        pinned: ov.pinned,
      });
    }
  }

  return withReminderOffsets(created, userId);
}
