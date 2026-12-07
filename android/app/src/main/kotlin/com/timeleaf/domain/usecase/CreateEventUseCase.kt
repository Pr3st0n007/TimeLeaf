package com.timeleaf.domain.usecase

import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.network.ApiFailureException
import com.timeleaf.data.network.TimeLeafApi
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import com.timeleaf.data.repository.toEntity
import com.timeleaf.domain.model.EventReminderRule
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import java.io.IOException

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
    val eventReminderDefault: EventReminderRule? = null,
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
            eventReminderDefault = params.eventReminderDefault,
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
            filterPersonIds = params.participantIds.distinct(),
            attendeesLoaded = true,
        )
        eventDao.upsert(entity)

        val response = try {
            val payload = linkedMapOf<String, Any?>(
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
                    "client_request_id" to tempId,
                )
            params.eventReminderDefault?.let { rule ->
                payload.remove("reminder_offsets")
                payload["event_reminder_default"] = mapOf(
                        "mode" to rule.mode,
                        "reminder_offsets" to rule.reminderOffsets,
                        "time_of_day" to rule.timeOfDay,
                        "repeat_minutes" to rule.repeatMinutes,
                    )
            }
            api.createEvent(payload)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: HttpException) {
            if (failure.code() >= 500) return tempId
            throw failure
        } catch (_: IOException) {
            return tempId
        }

        response.error?.let { throw ApiFailureException(it.code) }
        if (response.data != null) {
            eventDao.delete(tempId)
            eventDao.upsert(
                response.data.toEntity().copy(
                    participantIds = params.participantIds.distinct(),
                    optionalParticipantIds = params.optionalParticipantIds.distinct(),
                    attendeeGroupId = response.data.attendeeGroupId ?: params.attendeeGroupId,
                    attendeesLoaded = true,
                    filterPersonIds = params.participantIds.distinct(),
                )
            )
            return response.data.id
        }
        throw IllegalStateException("API returned no data")
    }
}
