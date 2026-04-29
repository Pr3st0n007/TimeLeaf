import { RRule } from 'rrule';
import { AppError, ErrorCodes, ConflictError } from '@timeleaf/shared';
import * as repo from './events.repo.js';
import { findMemberByCalendarAndUser } from '../calendars/calendars.repo.js';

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
) {
  const existing = await repo.findEventById(id);
  if (!existing) throw new AppError(ErrorCodes.RESOURCE_NOT_FOUND, 'Event not found', 404);
  const member = await findMemberByCalendarAndUser(existing.calendar_id, userId);
  if (!member || !member.accepted_at) throw new AppError(ErrorCodes.FORBIDDEN, 'Access denied', 403);

  // Apply recurrence-aware scope logic for recurring events
  if (existing.recurrence_rule && scope !== 'all') {
    const occurrenceStart = params.start_at
      ? new Date(params.start_at as string)
      : new Date(existing.start_at);
    const duration = new Date(existing.end_at).getTime() - new Date(existing.start_at).getTime();

    if (scope === 'this') {
      // Create a single-occurrence child override; leave the parent series unchanged
      const overrideEnd = params.end_at
        ? new Date(params.end_at as string)
        : new Date(occurrenceStart.getTime() + duration);
      return repo.createEvent({
        calendar_id: existing.calendar_id,
        created_by: userId,
        parent_event_id: id,
        title: (params.title as string | undefined) ?? existing.title,
        description: (params.description as string | null | undefined) ?? existing.description,
        start_at: occurrenceStart,
        end_at: overrideEnd,
        all_day: (params.all_day as boolean | undefined) ?? existing.all_day,
        location: (params.location as string | null | undefined) ?? existing.location,
        label_color: (params.label_color as string | null | undefined) ?? existing.label_color,
        url: (params.url as string | null | undefined) ?? existing.url,
        recurrence_rule: null,
        recurrence_until: null,
        status: (params.status as string | undefined) ?? existing.status,
      });
    }

    if (scope === 'this_and_future') {
      // Truncate the parent's recurrence one millisecond before this occurrence,
      // then create a new series starting from this occurrence with the updated fields.
      const truncateAt = new Date(occurrenceStart.getTime() - 1);
      await repo.updateEventWithVersionCheck(id, version, { recurrence_until: truncateAt });
      const newEnd = params.end_at
        ? new Date(params.end_at as string)
        : new Date(occurrenceStart.getTime() + duration);
      return repo.createEvent({
        calendar_id: existing.calendar_id,
        created_by: userId,
        parent_event_id: id,
        title: (params.title as string | undefined) ?? existing.title,
        description: (params.description as string | null | undefined) ?? existing.description,
        start_at: occurrenceStart,
        end_at: newEnd,
        all_day: (params.all_day as boolean | undefined) ?? existing.all_day,
        location: (params.location as string | null | undefined) ?? existing.location,
        label_color: (params.label_color as string | null | undefined) ?? existing.label_color,
        url: (params.url as string | null | undefined) ?? existing.url,
        recurrence_rule: existing.recurrence_rule,
        recurrence_until: existing.recurrence_until,
        status: (params.status as string | undefined) ?? existing.status,
      });
    }
  }

  // 'all' scope or non-recurring: update the master event directly
  const updateParams: Parameters<typeof repo.updateEventWithVersionCheck>[2] = {};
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
