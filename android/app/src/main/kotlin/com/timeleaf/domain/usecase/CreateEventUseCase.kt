package com.timeleaf.domain.usecase

import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.network.TimeLeafApi
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import com.timeleaf.data.repository.toEntity

data class CreateEventParams(
    val calendarId: String,
    val title: String,
    val description: String?,
    val startAt: Instant,
    val endAt: Instant,
    val allDay: Boolean = false,
    val location: String? = null,
    val url: String? = null,
    val labelColor: String? = null,
    val recurrenceRule: String? = null,
    val reminderOffsets: List<Int> = emptyList(),
    val pinned: Boolean = false,
    val participantIds: List<String> = emptyList(),
    val optionalParticipantIds: List<String> = emptyList(),
    val attendeeGroupId: String? = null,
)

class CreateEventUseCase @Inject constructor(
    private val api: TimeLeafApi,
    private val eventDao: EventDao,
) {
    suspend operator fun invoke(params: CreateEventParams): String {
        val tempId = UUID.randomUUID().toString()
        val now = Instant.now()
        val entity = EventEntity(
            id = tempId,
            calendarId = params.calendarId,
            createdBy = "",
            title = params.title,
            description = params.description,
            startAt = params.startAt,
            endAt = params.endAt,
            allDay = params.allDay,
            location = params.location,
            url = params.url,
            labelColor = params.labelColor,
            recurrenceRule = params.recurrenceRule,
            reminderOffsets = params.reminderOffsets,
            parentEventId = null,
            pinned = params.pinned,
            status = "confirmed",
            version = 1,
            syncedAt = null,
            isDirty = true,
            createdAt = now,
            updatedAt = now,
            canEdit = true,
            participantIds = params.participantIds.distinct(),
            optionalParticipantIds = params.optionalParticipantIds.distinct(),
            attendeeGroupId = params.attendeeGroupId,
        )
        eventDao.upsert(entity)

        val response = try {
            api.createEvent(
                mapOf(
                    "calendar_id" to params.calendarId,
                    "title" to params.title,
                    "description" to params.description,
                    "start_at" to params.startAt.toString(),
                    "end_at" to params.endAt.toString(),
                    "all_day" to params.allDay,
                    "location" to params.location,
                    "url" to params.url,
                    "label_color" to params.labelColor,
                    "recurrence_rule" to params.recurrenceRule,
                    "reminder_offsets" to params.reminderOffsets,
                    "pinned" to params.pinned,
                    "participant_ids" to params.participantIds.distinct(),
                    "optional_participant_ids" to params.optionalParticipantIds.distinct(),
                    "attendee_group_id" to params.attendeeGroupId,
                )
            )
        } catch (e: Exception) {
            // Keep local with isDirty=true for retry by SyncWorker, but surface the error
            // to the caller so the UI can show feedback instead of silently appearing to succeed.
            throw e
        }

        if (response.data != null) {
            eventDao.delete(tempId)
            eventDao.upsert(
                response.data.toEntity().copy(
                    participantIds = params.participantIds.distinct(),
                    optionalParticipantIds = params.optionalParticipantIds.distinct(),
                    attendeeGroupId = response.data.attendee_group_id ?: params.attendeeGroupId,
                )
            )
            return response.data.id
        } else if (response.error != null) {
            throw IllegalStateException("API error: ${response.error.code} ${response.error.message}")
        }
        throw IllegalStateException("API returned no data")
    }
}
