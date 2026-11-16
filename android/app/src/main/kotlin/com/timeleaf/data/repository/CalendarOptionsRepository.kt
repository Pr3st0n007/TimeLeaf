package com.timeleaf.data.repository

import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.db.dao.CalendarInviteeDao
import com.timeleaf.data.db.entity.CalendarEntity
import com.timeleaf.data.db.entity.CalendarInviteeEntity
import com.timeleaf.data.network.ApiFailureException
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.network.PersonDto
import com.timeleaf.data.network.TimeLeafApi
import kotlinx.coroutines.CancellationException
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

data class CachedOptions<T>(
    val values: T,
    val isCached: Boolean,
)

@Singleton
class CalendarOptionsRepository @Inject constructor(
    private val calendarDao: CalendarDao,
    private val inviteeDao: CalendarInviteeDao,
    private val api: TimeLeafApi,
) {
    suspend fun calendars(): CachedOptions<List<CalendarDto>> {
        val cached = calendarDao.getAllCalendarsOnce()
        return try {
            val response = api.getCalendars()
            response.error?.let { throw ApiFailureException(it.code) }
            val remote = checkNotNull(response.data) { "Calendar response missing" }
            remote.forEach { calendarDao.upsertRemoteIfClean(it.toEntity()) }
            CachedOptions(remote.filter { it.deletedAt == null }, false)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            if (cached.isEmpty()) throw failure
            CachedOptions(cached.map { it.toDto() }, true)
        }
    }

    suspend fun invitees(calendarId: String): CachedOptions<List<PersonDto>> {
        val cached = inviteeDao.getForCalendar(calendarId)
        return try {
            val response = api.getEventInvitees(calendarId)
            response.error?.let { throw ApiFailureException(it.code) }
            val remote = checkNotNull(response.data) { "Invitee response missing" }
            inviteeDao.replaceForCalendar(calendarId, remote.map { person ->
                CalendarInviteeEntity(
                    calendarId = calendarId,
                    id = person.id,
                    userId = person.userId,
                    displayName = person.displayName,
                    canManage = person.canManage,
                    canRelease = person.canRelease,
                )
            })
            CachedOptions(remote, false)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            if (cached.isEmpty()) throw failure
            CachedOptions(cached.map { it.toDto() }, true)
        }
    }

    suspend fun people(): CachedOptions<List<PersonDto>> {
        val cached = inviteeDao.getAll()
        return try {
            val response = api.getPeople()
            response.error?.let { throw ApiFailureException(it.code) }
            CachedOptions(checkNotNull(response.data) { "People response missing" }, false)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            if (cached.isEmpty()) throw failure
            CachedOptions(cached.distinctBy { it.id }.map { it.toDto() }, true)
        }
    }

    private fun CalendarEntity.toDto() = CalendarDto(
        id = id,
        ownerId = ownerId,
        personalUserId = personalUserId,
        name = name,
        color = color,
        description = description,
        isDefault = isDefault,
        defaultEventDurationMinutes = defaultEventDurationMinutes,
        defaultEventStartHour = defaultEventStartHour,
        defaultEventAssignment = defaultEventAssignment,
        defaultTaskAssignment = defaultTaskAssignment,
        createdAt = createdAt.toString(),
        updatedAt = updatedAt.toString(),
        deletedAt = if (isDeleted) updatedAt.toString() else null,
        groupId = groupId,
        defaultVisibility = defaultVisibility,
        role = role,
    )

    private fun CalendarInviteeEntity.toDto() = PersonDto(
        id = id,
        userId = userId,
        displayName = displayName,
        canManage = canManage,
        canRelease = canRelease,
    )
}
