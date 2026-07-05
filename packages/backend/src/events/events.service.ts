import { RRule } from 'rrule';
import { AppError, ErrorCodes, ConflictError } from '@timeleaf/shared';
import * as repo from './events.repo.js';
import { findMemberByCalendarAndUser, listCalendarsForUser } from '../calendars/calendars.repo.js';

function parseRuleWithDtstart(ruleString: string, dtstart: Date): RRule {
  // RRule.fromString silently defaults dtstart to `new Date()` ("today") when the
  // rule string omits DTSTART, which makes every series appear to start today.
  // Force the master event's start_at as the anchor instead.
  const opts = RRule.parseString(ruleString);
  return new RRule({ ...opts, dtstart });
}

export async function listEvents(userId: string, calendarId: string, start: string, end: string) {
  const member = await findMemberByCalendarAndUser(calendarId, userId);
  if (!member || !member.accepted_at) {
    throw new AppError(ErrorCodes.FORBIDDEN, 'Not a member of this calendar', 403);
  }
  const startDate = new Date(start);
  const endDate = new Date(end);
  const events = await repo.listEvents({ calendarIds: [calendarId], start: startDate, end: endDate });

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
      set.add(new Date(event.start_at).getTime());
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
          });
        }
      } catch {
        expanded.push(event);
      }
    } else {
      expanded.push(event);
    }
  }
  return expanded;
}

export async function getEvent(id: string, userId: string) {
  const event = await repo.findEventById(id);
  if (!event) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Event not found', 404);
  const member = await findMemberByCalendarAndUser(event.calendar_id, userId);
  if (!member || !member.accepted_at) throw new AppError(ErrorCodes.FORBIDDEN, 'Access denied', 403);
  return event;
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
  if (calendars.length === 0) return [];
  return repo.searchEvents({
    calendarIds: calendars.map((c) => c.id),
    query: trimmed,
    limit: cap,
  });
}

export async function createEvent(userId: string, params: {
  calendar_id: string;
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
}) {
  const member = await findMemberByCalendarAndUser(params.calendar_id, userId);
  if (!member || !member.accepted_at) throw new AppError(ErrorCodes.FORBIDDEN, 'Not a member of this calendar', 403);
  const event = await repo.createEvent({
    calendar_id: params.calendar_id,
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
  if (params.reminder_offsets && params.reminder_offsets.length > 0) {
    await repo.upsertEventReminders(event.id, userId, params.reminder_offsets);
  }
  return event;
}

export async function updateEvent(
  id: string,
  userId: string,
  version: number,
  params: Record<string, unknown>,
  scope: string = 'this',
  occurrenceStartIso?: string,
) {
  const existing = await repo.findEventById(id);
  if (!existing) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Event not found', 404);
  const member = await findMemberByCalendarAndUser(existing.calendar_id, userId);
  if (!member || !member.accepted_at) throw new AppError(ErrorCodes.FORBIDDEN, 'Access denied', 403);

  // If the user is moving the event to a different calendar, they must also
  // be an accepted member of the target calendar. We only allow the move on
  // the 'all' scope (or non-recurring events) — moving a single occurrence
  // out of a series to another calendar would silently dissociate it from
  // its master and is not a documented use case here.
  const targetCalendarId = typeof params.calendar_id === 'string' ? params.calendar_id : undefined;
  if (targetCalendarId && targetCalendarId !== existing.calendar_id) {
    if (scope !== 'all' && (existing.recurrence_rule || existing.parent_event_id)) {
      throw new AppError(
        ErrorCodes.VALIDATION_ERROR,
        'Changing the calendar is only supported for the entire series.',
        400,
      );
    }
    const targetMember = await findMemberByCalendarAndUser(targetCalendarId, userId);
    if (!targetMember || !targetMember.accepted_at) {
      throw new AppError(ErrorCodes.FORBIDDEN, 'You are not a member of the target calendar', 403);
    }
  } else {
    // Drop a no-op calendar_id so it never reaches the repo update params.
    delete params.calendar_id;
  }

  // If the user clicked a single-occurrence override (parent_event_id set, no
  // recurrence_rule of its own) and chose a series-wide scope, redirect the
  // operation to the parent master so "ab diesem Termin" / "komplette Serie"
  // do what the user expects. The override's own start_at acts as the
  // occurrence boundary.
  if (existing.parent_event_id && !existing.recurrence_rule && scope !== 'this') {
    const parent = await repo.findEventById(existing.parent_event_id);
    if (parent && parent.recurrence_rule) {
      const overrideStartIso = typeof existing.start_at === 'string'
        ? existing.start_at
        : new Date(existing.start_at).toISOString();
      return updateEvent(parent.id, userId, parent.version, params, scope, occurrenceStartIso ?? overrideStartIso);
    }
  }

  // Apply recurrence-aware scope logic for recurring events
  if (existing.recurrence_rule && scope !== 'all') {
    // The original occurrence date (before any time change) is needed to suppress
    // the un-modified instance from the expanded series. The client passes it via
    // the `occurrence_start` query param; fall back to the new start_at (or the
    // master's start_at) for legacy callers.
    const originalOccurrence = occurrenceStartIso
      ? new Date(occurrenceStartIso)
      : params.start_at
        ? new Date(params.start_at as string)
        : new Date(existing.start_at);
    const newStart = params.start_at
      ? new Date(params.start_at as string)
      : originalOccurrence;
    const duration = new Date(existing.end_at).getTime() - new Date(existing.start_at).getTime();

    if (scope === 'this') {
      // Create a single-occurrence child override anchored at the (possibly new)
      // start time. The override's start_at is what FullCalendar renders, while
      // the original occurrence date is added to the master's EXDATE list so we
      // don't render both the calculated occurrence AND the override.
      const overrideEnd = params.end_at
        ? new Date(params.end_at as string)
        : new Date(newStart.getTime() + duration);
      const created = await repo.createEvent({
        calendar_id: existing.calendar_id,
        created_by: userId,
        parent_event_id: id,
        title: (params.title as string | undefined) ?? existing.title,
        description: (params.description as string | null | undefined) ?? existing.description,
        start_at: newStart,
        end_at: overrideEnd,
        all_day: (params.all_day as boolean | undefined) ?? existing.all_day,
        location: (params.location as string | null | undefined) ?? existing.location,
        label_color: (params.label_color as string | null | undefined) ?? existing.label_color,
        url: (params.url as string | null | undefined) ?? existing.url,
        recurrence_rule: null,
        recurrence_until: null,
        status: (params.status as string | undefined) ?? existing.status,
        pinned: (params.pinned as boolean | undefined) ?? existing.pinned,
      });
      // EXDATE the original occurrence so it isn't rendered alongside the override.
      // Without this, changing the time of a single occurrence produces a duplicate:
      // the un-modified expansion at the old time AND the override at the new time.
      await repo.appendRecurrenceException(id, originalOccurrence);
      return created;
    }

    if (scope === 'this_and_future') {
      // Truncate the parent's recurrence one millisecond before this occurrence,
      // then create a new series starting from this occurrence with the updated fields.
      const truncateAt = new Date(originalOccurrence.getTime() - 1);
      await repo.updateEventWithVersionCheck(id, version, { recurrence_until: truncateAt });
      const newEnd = params.end_at
        ? new Date(params.end_at as string)
        : new Date(newStart.getTime() + duration);
      const created = await repo.createEvent({
        calendar_id: existing.calendar_id,
        created_by: userId,
        parent_event_id: id,
        title: (params.title as string | undefined) ?? existing.title,
        description: (params.description as string | null | undefined) ?? existing.description,
        start_at: newStart,
        end_at: newEnd,
        all_day: (params.all_day as boolean | undefined) ?? existing.all_day,
        location: (params.location as string | null | undefined) ?? existing.location,
        label_color: (params.label_color as string | null | undefined) ?? existing.label_color,
        url: (params.url as string | null | undefined) ?? existing.url,
        recurrence_rule: (params.recurrence_rule as string | null | undefined) ?? existing.recurrence_rule,
        recurrence_until: existing.recurrence_until,
        status: (params.status as string | undefined) ?? existing.status,
        pinned: (params.pinned as boolean | undefined) ?? existing.pinned,
      });
      // Re-parent any single-occurrence overrides that fell into the new
      // sub-series so the user's prior customizations (e.g. time changes for
      // specific days) are preserved on the new master.
      await repo.reparentOverrides(id, created.id, originalOccurrence);
      return created;
    }
  }

  // 'all' scope or non-recurring: update the master event directly
  const updateParams: Parameters<typeof repo.updateEventWithVersionCheck>[2] = {};
  if (params.calendar_id !== undefined) updateParams.calendar_id = params.calendar_id as string;
  if (params.title !== undefined) updateParams.title = params.title as string;
  if (params.description !== undefined) updateParams.description = params.description as string | null;
  if (params.start_at !== undefined) updateParams.start_at = new Date(params.start_at as string);
  if (params.end_at !== undefined) updateParams.end_at = new Date(params.end_at as string);
  if (params.all_day !== undefined) updateParams.all_day = params.all_day as boolean;
  if (params.location !== undefined) updateParams.location = params.location as string | null;
  if (params.label_color !== undefined) updateParams.label_color = params.label_color as string | null;
  if (params.url !== undefined) updateParams.url = params.url as string | null;
  if (params.recurrence_rule !== undefined) updateParams.recurrence_rule = params.recurrence_rule as string | null;
  if (params.recurrence_until !== undefined) updateParams.recurrence_until = params.recurrence_until ? new Date(params.recurrence_until as string) : null;
  if (params.status !== undefined) updateParams.status = params.status as string;
  if (params.pinned !== undefined) updateParams.pinned = params.pinned as boolean;

  const updated = await repo.updateEventWithVersionCheck(id, version, updateParams);
  if (!updated) {
    const current = await repo.findEventById(id);
    throw new ConflictError('Version conflict', {
      your_changes: params,
      current_server_state: current as unknown as Record<string, unknown>,
    });
  }
  if (Array.isArray(params.reminder_offsets)) {
    await repo.upsertEventReminders(updated.id, userId, params.reminder_offsets as number[]);
  }
  return updated;
}

export async function deleteEvent(
  id: string,
  userId: string,
  scope: string = 'this',
  occurrenceStart?: string,
) {
  const event = await repo.findEventById(id);
  if (!event) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Event not found', 404);
  const member = await findMemberByCalendarAndUser(event.calendar_id, userId);
  if (!member || !member.accepted_at) throw new AppError(ErrorCodes.FORBIDDEN, 'Access denied', 403);

  // Recurring master event: scope decides what to do.
  if (event.recurrence_rule) {
    if (scope === 'all') {
      await repo.softDeleteEventsByParent(id);
      await repo.softDeleteEvent(id);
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
    if (scope === 'this_and_future') {
      // Truncate the parent's recurrence one millisecond before this occurrence,
      // and remove any later child overrides.
      const truncateAt = new Date(occDate.getTime() - 1);
      await repo.truncateRecurrence(id, truncateAt);
      await repo.softDeleteEventsByParent(id, occDate);
      return event;
    }
    // scope === 'this': just exclude this occurrence; do NOT delete the master.
    await repo.appendRecurrenceException(id, occDate);
    return event;
  }

  // Child override row: just delete the row; the parent series stays intact.
  if (event.parent_event_id) {
    if (scope === 'this_and_future') {
      // Cascade: also truncate the parent series at this point.
      const occDate = new Date(occurrenceStart ?? event.start_at);
      const truncateAt = new Date(occDate.getTime() - 1);
      await repo.truncateRecurrence(event.parent_event_id, truncateAt);
      await repo.softDeleteEventsByParent(event.parent_event_id, occDate);
    }
    await repo.softDeleteEvent(id);
    return event;
  }

  // Non-recurring single event.
  await repo.softDeleteEvent(id);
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
  const member = await findMemberByCalendarAndUser(master.calendar_id, userId);
  if (!member || !member.accepted_at) throw new AppError(ErrorCodes.FORBIDDEN, 'Access denied', 403);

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
  return updated ?? master;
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
  const member = await findMemberByCalendarAndUser(source.calendar_id, userId);
  if (!member || !member.accepted_at) throw new AppError(ErrorCodes.FORBIDDEN, 'Access denied', 403);

  const titleCopy = `${source.title} (Kopie)`;
  const isSeriesMaster = Boolean(source.recurrence_rule);

  const created = await repo.createEvent({
    calendar_id: source.calendar_id,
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
        created_by: userId,
        parent_event_id: created.id,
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

  return created;
}
