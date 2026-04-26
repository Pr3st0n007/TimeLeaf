package com.timeleaf.data.repository

import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.entity.EventEntity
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
) {
    fun getEventsInRange(from: Instant, to: Instant): Flow<List<Event>> {
        return eventDao.getEventsInRange(from, to).map { entities ->
            entities.map { it.toDomain() }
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
