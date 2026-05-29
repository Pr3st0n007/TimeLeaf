package com.timeleaf.data.repository

import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventEditScope
import com.timeleaf.domain.model.EventStatus
import com.timeleaf.notifications.ReminderScheduler
import com.timeleaf.util.RecurrenceRule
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
            entities.map { it.toDomain() }
        }
    }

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
    )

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
