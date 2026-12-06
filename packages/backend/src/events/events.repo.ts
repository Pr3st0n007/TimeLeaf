import { getDb } from '../db/index.js';
import type postgres from 'postgres';

export interface DbEvent {
  id: string;
  calendar_id: string;
  attendee_group_id: string | null;
  created_by: string;
  title: string;
  description: string | null;
  start_at: Date;
  end_at: Date;
  all_day: boolean;
  location: string | null;
  label_color: string | null;
  url: string | null;
  recurrence_rule: string | null;
  recurrence_until: Date | null;
  parent_event_id: string | null;
  recurrence_series_id: string | null;
  occurrence_start: Date | null;
  status: string;
  pinned: boolean;
  version: number;
  created_at: Date;
  updated_at: Date;
  deleted_at: Date | null;
  recurrence_exceptions: Date[] | null;
}

export interface DbEventAttendee {
  id: string;
  event_id: string;
  user_id: string;
  display_name: string;
  response_status: string;
  is_optional: boolean;
  created_at: Date;
  updated_at: Date;
}

export async function listEvents(params: {
  calendarIds: string[];
  start: Date;
  end: Date;
}): Promise<DbEvent[]> {
  const sql = getDb();
  return sql<DbEvent[]>`
    SELECT * FROM events
    WHERE calendar_id = ANY(${params.calendarIds}::uuid[])
      AND deleted_at IS NULL
      AND (
        (start_at >= ${params.start} AND start_at < ${params.end})
        OR (end_at > ${params.start} AND end_at <= ${params.end})
        OR (start_at <= ${params.start} AND end_at >= ${params.end})
        OR (parent_event_id IS NOT NULL AND occurrence_start >= ${params.start} AND occurrence_start < ${params.end})
        OR (recurrence_rule IS NOT NULL AND (recurrence_until IS NULL OR recurrence_until >= ${params.start}))
      )
    ORDER BY start_at ASC
  `;
}

export async function findEventById(id: string): Promise<DbEvent | null> {
  const sql = getDb();
  const rows = await sql<DbEvent[]>`SELECT * FROM events WHERE id = ${id} AND deleted_at IS NULL LIMIT 1`;
  return rows[0] ?? null;
}

export async function findEventByIdIncludingDeleted(id: string): Promise<DbEvent | null> {
  const sql = getDb();
  const [event] = await sql<DbEvent[]>`SELECT * FROM events WHERE id = ${id} LIMIT 1`;
  return event ?? null;
}

export async function findEventsByIds(
  ids: string[],
  sql: postgres.Sql | postgres.TransactionSql = getDb(),
): Promise<DbEvent[]> {
  if (ids.length === 0) return [];
  return sql<DbEvent[]>`SELECT * FROM events WHERE id = ANY(${ids}::uuid[])`;
}

export async function findOverrideByOccurrence(
  seriesId: string,
  occurrenceStart: Date,
  includeDeleted = false,
): Promise<DbEvent | null> {
  const sql = getDb();
  const rows = await sql<DbEvent[]>`
    SELECT *
    FROM events
    WHERE recurrence_series_id = ${seriesId}
      AND occurrence_start = ${occurrenceStart}
      AND (${includeDeleted}::boolean OR deleted_at IS NULL)
    ORDER BY deleted_at NULLS FIRST, updated_at DESC
    LIMIT 1
  `;
  return rows[0] ?? null;
}

export async function listCalendarInviteeIds(
  calendarId: string,
  sql: postgres.Sql | postgres.TransactionSql = getDb(),
): Promise<string[]> {
  const rows = await sql<{ id: string }[]>`
    SELECT DISTINCT p.id FROM persons p
    WHERE p.deleted_at IS NULL AND (
      EXISTS (SELECT 1 FROM calendars c WHERE c.id = ${calendarId} AND c.owner_id = p.id)
      OR EXISTS (SELECT 1 FROM calendar_members cm
        WHERE cm.calendar_id = ${calendarId} AND cm.user_id = p.id AND cm.accepted_at IS NOT NULL)
      OR EXISTS (SELECT 1 FROM calendars c JOIN group_members gm ON gm.group_id = c.group_id
        WHERE c.id = ${calendarId} AND gm.person_id = p.id AND gm.accepted_at IS NOT NULL)
    )
  `;
  return rows.map((row) => row.id);
}

export async function listCalendarInviteeIdsByCalendars(
  calendarIds: string[],
  sql: postgres.Sql | postgres.TransactionSql = getDb(),
): Promise<Array<{ calendar_id: string; person_id: string }>> {
  if (calendarIds.length === 0) return [];
  return sql<Array<{ calendar_id: string; person_id: string }>>`
    SELECT DISTINCT c.id AS calendar_id, p.id AS person_id
    FROM calendars c
    JOIN persons p ON p.deleted_at IS NULL AND (
      c.owner_id = p.id
      OR EXISTS (
        SELECT 1 FROM calendar_members cm
        WHERE cm.calendar_id = c.id AND cm.user_id = p.id AND cm.accepted_at IS NOT NULL
      )
      OR EXISTS (
        SELECT 1 FROM group_members gm
        WHERE gm.group_id = c.group_id AND gm.person_id = p.id AND gm.accepted_at IS NOT NULL
      )
    )
    WHERE c.id = ANY(${calendarIds}::uuid[]) AND c.deleted_at IS NULL
    ORDER BY calendar_id, person_id
  `;
}

/**
 * Case-insensitive substring search over title, description, and location
 * across the given calendars, excluding soft-deleted events.
 */
export async function searchEvents(params: {
  userId: string;
  calendarIds: string[];
  query: string;
  limit: number;
}): Promise<DbEvent[]> {
  const sql = getDb();
  const needle = params.query.toLowerCase();
  return sql<DbEvent[]>`
    SELECT * FROM events
    WHERE (calendar_id = ANY(${params.calendarIds}::uuid[])
      OR EXISTS (SELECT 1 FROM event_attendees ea WHERE ea.event_id = COALESCE(events.parent_event_id, events.id) AND ea.user_id = ${params.userId})
      OR EXISTS (SELECT 1 FROM person_shares ps WHERE ps.recipient_id = ${params.userId} AND (
        ps.person_id = (SELECT c.owner_id FROM calendars c WHERE c.id = events.calendar_id)
        OR EXISTS (SELECT 1 FROM event_attendees ea WHERE ea.event_id = COALESCE(events.parent_event_id, events.id) AND ea.user_id = ps.person_id)
      ))
      OR EXISTS (SELECT 1 FROM event_permissions ep WHERE ep.event_id = COALESCE(events.parent_event_id, events.id) AND ep.person_id = ${params.userId}))
      AND deleted_at IS NULL
      AND (
        strpos(lower(title), ${needle}) > 0
        OR strpos(lower(COALESCE(description, '')), ${needle}) > 0
        OR strpos(lower(COALESCE(location, '')), ${needle}) > 0
      )
    ORDER BY start_at DESC
    LIMIT ${params.limit}
  `;
}

export async function createEvent(params: {
  calendar_id: string;
  client_request_id?: string;
  attendee_group_id?: string | null;
  created_by: string;
  parent_event_id?: string | null;
  recurrence_series_id?: string | null;
  occurrence_start?: Date | null;
  title: string;
  description?: string | null;
  start_at: Date;
  end_at: Date;
  all_day?: boolean;
  location?: string | null;
  label_color?: string | null;
  url?: string | null;
  recurrence_rule?: string | null;
  recurrence_until?: Date | null;
  status?: string;
  pinned?: boolean;
}): Promise<DbEvent> {
  return (await createEventWithResult(params)).event;
}

export async function createEventWithResult(params: {
  calendar_id: string;
  client_request_id?: string;
  attendee_group_id?: string | null;
  created_by: string;
  parent_event_id?: string | null;
  recurrence_series_id?: string | null;
  occurrence_start?: Date | null;
  title: string;
  description?: string | null;
  start_at: Date;
  end_at: Date;
  all_day?: boolean;
  location?: string | null;
  label_color?: string | null;
  url?: string | null;
  recurrence_rule?: string | null;
  recurrence_until?: Date | null;
  status?: string;
  pinned?: boolean;
}): Promise<{ event: DbEvent; created: boolean }> {
  const sql = getDb();
  const rows = await sql<DbEvent[]>`
    INSERT INTO events (calendar_id, client_request_id, attendee_group_id, created_by, parent_event_id, recurrence_series_id, occurrence_start, title, description, start_at, end_at, all_day, location, label_color, url, recurrence_rule, recurrence_until, status, pinned)
    VALUES (
      ${params.calendar_id}, ${params.client_request_id ?? null}, ${params.attendee_group_id ?? null}, ${params.created_by}, ${params.parent_event_id ?? null},
      ${params.recurrence_series_id ?? null}, ${params.occurrence_start ?? null}, ${params.title}, ${params.description ?? null},
      ${params.start_at}, ${params.end_at}, ${params.all_day ?? false},
      ${params.location ?? null}, ${params.label_color ?? null}, ${params.url ?? null}, ${params.recurrence_rule ?? null}, ${params.recurrence_until ?? null},
      ${params.status ?? 'confirmed'}, ${params.pinned ?? false}
    )
    ON CONFLICT (created_by, client_request_id) WHERE client_request_id IS NOT NULL DO NOTHING
    RETURNING *
  `;
  if (rows[0]) {
    if (rows[0].recurrence_rule && !rows[0].parent_event_id && !rows[0].recurrence_series_id) {
      const [initialized] = await sql<DbEvent[]>`
        UPDATE events SET recurrence_series_id = id
        WHERE id = ${rows[0].id}
        RETURNING *
      `;
      return { event: initialized ?? rows[0], created: true };
    }
    return { event: rows[0], created: true };
  }
  if (!params.client_request_id) throw new Error('Event insert returned no row');

  const [event] = await sql<DbEvent[]>`
    SELECT id, calendar_id, attendee_group_id, created_by, title, description, start_at, end_at,
      all_day, location, label_color, url, recurrence_rule, recurrence_until, parent_event_id,
    recurrence_series_id, occurrence_start, status, pinned, version, created_at, updated_at,
    deleted_at, recurrence_exceptions
    FROM events
    WHERE created_by = ${params.created_by} AND client_request_id = ${params.client_request_id}
  `;
  if (!event) throw new Error('Idempotent event insert could not find the existing event');
  return { event, created: false };
}

export async function updateEventWithVersionCheck(
  id: string,
  version: number,
  params: {
    calendar_id?: string;
    attendee_group_id?: string | null;
    title?: string;
    description?: string | null;
    start_at?: Date;
    end_at?: Date;
    all_day?: boolean;
    location?: string | null;
    label_color?: string | null;
    url?: string | null;
    recurrence_rule?: string | null;
    recurrence_until?: Date | null;
    status?: string;
    pinned?: boolean;
  },
): Promise<DbEvent | null> {
  const sql = getDb();
  const rows = await sql<DbEvent[]>`
    UPDATE events SET
      calendar_id = COALESCE(${params.calendar_id ?? null}, calendar_id),
      attendee_group_id = CASE WHEN ${params.attendee_group_id !== undefined}::boolean THEN ${params.attendee_group_id ?? null} ELSE attendee_group_id END,
      title = COALESCE(${params.title ?? null}, title),
      description = CASE WHEN ${params.description !== undefined}::boolean THEN ${params.description ?? null} ELSE description END,
      start_at = COALESCE(${params.start_at ?? null}, start_at),
      end_at = COALESCE(${params.end_at ?? null}, end_at),
      all_day = CASE WHEN ${params.all_day !== undefined}::boolean THEN ${params.all_day ?? false} ELSE all_day END,
      location = CASE WHEN ${params.location !== undefined}::boolean THEN ${params.location ?? null} ELSE location END,
      label_color = CASE WHEN ${params.label_color !== undefined}::boolean THEN ${params.label_color ?? null} ELSE label_color END,
      url = CASE WHEN ${params.url !== undefined}::boolean THEN ${params.url ?? null} ELSE url END,
      recurrence_rule = CASE WHEN ${params.recurrence_rule !== undefined}::boolean THEN ${params.recurrence_rule ?? null} ELSE recurrence_rule END,
      recurrence_until = CASE WHEN ${params.recurrence_until !== undefined}::boolean THEN ${params.recurrence_until ?? null} ELSE recurrence_until END,
      status = COALESCE(${params.status ?? null}, status),
      pinned = CASE WHEN ${params.pinned !== undefined}::boolean THEN ${params.pinned ?? false} ELSE pinned END,
      version = version + 1,
      updated_at = now()
    WHERE id = ${id} AND version = ${version} AND deleted_at IS NULL
    RETURNING *
  `;
  return rows[0] ?? null;
}

export async function softDeleteEvent(id: string): Promise<void> {
  const sql = getDb();
  await sql`UPDATE events SET deleted_at = now(), updated_at = now() WHERE id = ${id}`;
}

export async function softDeleteEventWithVersionCheck(id: string, version: number): Promise<DbEvent | null> {
  const sql = getDb();
  const rows = await sql<DbEvent[]>`
    UPDATE events SET deleted_at = now(), updated_at = now(), version = version + 1
    WHERE id = ${id} AND version = ${version} AND deleted_at IS NULL
    RETURNING *
  `;
  return rows[0] ?? null;
}

export async function softDeleteEventsByParent(parentId: string, fromDate?: Date): Promise<void> {
  const sql = getDb();
  if (fromDate) {
    await sql`UPDATE events SET deleted_at = now(), updated_at = now() WHERE parent_event_id = ${parentId} AND start_at >= ${fromDate}`;
  } else {
    await sql`UPDATE events SET deleted_at = now(), updated_at = now() WHERE parent_event_id = ${parentId}`;
  }
}

export async function appendRecurrenceException(eventId: string, occurrenceStart: Date): Promise<void> {
  const sql = getDb();
  // Use array_append + DISTINCT semantics: skip if already present.
  await sql`
    UPDATE events
    SET recurrence_exceptions =
          (SELECT ARRAY(SELECT DISTINCT unnest(array_append(COALESCE(recurrence_exceptions, '{}'), ${occurrenceStart}::timestamptz)))),
        version = version + 1,
        updated_at = now()
    WHERE id = ${eventId} AND deleted_at IS NULL
  `;
}

/** Atomically records an EXDATE only when the client version is current. */
export async function appendRecurrenceExceptionWithVersionCheck(
  eventId: string,
  occurrenceStart: Date,
  version: number,
): Promise<DbEvent | null> {
  const sql = getDb();
  const rows = await sql<DbEvent[]>`
    UPDATE events
    SET recurrence_exceptions =
          (SELECT ARRAY(SELECT DISTINCT unnest(array_append(COALESCE(recurrence_exceptions, '{}'), ${occurrenceStart}::timestamptz)))),
        version = version + 1,
        updated_at = now()
    WHERE id = ${eventId} AND version = ${version} AND deleted_at IS NULL
    RETURNING *
  `;
  return rows[0] ?? null;
}

export async function createOccurrenceOverrideWithVersionCheck(
  masterId: string,
  masterVersion: number,
  occurrenceStart: Date,
  params: {
    recurrence_series_id: string;
    title: string;
    description: string | null;
    start_at: Date;
    end_at: Date;
    all_day: boolean;
    location: string | null;
    label_color: string | null;
    url: string | null;
    status: string;
    pinned: boolean;
    calendar_id: string;
    attendee_group_id: string | null;
    created_by: string;
  },
): Promise<{ event: DbEvent; seriesVersion: number } | null> {
  const sql = getDb();
  const rows = await sql<Array<DbEvent & { series_version: number }>>`
    WITH updated_master AS (
      UPDATE events
      SET recurrence_exceptions =
            (SELECT ARRAY(
              SELECT DISTINCT unnest(
                array_append(COALESCE(recurrence_exceptions, '{}'), ${occurrenceStart}::timestamptz)
              )
            )),
          version = version + 1,
          updated_at = now()
      WHERE id = ${masterId}
        AND version = ${masterVersion}
        AND deleted_at IS NULL
      RETURNING version
    ),
    created_override AS (
      INSERT INTO events (
        calendar_id, attendee_group_id, created_by, parent_event_id,
        recurrence_series_id, occurrence_start, title, description,
        start_at, end_at, all_day, location, label_color, url,
        recurrence_rule, recurrence_until, status, pinned
      )
      SELECT
        ${params.calendar_id}, ${params.attendee_group_id}, ${params.created_by}, ${masterId},
        ${params.recurrence_series_id}, ${occurrenceStart}, ${params.title}, ${params.description},
        ${params.start_at}, ${params.end_at}, ${params.all_day}, ${params.location},
        ${params.label_color}, ${params.url}, NULL, NULL, ${params.status}, ${params.pinned}
      FROM updated_master
      RETURNING *
    )
    SELECT created_override.*, updated_master.version AS series_version
    FROM created_override
    CROSS JOIN updated_master
  `;
  const row = rows[0];
  return row ? { event: row, seriesVersion: row.series_version } : null;
}

export async function truncateRecurrence(eventId: string, until: Date): Promise<void> {
  const sql = getDb();
  await sql`
    UPDATE events
    SET recurrence_until = ${until},
        version = version + 1,
        updated_at = now()
    WHERE id = ${eventId} AND deleted_at IS NULL
  `;
}

export async function truncateRecurrenceWithVersionCheck(
  eventId: string,
  until: Date,
  version: number,
): Promise<DbEvent | null> {
  const sql = getDb();
  const rows = await sql<DbEvent[]>`
    UPDATE events
    SET recurrence_until = ${until},
        version = version + 1,
        updated_at = now()
    WHERE id = ${eventId} AND version = ${version} AND deleted_at IS NULL
    RETURNING *
  `;
  return rows[0] ?? null;
}

/**
 * Re-parent all child overrides of `oldParentId` whose `start_at >= fromDate`
 * to `newParentId`. Used when a user splits a series at a date — overrides
 * that fall into the new sub-series should follow it so prior single-occurrence
 * customizations (e.g. time changes) survive the split.
 */
export async function reparentOverrides(
  oldParentId: string,
  newParentId: string,
  fromDate: Date,
): Promise<void> {
  const sql = getDb();
  await sql`
    UPDATE events
    SET parent_event_id = ${newParentId},
        updated_at = now()
    WHERE parent_event_id = ${oldParentId}
      AND start_at >= ${fromDate}
      AND deleted_at IS NULL
  `;
}

export interface SeriesContentChanges {
  title?: string;
  description?: string | null;
  location?: string | null;
  url?: string | null;
  label_color?: string | null;
  status?: string;
  pinned?: boolean;
}

/**
 * Writes explicitly changed content fields to every live row of a recurring
 * series (individually edited occurrences and split-off segments) except
 * `excludedIds`. With `fromOccurrence`, only rows whose occurrence starts at
 * or after it are changed. Other individual changes on those rows remain.
 */
export async function applySeriesContentChanges(
  seriesId: string,
  excludedIds: string[],
  fromOccurrence: Date | null,
  changes: SeriesContentChanges,
): Promise<string[]> {
  const sql = getDb();
  const has = (field: keyof SeriesContentChanges) => Object.prototype.hasOwnProperty.call(changes, field);
  const rows = await sql<{ id: string }[]>`
    UPDATE events SET
      title = CASE WHEN ${has('title')}::boolean THEN ${changes.title ?? null} ELSE title END,
      description = CASE WHEN ${has('description')}::boolean THEN ${changes.description ?? null} ELSE description END,
      location = CASE WHEN ${has('location')}::boolean THEN ${changes.location ?? null} ELSE location END,
      url = CASE WHEN ${has('url')}::boolean THEN ${changes.url ?? null} ELSE url END,
      label_color = CASE WHEN ${has('label_color')}::boolean THEN ${changes.label_color ?? null} ELSE label_color END,
      status = CASE WHEN ${has('status')}::boolean THEN ${changes.status ?? null} ELSE status END,
      pinned = CASE WHEN ${has('pinned')}::boolean THEN ${changes.pinned ?? false} ELSE pinned END,
      version = version + 1,
      updated_at = now()
    WHERE recurrence_series_id = ${seriesId}
      AND deleted_at IS NULL
      AND NOT (id = ANY(${excludedIds}::uuid[]))
      AND (${fromOccurrence}::timestamptz IS NULL OR COALESCE(occurrence_start, start_at) >= ${fromOccurrence}::timestamptz)
      AND (
        (${has('title')}::boolean AND title IS DISTINCT FROM ${changes.title ?? null})
        OR (${has('description')}::boolean AND description IS DISTINCT FROM ${changes.description ?? null})
        OR (${has('location')}::boolean AND location IS DISTINCT FROM ${changes.location ?? null})
        OR (${has('url')}::boolean AND url IS DISTINCT FROM ${changes.url ?? null})
        OR (${has('label_color')}::boolean AND label_color IS DISTINCT FROM ${changes.label_color ?? null})
        OR (${has('status')}::boolean AND status IS DISTINCT FROM ${changes.status ?? null})
        OR (${has('pinned')}::boolean AND pinned IS DISTINCT FROM ${changes.pinned ?? false})
      )
    RETURNING id
  `;
  return rows.map((row) => row.id);
}

export async function listSeriesEventIds(
  seriesId: string,
  excludedIds: string[],
  fromOccurrence: Date | null,
): Promise<string[]> {
  const sql = getDb();
  const rows = await sql<{ id: string }[]>`
    SELECT id FROM events
    WHERE recurrence_series_id = ${seriesId}
      AND deleted_at IS NULL
      AND NOT (id = ANY(${excludedIds}::uuid[]))
      AND (${fromOccurrence}::timestamptz IS NULL OR COALESCE(occurrence_start, start_at) >= ${fromOccurrence}::timestamptz)
  `;
  return rows.map((row) => row.id);
}

/**
 * Remove EXDATE entries from `recurrence_exceptions` that fall within the
 * (inclusive) [from, to] window. Either bound may be omitted to extend the
 * window to -∞ / +∞ respectively. Used by the "restore deleted occurrences"
 * feature so a user can un-EXDATE a single day or a date range.
 */
export async function clearRecurrenceExceptionsInRange(
  eventId: string,
  from: Date | null,
  to: Date | null,
): Promise<void> {
  const sql = getDb();
  // We KEEP the EXDATE entries that fall OUTSIDE the [from, to] window.
  // Both bounds are optional: a NULL `from` means "-∞", a NULL `to` means
  // "+∞". When BOTH are NULL the window covers all time and every EXDATE
  // entry must be cleared (full restore).
  //
  // Entry `d` is OUTSIDE the window iff:
  //   (from IS NOT NULL AND d < from)   -- before the lower bound
  //   OR (to IS NOT NULL AND d > to)    -- after the upper bound
  // (When both bounds are NULL, neither branch matches and ARRAY_AGG yields
  //  an empty array — wiping all exceptions, which is the desired full-restore.)
  await sql`
    UPDATE events
    SET recurrence_exceptions = (
          SELECT COALESCE(ARRAY_AGG(d ORDER BY d), '{}'::timestamptz[])
          FROM unnest(COALESCE(recurrence_exceptions, '{}'::timestamptz[])) AS d
          WHERE (${from}::timestamptz IS NOT NULL AND d < ${from})
             OR (${to}::timestamptz IS NOT NULL AND d > ${to})
        ),
        version = version + 1,
        updated_at = now()
    WHERE id = ${eventId} AND deleted_at IS NULL
  `;
}

/**
 * Restore previously soft-deleted child overrides of `parentId` whose
 * `start_at` falls in [from, to] (either bound optional). Pairs with
 * `clearRecurrenceExceptionsInRange` and `extendRecurrenceUntil` to give
 * the user a single "restore window" action.
 */
export async function restoreSoftDeletedOverrides(
  parentId: string,
  from: Date | null,
  to: Date | null,
): Promise<void> {
  const sql = getDb();
  await sql`
    UPDATE events
    SET deleted_at = NULL,
        updated_at = now()
    WHERE parent_event_id = ${parentId}
      AND deleted_at IS NOT NULL
      AND (${from}::timestamptz IS NULL OR start_at >= ${from})
      AND (${to}::timestamptz IS NULL OR start_at <= ${to})
  `;
}

/**
 * If the master's `recurrence_until` is set and earlier than `to` (or `to`
 * is null = open-ended), extend it accordingly. No-op if the master already
 * runs unbounded or already past `to`.
 */
export async function extendRecurrenceUntil(eventId: string, to: Date | null): Promise<void> {
  const sql = getDb();
  await sql`
    UPDATE events
    SET recurrence_until = ${to},
        version = version + 1,
        updated_at = now()
    WHERE id = ${eventId}
      AND deleted_at IS NULL
      AND recurrence_until IS NOT NULL
      AND (${to}::timestamptz IS NULL OR recurrence_until < ${to})
  `;
}

/**
 * List all child overrides of a given master event (including soft-deleted
 * ones). Used by the duplicate flow so the entire series including its
 * single-occurrence customizations can be cloned in one shot.
 */
export async function listOverridesByParent(parentId: string, includeDeleted = false): Promise<DbEvent[]> {
  const sql = getDb();
  if (includeDeleted) {
    return sql<DbEvent[]>`SELECT * FROM events WHERE parent_event_id = ${parentId} ORDER BY start_at ASC`;
  }
  return sql<DbEvent[]>`SELECT * FROM events WHERE parent_event_id = ${parentId} AND deleted_at IS NULL ORDER BY start_at ASC`;
}

export async function upsertEventReminders(eventId: string, userId: string, offsets: number[]): Promise<void> {
  const sql = getDb();
  await sql`DELETE FROM event_reminders WHERE event_id = ${eventId} AND user_id = ${userId}`;
  const uniqueOffsets = [...new Set(offsets)];
  if (uniqueOffsets.length === 0) return;
  const rows = uniqueOffsets.map((offset_min) => ({ event_id: eventId, user_id: userId, offset_min }));
  await sql`INSERT INTO event_reminders ${sql(rows)}`;
}

export async function listEventReminderOffsets(eventId: string, userId: string): Promise<number[]> {
  const sql = getDb();
  const rows = await sql<{ offset_min: number }[]>`
    SELECT offset_min
    FROM event_reminders
    WHERE event_id = ${eventId} AND user_id = ${userId}
    ORDER BY offset_min ASC
  `;
  return rows.map((row) => Number(row.offset_min));
}

export async function listAttendeesByEvent(
  eventId: string,
  sql: postgres.Sql | postgres.TransactionSql = getDb(),
): Promise<DbEventAttendee[]> {
  return sql<DbEventAttendee[]>`
    SELECT ea.id, ea.event_id, ea.user_id, p.display_name, ea.response_status, ea.is_optional, ea.created_at, ea.updated_at
    FROM event_attendees ea JOIN persons p ON p.id = ea.user_id
    WHERE ea.event_id = ${eventId} AND p.deleted_at IS NULL
    ORDER BY ea.created_at ASC
  `;
}

export async function listAttendeesByEvents(
  eventIds: string[],
  sql: postgres.Sql | postgres.TransactionSql = getDb(),
): Promise<DbEventAttendee[]> {
  if (eventIds.length === 0) return [];
  return sql<DbEventAttendee[]>`
    SELECT ea.id, ea.event_id, ea.user_id, p.display_name, ea.response_status, ea.is_optional, ea.created_at, ea.updated_at
    FROM event_attendees ea JOIN persons p ON p.id = ea.user_id AND p.deleted_at IS NULL
    WHERE ea.event_id = ANY(${eventIds}::uuid[])
    ORDER BY ea.event_id, ea.created_at, ea.user_id
  `;
}

export async function listAttendeeIdsForEvents(eventIds: string[]): Promise<Array<{ event_id: string; user_id: string }>> {
  if (eventIds.length === 0) return [];
  const sql = getDb();
  return sql<Array<{ event_id: string; user_id: string }>>`
    SELECT e.id AS event_id, ea.user_id
    FROM events e
    JOIN event_attendees ea ON ea.event_id = COALESCE(e.parent_event_id, e.id)
    WHERE e.id = ANY(${eventIds}::uuid[])
      AND ea.response_status <> 'declined'
  `;
}

export async function addAttendee(params: {
  event_id: string;
  user_id: string;
  is_optional?: boolean;
}, sql: postgres.Sql | postgres.TransactionSql = getDb()): Promise<DbEventAttendee> {
  const rows = await sql<Omit<DbEventAttendee, 'display_name'>[]>`
    INSERT INTO event_attendees (event_id, user_id, is_optional)
    VALUES (${params.event_id}, ${params.user_id}, ${params.is_optional ?? false})
    ON CONFLICT (event_id, user_id) DO UPDATE SET updated_at = now()
    RETURNING id, event_id, user_id, response_status, is_optional, created_at, updated_at
  `;
  const [person] = await sql<{ display_name: string }[]>`SELECT display_name FROM persons WHERE id = ${params.user_id}`;
  return { ...rows[0], display_name: person.display_name };
}

export async function setAttendeeOptional(
  eventId: string,
  userId: string,
  isOptional: boolean,
  sql: postgres.Sql | postgres.TransactionSql = getDb(),
): Promise<DbEventAttendee | null> {
  const rows = await sql<Omit<DbEventAttendee, 'display_name'>[]>`
    UPDATE event_attendees
    SET is_optional = ${isOptional}, updated_at = now()
    WHERE event_id = ${eventId} AND user_id = ${userId}
    RETURNING id, event_id, user_id, response_status, is_optional, created_at, updated_at
  `;
  const attendee = rows[0];
  if (!attendee) return null;
  const [person] = await sql<{ display_name: string }[]>`SELECT display_name FROM persons WHERE id = ${userId}`;
  return { ...attendee, display_name: person.display_name };
}

export async function setEventOptionalAttendees(
  eventId: string,
  optionalUserIds: string[],
  sql: postgres.Sql | postgres.TransactionSql = getDb(),
): Promise<void> {
  await sql`
    UPDATE event_attendees
    SET is_optional = user_id = ANY(${optionalUserIds}::uuid[]), updated_at = now()
    WHERE event_id = ${eventId}
  `;
}

export async function removeAttendee(
  eventId: string,
  userId: string,
  sql: postgres.Sql | postgres.TransactionSql = getDb(),
): Promise<void> {
  await sql`DELETE FROM event_attendees WHERE event_id = ${eventId} AND user_id = ${userId}`;
}

export async function updateAttendeeResponse(
  eventId: string,
  userId: string,
  responseStatus: string,
  sql: postgres.Sql | postgres.TransactionSql = getDb(),
): Promise<DbEventAttendee | null> {
  const rows = await sql<Omit<DbEventAttendee, 'display_name'>[]>`
    UPDATE event_attendees SET response_status = ${responseStatus}, updated_at = now()
    WHERE event_id = ${eventId} AND user_id = ${userId}
    RETURNING id, event_id, user_id, response_status, is_optional, created_at, updated_at
  `;
  const attendee = rows[0];
  if (!attendee) return null;
  const [person] = await sql<{ display_name: string }[]>`SELECT display_name FROM persons WHERE id = ${userId}`;
  return { ...attendee, display_name: person.display_name };
}

export async function applyAttendeeRosterMutations(
  eventId: string,
  additions: Array<{ user_id: string; is_optional?: boolean }>,
  removals: string[],
  tx: postgres.TransactionSql,
): Promise<DbEventAttendee[]> {
  if (removals.length > 0) {
    await tx`
      DELETE FROM event_attendees
      WHERE event_id = ${eventId} AND user_id = ANY(${removals}::uuid[])
    `;
  }
  if (additions.length > 0) {
    const rows = additions.map((addition) => ({
      event_id: eventId,
      user_id: addition.user_id,
      is_optional: addition.is_optional ?? false,
    }));
    await tx`
      INSERT INTO event_attendees ${tx(rows)}
      ON CONFLICT (event_id, user_id) DO NOTHING
    `;
  }
  return listAttendeesByEvent(eventId, tx);
}

export async function lockEventRosterTarget(
  eventId: string,
  tx: postgres.TransactionSql,
): Promise<{ event: DbEvent | null; rosterEvent: DbEvent | null }> {
  const [event] = await tx<DbEvent[]>`
    SELECT * FROM events WHERE id = ${eventId} FOR UPDATE
  `;
  if (!event) return { event: null, rosterEvent: null };
  if (!event.parent_event_id) return { event, rosterEvent: event };
  const [rosterEvent] = await tx<DbEvent[]>`
    SELECT * FROM events WHERE id = ${event.parent_event_id} FOR UPDATE
  `;
  return { event, rosterEvent: rosterEvent ?? null };
}
