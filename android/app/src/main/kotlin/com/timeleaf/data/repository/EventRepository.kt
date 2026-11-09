package com.timeleaf.data.repository

import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.network.EventDto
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
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.util.UUID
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
)

enum class EventDeleteResult { SERVER_CONFIRMED, PENDING_SYNC }

@Singleton
class EventRepository @Inject constructor(
    private val eventDao: EventDao,
    private val api: TimeLeafApi,
    private val reminderScheduler: ReminderScheduler,
) {
    fun getEventsInRange(from: Instant, to: Instant): Flow<List<Event>> {
        return eventDao.getEventsInRange(from, to).map { entities ->
            entities.flatMap { entity ->
                val master = entity.toDomain()
                val rule = RecurrenceRule.parseOrNull(entity.recurrenceRule)
                if (rule == null) {
                    listOf(master)
                } else {
                    val duration = java.time.Duration.between(entity.startAt, entity.endAt)
                    rule.expand(entity.startAt, from, to, zoneId = java.time.ZoneOffset.UTC).map { occurrenceStart ->
                        master.copy(
                            startAt = occurrenceStart,
                            endAt = occurrenceStart.plus(duration),
                            occurrenceStartAt = occurrenceStart
                        )
                    }
                }
            }
        }.flowOn(Dispatchers.Default)
    }

    /**
     * Refreshes events for the given calendars in [from, to] by fetching from the API
     * and reconciling the local DB against the authoritative server response.
     *
     * The server's list endpoint only returns non-deleted events, so any local
     * single (non-recurring) event in the window that the server no longer
     * returns has been deleted remotely and is removed. This prevents events
     * that were resurrected by an in-flight refresh (whose upsert landed after a
     * delete) from lingering forever in the UI. Local dirty events and
     * recurring masters are never touched; events synced after this refresh
     * started (e.g. via SSE) are excluded from deletion to avoid a create/refresh
     * race removing a freshly created event.
     */
    suspend fun refresh(calendarIds: List<String>, from: Instant, to: Instant) {
        if (calendarIds.isEmpty()) return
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
                continue
            }
            if (response.error != null) {
                android.util.Log.e("EventRepository", "Failed to fetch events for calendar $calendarId: ${response.error.message}")
                continue
            }
            val dtos = collapseExpandedRecurringRows(response.data.orEmpty(), now)
            val entities = dtos.map { it.toEntity(syncedAt = now) }
            if (entities.isNotEmpty()) {
                eventDao.upsertAll(entities)
            }

            // Reconcile remote deletions: drop local non-recurring, non-dirty
            // events in this window that the server no longer returns.
            val serverIds = dtos.mapTo(HashSet()) { it.id }
            val staleIds = eventDao.getReconcilableIdsInRange(calendarId, from, to, now)
                .filter { it !in serverIds }
            if (staleIds.isNotEmpty()) {
                eventDao.deleteByIds(staleIds)
            }
        }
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
            if (dto.recurrence_rule.isNullOrBlank()) {
                nonRecurring += dto
                continue
            }

            val current = recurringById[dto.id]
            if (current == null) {
                recurringById[dto.id] = dto
                continue
            }

            val currentStart = parseInstant(current.start_at, now)
            val nextStart = parseInstant(dto.start_at, now)
            if (nextStart.isBefore(currentStart)) {
                recurringById[dto.id] = dto
            }
        }

        return nonRecurring + recurringById.values
    }

    suspend fun saveEvent(
        existing: Event,
        calendarId: String,
        title: String,
        description: String?,
        startAt: Instant,
        endAt: Instant,
        allDay: Boolean,
        location: String?,
        url: String?,
        recurrenceRule: String?,
    ) {
        check(existing.canEdit || existing.syncedAt == null) { "Event is read-only" }
        if (existing.syncedAt == null && existing.isDirty) {
            val response = api.createEvent(
                mapOf(
                    "calendar_id" to calendarId,
                    "title" to title,
                    "description" to description,
                    "start_at" to startAt.toString(),
                    "end_at" to endAt.toString(),
                    "all_day" to allDay,
                    "location" to location,
                    "url" to url,
                    "label_color" to existing.labelColor,
                    "recurrence_rule" to recurrenceRule,
                    "pinned" to existing.pinned,
                    "participant_ids" to existing.participantIds,
                    "optional_participant_ids" to existing.participantIds,
                    "attendee_group_id" to existing.attendeeGroupId,
                )
            )
            val dto = response.data
                ?: throw IllegalStateException(response.error?.message ?: "Failed to create event")
            eventDao.delete(existing.id)
            eventDao.upsert(
                dto.toEntity(syncedAt = Instant.now(), isDirty = false).copy(
                    participantIds = existing.participantIds,
                    optionalParticipantIds = existing.participantIds,
                    attendeeGroupId = dto.attendee_group_id ?: existing.attendeeGroupId,
                )
            )
            return
        }

        try {
            val response = api.updateEvent(
                existing.id,
                occurrenceStart = null,
                changes = mapOf(
                    "calendar_id" to calendarId,
                    "title" to title,
                    "description" to description,
                    "start_at" to startAt.toString(),
                    "end_at" to endAt.toString(),
                    "all_day" to allDay,
                    "location" to location,
                    "url" to url,
                    "label_color" to existing.labelColor,
                    "recurrence_rule" to recurrenceRule,
                    "pinned" to existing.pinned,
                    "version" to existing.version,
                )
            )
            val dto = response.data
                ?: throw IllegalStateException(response.error?.message ?: "Failed to update event")
            eventDao.upsert(dto.toEntity(syncedAt = Instant.now(), isDirty = false))
        } catch (e: HttpException) {
            if (e.code() == 404) {
                eventDao.delete(existing.id)
            }
            throw e
        }
    }

    suspend fun deleteEvent(existing: Event) {
        check(existing.canEdit || existing.syncedAt == null) { "Event is read-only" }
        if (existing.syncedAt == null && existing.isDirty) {
            eventDao.delete(existing.id)
            return
        }

        try {
            api.deleteEvent(existing.id, scope = "all", occurrenceStart = null)
        } finally {
            eventDao.delete(existing.id)
        }
    }

    suspend fun getEvent(id: String): Event? = eventDao.getEventById(id)?.toDomain()

    suspend fun eventsForPeople(personIds: Set<String>, from: Instant, to: Instant, match: String): List<Event> {
        val response = api.getPeopleEvents(personIds.sorted().joinToString(","), from.toString(), to.toString(), match)
        check(response.error == null) { response.error?.message ?: "Could not load events" }
        return response.data.orEmpty().map { it.toEntity(Instant.now(), false).toDomain() }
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
        )
        eventDao.upsert(entity)
        reminderScheduler.schedule(entity, now)

        try {
            val response = api.createEvent(draft.toApiPayload())
            response.data?.let { dto ->
                eventDao.delete(tempId)
                val synced = entity.copy(
                    id = dto.id,
                    createdBy = dto.created_by,
                    version = dto.version,
                    isDirty = false,
                    syncedAt = now,
                )
                eventDao.upsert(synced)
                // Re-arm alarms under the canonical server id; the temp-id
                // alarms are cancelled first to avoid duplicate notifications.
                reminderScheduler.cancel(tempId, draft.reminderOffsets)
                reminderScheduler.schedule(synced, now)
                return dto.id
            }
        } catch (_: Exception) {
            // Keep the dirty row for the next sync.
        }
        return tempId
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
                eventDao.upsert(staged.copy(
                    version = dto.version,
                    isDirty = false,
                    pendingScope = "this",
                    pendingOccurrenceStart = null,
                    syncedAt = now,
                ))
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
        eventDao.upsert(existing.copy(
            isDeleted = true,
            isDirty = true,
            pendingScope = scope.apiValue,
            pendingOccurrenceStart = occurrenceStart,
            updatedAt = Instant.now(),
        ))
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
            )
        } catch (failure: HttpException) {
            restoreAfterRejection(permissionDenied = failure.code() == 403)
            if (failure.code() == 403) throw ApiFailureException("FORBIDDEN")
            throw IllegalStateException(failure.message(), failure)
        } catch (_: Exception) {
            // MutationQueue will retry.
            return EventDeleteResult.PENDING_SYNC
        }
        response.error?.let { error ->
            restoreAfterRejection(permissionDenied = error.code == "FORBIDDEN")
            throw ApiFailureException(error.code)
        }
        eventDao.delete(eventId)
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
    val payload = linkedMapOf<String, Any?>(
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
    )
    if (version != null) payload["version"] = version
    return payload
}
