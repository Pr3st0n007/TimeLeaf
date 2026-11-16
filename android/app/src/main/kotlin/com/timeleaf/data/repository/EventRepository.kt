package com.timeleaf.data.repository

import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.network.EventDto
import com.timeleaf.data.network.EventAttendeeDto
import com.timeleaf.data.network.ApiFailureException
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventEditScope
import com.timeleaf.domain.model.EventStatus
import com.timeleaf.notifications.ReminderScheduler
import com.timeleaf.util.RecurrenceRule
import retrofit2.HttpException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.util.UUID
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Captures all editable fields of an event. Used by both create and
 * update flows so the editor screen has a single payload type.
 */
data class EventDraft(
    val calendarId: String,
    val title: String,
    val description: String?,
    val startAt: Instant,
    val endAt: Instant,
    val allDay: Boolean,
    val location: String?,
    val url: String?,
    val labelColor: String?,
    val recurrenceRule: String?,
    val recurrenceUntil: Instant?,
    val reminderOffsets: List<Int>,
    val status: EventStatus,
    val pinned: Boolean = false,
    val participantIds: List<String> = emptyList(),
    val optionalParticipantIds: List<String> = emptyList(),
    val attendeeSelectionLoaded: Boolean = false,
    val attendeeGroupId: String? = null,
)

enum class EventDeleteResult { SERVER_CONFIRMED, PENDING_SYNC }
data class EventParticipantSelection(val participantIds: Set<String>, val optionalParticipantIds: Set<String>)
data class EventRangeRefreshResult(val refreshedCalendarIds: Set<String>, val failedCalendarIds: Set<String>)
data class PeopleEventsResult(val events: List<Event>, val isCached: Boolean)

@Singleton
class EventRepository @Inject constructor(
    private val eventDao: EventDao,
    private val api: TimeLeafApi,
    private val reminderScheduler: ReminderScheduler,
) {
    suspend fun cachedParticipantSelection(eventId: String): EventParticipantSelection? {
        val entity = eventDao.getEventByIdIncludingDeleted(eventId) ?: return null
        if (!entity.attendeesLoaded) return null
        return EventParticipantSelection(entity.participantIds.toSet(), entity.optionalParticipantIds.toSet())
    }

    suspend fun cacheParticipantSelection(eventId: String, attendees: List<EventAttendeeDto>) {
        val entity = eventDao.getEventByIdIncludingDeleted(eventId) ?: return
        // A queued roster change is the user's intent; the server roster must not replace it.
        if (entity.attendeeSyncPending) return
        val participantIds = attendees.map { it.userId }.distinct()
        val optionalParticipantIds = attendees.filter { it.isOptional }.map { it.userId }.distinct()
        // filterPersonIds stays as synced: unlike this roster it excludes people who declined.
        eventDao.upsert(entity.copy(
            participantIds = participantIds,
            optionalParticipantIds = optionalParticipantIds,
            attendeesLoaded = true,
        ))
    }

    fun getEventsInRange(from: Instant, to: Instant): Flow<List<Event>> {
        return eventDao.getEventsInRange(from, to).map { entities ->
            entities.flatMap { it.occurrencesIn(from, to) }
        }.flowOn(Dispatchers.Default)
    }

    /** Expands a stored row into its visible occurrences, honouring pending scoped deletions. */
    private fun EventEntity.occurrencesIn(from: Instant, to: Instant): List<Event> {
        val master = toDomain()
        val rule = RecurrenceRule.parseOrNull(recurrenceRule) ?: return listOf(master)
        val duration = java.time.Duration.between(startAt, endAt)
        val exceptions = recurrenceExceptions.mapNotNull {
            runCatching { Instant.parse(it) }.getOrNull()
        }.toMutableSet()
        if (isDeleted && pendingScope == "this") {
            pendingOccurrenceStart?.let(exceptions::add)
        }
        val seriesEnd = if (isDeleted && pendingScope == "this_and_future") {
            pendingOccurrenceStart?.minusMillis(1) ?: recurrenceUntil
        } else {
            recurrenceUntil
        }
        return rule.expand(startAt, from, to, zoneId = java.time.ZoneOffset.UTC).asSequence()
            .filter { occurrenceStart -> occurrenceStart !in exceptions }
            .filter { occurrenceStart -> seriesEnd == null || occurrenceStart <= seriesEnd }
            .map { occurrenceStart ->
                master.copy(
                    startAt = occurrenceStart,
                    endAt = occurrenceStart.plus(duration),
                    occurrenceStartAt = occurrenceStart
                )
            }.toList()
    }

    /**
     * Refreshes events for the given calendars in [from, to] by fetching from the API
     * and reconciling the local DB against the authoritative server response.
     *
     * The server's list endpoint only returns non-deleted events, so any local
     * single (non-recurring) event in the window that the server no longer
     * returns has been deleted remotely and is removed. This prevents events
     * that were resurrected by an in-flight refresh (whose upsert landed after a
     * deletion) from lingering forever in the UI. Local dirty events and
     * recurring masters are never touched; events synced after this refresh
     * started (e.g. via SSE) are excluded from deletion to avoid a
     * creation/refresh race removing a freshly created event.
     */
    suspend fun refresh(calendarIds: List<String>, from: Instant, to: Instant): EventRangeRefreshResult {
        if (calendarIds.isEmpty()) return EventRangeRefreshResult(emptySet(), emptySet())
        val refreshed = mutableSetOf<String>()
        val failed = mutableSetOf<String>()
        val now = Instant.now()
        val fromStr = from.toString()
        val toStr = to.toString()
        for (calendarId in calendarIds) {
            val response = try {
                api.getEvents(calendarId, fromStr, toStr)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("EventRepository", "Failed to fetch events for calendar $calendarId", e)
                failed += calendarId
                continue
            }
            if (response.error != null) {
                android.util.Log.e("EventRepository", "Failed to fetch events for calendar $calendarId: ${response.error.message}")
                failed += calendarId
                continue
            }
            val responseEvents = response.data
            if (responseEvents == null) {
                android.util.Log.e("EventRepository", "Failed to fetch events for calendar $calendarId: response data missing")
                failed += calendarId
                continue
            }
            val dtos = collapseExpandedRecurringRows(responseEvents, now)
            val entities = dtos.map { it.toEntity(syncedAt = now) }
            for (entity in entities) {
                if (entity.canEdit) eventDao.upsertRemoteIfClean(entity)
                else eventDao.upsert(entity)
            }

            // Reconcile remote deletions: drop local non-recurring, non-dirty
            // events in this window that the server no longer returns.
            val serverIds = dtos.mapTo(HashSet()) { it.id }
            val staleIds = eventDao.getReconcilableIdsInRange(calendarId, from, to, now)
                .filter { it !in serverIds }
            if (staleIds.isNotEmpty()) {
                eventDao.deleteCleanByIds(staleIds, now)
            }
            refreshed += calendarId
        }
        return EventRangeRefreshResult(refreshed, failed)
    }

    /**
     * The backend list endpoint expands recurring series into occurrences but
     * keeps the same `id` for all expanded rows of a series. If we upsert those
     * rows directly, the last occurrence overwrites the others and the event
     * appears to jump/flicker between months.
     *
     * We collapse expanded rows to one canonical row per recurring event id
     * (earliest start in the fetched window), then expand locally for display.
     */
    private fun collapseExpandedRecurringRows(dtos: List<EventDto>, now: Instant): List<EventDto> {
        if (dtos.isEmpty()) return emptyList()

        val nonRecurring = mutableListOf<EventDto>()
        val recurringById = LinkedHashMap<String, EventDto>()

        for (dto in dtos) {
            if (dto.recurrenceRule.isNullOrBlank()) {
                nonRecurring += dto
                continue
            }

            val current = recurringById[dto.id]
            if (current == null) {
                recurringById[dto.id] = dto
                continue
            }

            val currentStart = parseInstant(current.startAt, now)
            val nextStart = parseInstant(dto.startAt, now)
            if (nextStart.isBefore(currentStart)) {
                recurringById[dto.id] = dto
            }
        }

        return nonRecurring + recurringById.values
    }

    /**
     * Events attended by the given people. The server projection is authoritative while online and
     * is never written to the local store: it is expanded per occurrence and may be restricted, so
     * storing it would replace series masters and leak filter-only rows into the unfiltered views.
     * Pending local work replaces the server row of the same event so offline changes stay visible.
     */
    suspend fun eventsForPeople(
        personIds: Set<String>,
        from: Instant,
        to: Instant,
        match: String,
    ): PeopleEventsResult {
        val local = eventDao.getEventsInRange(from, to).first()
        // filterPersonIds mirrors the server filter (declined people excluded) and is set for local drafts.
        fun EventEntity.matchesPeople(): Boolean =
            if (match == "all") personIds.all { it in filterPersonIds } else personIds.any { it in filterPersonIds }
        val remote = try {
            val response = api.getPeopleEvents(personIds.sorted().joinToString(","), from.toString(), to.toString(), match)
            response.error?.let { throw ApiFailureException(it.code) }
            checkNotNull(response.data) { "People events response missing" }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            if (!failure.isConnectivityFailure() || local.isEmpty()) throw failure
            return PeopleEventsResult(
                local.filter { it.matchesPeople() }.flatMap { it.occurrencesIn(from, to) },
                true,
            )
        }
        val pendingIds = eventDao.getDirtyEvents().mapTo(HashSet()) { it.id }
        val remoteIds = remote.mapTo(HashSet()) { it.id }
        val now = Instant.now()
        val pending = local.filter { entity ->
            entity.isDirty && (entity.matchesPeople() || (!entity.attendeeSyncPending && entity.id in remoteIds))
        }.flatMap { it.occurrencesIn(from, to) }
        val synced = remote.filter { it.id !in pendingIds }.map { it.toEntity(now, false).toDomain() }
        return PeopleEventsResult(synced + pending, false)
    }

    private fun Throwable.isConnectivityFailure(): Boolean = when (this) {
        is IOException -> true
        is HttpException -> code() == 408 || code() == 429 || code() >= 500
        else -> false
    }

    /**
     * Offline-first create. Writes the event with `isDirty=true` locally,
     * then attempts the API call. On success the local row is replaced
     * with the server id/version and cleared of the dirty flag.
     */
    suspend fun createEvent(draft: EventDraft, createdBy: String = ""): String {
        val tempId = UUID.randomUUID().toString()
        val now = Instant.now()
        val entity = EventEntity(
            id = tempId,
            calendarId = draft.calendarId,
            createdBy = createdBy,
            title = draft.title,
            description = draft.description,
            startAt = draft.startAt,
            endAt = draft.endAt,
            allDay = draft.allDay,
            location = draft.location,
            url = draft.url,
            labelColor = draft.labelColor,
            recurrenceRule = draft.recurrenceRule,
            recurrenceUntil = draft.recurrenceUntil
                ?: RecurrenceRule.parseOrNull(draft.recurrenceRule)?.until,
            parentEventId = null,
            reminderOffsets = draft.reminderOffsets,
            pinned = draft.pinned,
            status = draft.status.apiValue(),
            version = 1,
            syncedAt = null,
            isDirty = true,
            createdAt = now,
            updatedAt = now,
            canEdit = true,
            participantIds = draft.participantIds.distinct(),
            optionalParticipantIds = draft.optionalParticipantIds.distinct(),
            filterPersonIds = draft.participantIds.distinct(),
            attendeesLoaded = draft.attendeeSelectionLoaded,
        )
        eventDao.upsert(entity)
        reminderScheduler.schedule(entity, now)

        val response = try {
            api.createEvent(draft.toApiPayload() + ("client_request_id" to tempId))
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: HttpException) {
            if (failure.code() < 500) throw failure
            return tempId
        } catch (failure: IOException) {
            return tempId
        }
        response.error?.let { throw ApiFailureException(it.code) }
        val dto = checkNotNull(response.data) { "Event create response missing" }
        eventDao.delete(tempId)
        val synced = entity.copy(
            id = dto.id,
            createdBy = dto.createdBy,
            version = dto.version,
            isDirty = false,
            syncedAt = now,
        )
        eventDao.upsert(synced)
        reminderScheduler.cancel(tempId, draft.reminderOffsets)
        reminderScheduler.schedule(synced, now)
        return dto.id
    }

    /**
     * Offline-first update. Stages the change locally (with the edit scope
     * the user picked) and triggers the API call. On a successful response
     * the row is updated to the server version and cleared.
     */
    suspend fun updateEvent(
        eventId: String,
        draft: EventDraft,
        scope: EventEditScope = EventEditScope.THIS,
        occurrenceStart: Instant? = null,
    ): String? {
        val existing = eventDao.getEventById(eventId) ?: return null
        check(existing.canEdit || existing.syncedAt == null) { "Event is read-only" }
        val now = Instant.now()
        val staged = existing.copy(
            calendarId = draft.calendarId,
            title = draft.title,
            description = draft.description,
            startAt = draft.startAt,
            endAt = draft.endAt,
            allDay = draft.allDay,
            location = draft.location,
            url = draft.url,
            labelColor = draft.labelColor,
            recurrenceRule = draft.recurrenceRule,
            recurrenceUntil = draft.recurrenceUntil
                ?: RecurrenceRule.parseOrNull(draft.recurrenceRule)?.until,
            reminderOffsets = draft.reminderOffsets,
            pinned = draft.pinned,
            status = draft.status.apiValue(),
            participantIds = if (draft.attendeeSelectionLoaded) draft.participantIds.distinct() else existing.participantIds,
            optionalParticipantIds = if (draft.attendeeSelectionLoaded) {
                draft.optionalParticipantIds.distinct()
            } else existing.optionalParticipantIds,
            filterPersonIds = if (draft.attendeeSelectionLoaded) {
                draft.participantIds.distinct()
            } else existing.filterPersonIds,
            attendeesLoaded = existing.attendeesLoaded || draft.attendeeSelectionLoaded,
            attendeeSyncPending = existing.attendeeSyncPending ||
                (draft.attendeeSelectionLoaded &&
                    (draft.participantIds.toSet() != existing.participantIds.toSet() ||
                        draft.optionalParticipantIds.toSet() != existing.optionalParticipantIds.toSet() ||
                        draft.attendeeGroupId != existing.attendeeGroupId)),
            isDirty = true,
            pendingScope = scope.apiValue,
            pendingOccurrenceStart = occurrenceStart,
            updatedAt = now,
        )
        eventDao.upsert(staged)
        reminderScheduler.schedule(staged, now)

        suspend fun restoreAfterPermissionDenial() {
            val readOnly = existing.copy(isDirty = false, canEdit = false)
            eventDao.upsert(readOnly)
            reminderScheduler.schedule(readOnly, now)
        }

        try {
            val response = api.updateEvent(
                id = eventId,
                scope = scope.apiValue,
                occurrenceStart = occurrenceStart?.toString(),
                changes = draft.toApiPayload(version = existing.version),
            )
            if (response.error?.code == "FORBIDDEN") {
                restoreAfterPermissionDenial()
                throw ApiFailureException("FORBIDDEN")
            }
            return response.data?.let { dto ->
                val synced = staged.copy(
                    version = dto.version,
                    isDirty = staged.attendeeSyncPending,
                    pendingScope = "this",
                    pendingOccurrenceStart = null,
                    syncedAt = now,
                )
                eventDao.replaceIfUnchanged(staged, synced)
                dto.id
            }
        } catch (failure: ApiFailureException) {
            throw failure
        } catch (failure: HttpException) {
            if (failure.code() == 403) {
                restoreAfterPermissionDenial()
                throw ApiFailureException("FORBIDDEN")
            }
        } catch (_: Exception) {
            // Stay dirty for retry by MutationQueue.
        }
        return null
    }

    /**
     * Offline-first delete. Locally marks the row deleted (and, for a
     * recurring instance, records the user's scope choice). The API call
     * is best-effort; the MutationQueue retries on failure.
     */
    suspend fun deleteEvent(
        eventId: String,
        scope: EventEditScope = EventEditScope.THIS,
        occurrenceStart: Instant? = null,
    ): EventDeleteResult {
        val existing = eventDao.getEventById(eventId) ?: return EventDeleteResult.SERVER_CONFIRMED
        check(existing.canEdit || existing.syncedAt == null) { "Event is read-only" }
        val staged = existing.copy(
            isDeleted = true,
            isDirty = true,
            pendingScope = scope.apiValue,
            pendingOccurrenceStart = occurrenceStart,
            updatedAt = Instant.now(),
        )
        eventDao.upsert(staged)
        reminderScheduler.cancel(eventId, existing.reminderOffsets)
        suspend fun restoreAfterRejection(permissionDenied: Boolean = false) {
            val restored = if (permissionDenied) existing.copy(isDirty = false, canEdit = false) else existing
            eventDao.upsert(restored)
            reminderScheduler.schedule(restored, Instant.now())
        }

        val response = try {
            api.deleteEvent(
                id = eventId,
                scope = scope.apiValue,
                occurrenceStart = occurrenceStart?.toString(),
                version = existing.version,
            )
        } catch (failure: HttpException) {
            if (failure.code() == 403) {
                restoreAfterRejection(permissionDenied = true)
                throw ApiFailureException("FORBIDDEN")
            }
            if (failure.code() == 409) return EventDeleteResult.PENDING_SYNC
            restoreAfterRejection()
            throw IllegalStateException(failure.message(), failure)
        } catch (_: Exception) {
            // MutationQueue will retry.
            return EventDeleteResult.PENDING_SYNC
        }
        response.error?.let { error ->
            if (error.code == "CONFLICT") return EventDeleteResult.PENDING_SYNC
            restoreAfterRejection(permissionDenied = error.code == "FORBIDDEN")
            throw ApiFailureException(error.code)
        }
        if (existing.recurrenceRule != null && scope != EventEditScope.ALL) {
            val synced = staged.copy(
                isDeleted = false,
                isDirty = false,
                pendingScope = "this",
                pendingOccurrenceStart = null,
                recurrenceExceptions = if (scope == EventEditScope.THIS && occurrenceStart != null) {
                    (existing.recurrenceExceptions + occurrenceStart.toString()).distinct()
                } else {
                    existing.recurrenceExceptions
                },
                recurrenceUntil = if (scope == EventEditScope.THIS_AND_FUTURE && occurrenceStart != null) {
                    occurrenceStart.minusMillis(1)
                } else {
                    existing.recurrenceUntil
                },
                version = existing.version + 1,
                syncedAt = Instant.now(),
            )
            eventDao.replaceIfUnchanged(staged, synced)
            reminderScheduler.schedule(synced, Instant.now())
        } else {
            eventDao.delete(eventId)
        }
        return EventDeleteResult.SERVER_CONFIRMED
    }

    private fun EventEntity.toDomain() = Event(
        id = id,
        calendarId = calendarId,
        createdBy = createdBy,
        title = title,
        description = description,
        startAt = startAt,
        endAt = endAt,
        allDay = allDay,
        location = location,
        url = url,
        labelColor = labelColor,
        recurrenceRule = recurrenceRule,
        recurrenceUntil = recurrenceUntil,
        parentEventId = parentEventId,
        reminderOffsets = reminderOffsets,
        pinned = pinned,
        status = when (status) {
            "tentative" -> EventStatus.TENTATIVE
            "cancelled" -> EventStatus.CANCELLED
            else -> EventStatus.CONFIRMED
        },
        version = version,
        syncedAt = syncedAt,
        isDirty = isDirty,
        occurrenceStartAt = null,
        canEdit = canEdit,
        visibility = visibility,
        participantIds = participantIds,
        attendeeGroupId = attendeeGroupId,
    )

    private fun parseInstant(value: String?, fallback: Instant = Instant.now()): Instant {
        if (value.isNullOrBlank()) return fallback
        return runCatching { Instant.parse(value) }
            .getOrElse {
                runCatching {
                    // Try parsing without Z (assume UTC)
                    java.time.LocalDateTime.parse(value.replace(" ", "T"))
                        .toInstant(java.time.ZoneOffset.UTC)
                }.getOrDefault(fallback)
            }
    }

    private fun EventStatus.apiValue(): String = when (this) {
        EventStatus.CONFIRMED -> "confirmed"
        EventStatus.TENTATIVE -> "tentative"
        EventStatus.CANCELLED -> "cancelled"
    }
}

/**
 * Builds the JSON payload sent to `POST /events` and `PATCH /events/:id`.
 * The exact field names mirror the Zod schema in `packages/shared`.
 */
internal fun EventDraft.toApiPayload(
    version: Int? = null,
): Map<String, Any?> {
    val payload = linkedMapOf(
        "calendar_id" to calendarId,
        "title" to title,
        "description" to description,
        "start_at" to startAt.toString(),
        "end_at" to endAt.toString(),
        "all_day" to allDay,
        "location" to location,
        "url" to url,
        "label_color" to labelColor,
        "recurrence_rule" to recurrenceRule,
        "recurrence_until" to recurrenceUntil?.toString(),
        "reminder_offsets" to reminderOffsets,
        "pinned" to pinned,
        "status" to when (status) {
            EventStatus.CONFIRMED -> "confirmed"
            EventStatus.TENTATIVE -> "tentative"
            EventStatus.CANCELLED -> "cancelled"
        },
        "attendee_group_id" to attendeeGroupId,
    )
    if (version != null) payload["version"] = version
    return payload
}
