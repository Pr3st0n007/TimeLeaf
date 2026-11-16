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
    private val inviteesLoadedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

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
            CachedOptions(fetchInvitees(calendarId), false)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            if (cached.isEmpty()) throw failure
            CachedOptions(cached.map { it.toDto() }, true)
        }
    }

    /**
     * Stores the invitee options of every given calendar so the editors can offer people offline
     * without having been opened for that calendar first. Recently loaded calendars are skipped.
     */
    suspend fun primeInvitees(calendarIds: Collection<String>) {
        for (calendarId in calendarIds) {
            val loadedAt = inviteesLoadedAt[calendarId]
            // The stored options are checked too: signing out clears them but not this process state.
            if (loadedAt != null && System.currentTimeMillis() - loadedAt < INVITEE_PRIME_INTERVAL_MS &&
                inviteeDao.getForCalendar(calendarId).isNotEmpty()
            ) continue
            try {
                fetchInvitees(calendarId)
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: java.io.IOException) {
                return
            } catch (_: Exception) {
                // One calendar's rejection must not keep the others from being stored.
            }
        }
    }

    private suspend fun fetchInvitees(calendarId: String): List<PersonDto> {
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
        inviteesLoadedAt[calendarId] = System.currentTimeMillis()
        return remote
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

    private companion object {
        const val INVITEE_PRIME_INTERVAL_MS = 10 * 60 * 1000L
    }
}
