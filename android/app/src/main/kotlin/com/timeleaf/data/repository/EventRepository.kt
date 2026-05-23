package com.timeleaf.data.repository

import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EventRepository @Inject constructor(
    private val eventDao: EventDao,
    private val api: TimeLeafApi,
) {
    fun getEventsInRange(from: Instant, to: Instant): Flow<List<Event>> {
        return eventDao.getEventsInRange(from, to).map { entities ->
            entities.map { it.toDomain() }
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
            val dtos = response.data.orEmpty()
            if (dtos.isEmpty()) continue
            val entities = dtos.map { dto ->
                EventEntity(
                    id = dto.id,
                    calendarId = dto.calendar_id,
                    createdBy = dto.created_by,
                    title = dto.title,
                    description = dto.description,
                    startAt = Instant.parse(dto.start_at),
                    endAt = Instant.parse(dto.end_at),
                    allDay = dto.all_day,
                    location = dto.location,
                    recurrenceRule = dto.recurrence_rule,
                    status = dto.status,
                    version = dto.version,
                    syncedAt = now,
                    isDirty = false,
                    isDeleted = false,
                    createdAt = Instant.parse(dto.created_at),
                    updatedAt = Instant.parse(dto.updated_at),
                )
            }
            eventDao.upsertAll(entities)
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
        recurrenceRule = recurrenceRule,
        status = when (status) {
            "tentative" -> EventStatus.TENTATIVE
            "cancelled" -> EventStatus.CANCELLED
            else -> EventStatus.CONFIRMED
        },
        version = version,
    )
}
