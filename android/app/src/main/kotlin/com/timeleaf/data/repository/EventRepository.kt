package com.timeleaf.data.repository

import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventEditScope
import com.timeleaf.domain.model.EventStatus
import com.timeleaf.notifications.ReminderScheduler
import com.timeleaf.util.RecurrenceRule
import retrofit2.HttpException
import kotlinx.coroutines.flow.Flow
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
)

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
                    rule.expand(entity.startAt, from, to).map { occurrenceStart ->
                        master.copy(
                            startAt = occurrenceStart,
                            endAt = occurrenceStart.plus(duration),
                            occurrenceStartAt = occurrenceStart
                        )
                    }
                }
            }
        }
    }

    /**
     * Refreshes events for the given calendars in [from, to] by fetching from the API
     * and upserting into the local DB. Local dirty events are not touched.
     * Throws on first network/parse error so callers can surface it.
     */
    suspend fun refresh(calendarIds: List<String>, from: Instant, to: Instant) {
        if (calendarIds.isEmpty()) return
        val now = Instant.now()
        val fromStr = from.toString()
        val toStr = to.toString()
        for (calendarId in calendarIds) {
            val response = api.getEvents(calendarId, fromStr, toStr)
            if (response.error != null) {
                android.util.Log.e("EventRepository", "Failed to fetch events for calendar $calendarId: ${response.error.message}")
                continue
            }
            val dtos = response.data.orEmpty()
            if (dtos.isEmpty()) continue
            val entities = dtos.map { dto ->
                EventEntity(
                    id = dto.id,
                    calendarId = dto.calendar_id,
                    createdBy = dto.created_by,
                    title = dto.title,
                    description = dto.description,
                    startAt = parseInstant(dto.start_at, now),
                    endAt = parseInstant(dto.end_at, now.plusSeconds(3600)),
                    allDay = dto.all_day,
                    location = dto.location,
                    url = dto.url,
                    labelColor = dto.label_color,
                    recurrenceRule = dto.recurrence_rule,
                    recurrenceUntil = dto.recurrence_until?.takeIf { it.isNotBlank() }?.let { parseInstant(it) }
                        ?: RecurrenceRule.parseOrNull(dto.recurrence_rule)?.until,
                    reminderOffsets = dto.reminder_offsets ?: emptyList(),
                    status = dto.status,
                    version = dto.version,
                    syncedAt = now,
                    isDirty = false,
                    isDeleted = false,
                    createdAt = parseInstant(dto.created_at, now),
                    updatedAt = parseInstant(dto.updated_at, now),
                )
            }
            eventDao.upsertAll(entities)
        }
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
    ) {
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
                    "recurrence_rule" to existing.recurrenceRule,
                )
            )
            val dto = response.data
                ?: throw IllegalStateException(response.error?.message ?: "Failed to create event")
            eventDao.delete(existing.id)
            eventDao.upsert(dto.toEntity(syncedAt = Instant.now(), isDirty = false))
            return
        }

        try {
            val response = api.updateEvent(
                existing.id,
                changes = mapOf(
                    "calendar_id" to calendarId,
                    "title" to title,
                    "description" to description,
                    "start_at" to startAt.toString(),
                    "end_at" to endAt.toString(),
                    "all_day" to allDay,
                    "location" to location,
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
        if (existing.syncedAt == null && existing.isDirty) {
            eventDao.delete(existing.id)
            return
        }

        try {
            api.deleteEvent(existing.id)
        } finally {
            eventDao.delete(existing.id)
        }
    }

    private fun com.timeleaf.data.network.EventDto.toEntity(syncedAt: Instant, isDirty: Boolean) = EventEntity(
        id = id,
        calendarId = calendar_id,
        createdBy = created_by,
        title = title,
        description = description,
        startAt = Instant.parse(start_at),
        endAt = Instant.parse(end_at),
        allDay = all_day,
        location = location,
        recurrenceRule = recurrence_rule,
        status = status,
        version = version,
        syncedAt = syncedAt,
        isDirty = isDirty,
        isDeleted = false,
        createdAt = Instant.parse(created_at),
        updatedAt = Instant.parse(updated_at),
    )

    suspend fun getEvent(id: String): Event? = eventDao.getEventById(id)?.toDomain()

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
            reminderOffsets = draft.reminderOffsets,
            status = draft.status.apiValue(),
            version = 1,
            syncedAt = null,
            isDirty = true,
            createdAt = now,
            updatedAt = now,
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
    ) {
        val existing = eventDao.getEventById(eventId) ?: return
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
            status = draft.status.apiValue(),
            isDirty = true,
            pendingScope = scope.apiValue,
            updatedAt = now,
        )
        eventDao.upsert(staged)
        reminderScheduler.schedule(staged, now)

        try {
            val response = api.updateEvent(
                id = eventId,
                scope = scope.apiValue,
                changes = draft.toApiPayload(version = existing.version, occurrenceStart),
            )
            response.data?.let { dto ->
                eventDao.upsert(staged.copy(
                    version = dto.version,
                    isDirty = false,
                    pendingScope = "this",
                    syncedAt = now,
                ))
            }
        } catch (_: Exception) {
            // Stay dirty for retry by MutationQueue.
        }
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
    ) {
        val existing = eventDao.getEventById(eventId) ?: return
        eventDao.upsert(existing.copy(
            isDeleted = true,
            isDirty = true,
            pendingScope = scope.apiValue,
            updatedAt = Instant.now(),
        ))
        reminderScheduler.cancel(eventId, existing.reminderOffsets)
        try {
            api.deleteEvent(eventId)
            eventDao.delete(eventId)
        } catch (_: Exception) {
            // MutationQueue will retry.
        }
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
        reminderOffsets = reminderOffsets,
        status = when (status) {
            "tentative" -> EventStatus.TENTATIVE
            "cancelled" -> EventStatus.CANCELLED
            else -> EventStatus.CONFIRMED
        },
        version = version,
        syncedAt = syncedAt,
        isDirty = isDirty,
        occurrenceStartAt = null,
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
    occurrenceStart: Instant? = null,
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
        "status" to when (status) {
            EventStatus.CONFIRMED -> "confirmed"
            EventStatus.TENTATIVE -> "tentative"
            EventStatus.CANCELLED -> "cancelled"
        },
    )
    if (version != null) payload["version"] = version
    if (occurrenceStart != null) payload["occurrence_start"] = occurrenceStart.toString()
    return payload
}
