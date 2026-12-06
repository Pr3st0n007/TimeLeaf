package com.timeleaf.data.repository

import android.content.Context
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.db.dao.CalendarInviteeDao
import com.timeleaf.data.db.dao.CollaborationDao
import com.timeleaf.data.db.entity.CalendarEntity
import com.timeleaf.data.db.entity.CalendarInviteeEntity
import com.timeleaf.data.db.entity.OfflineCacheSnapshotEntity
import com.timeleaf.data.network.ApiFailureException
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.network.PersonDto
import com.timeleaf.data.network.TimeLeafApi
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import java.time.Instant
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class CachedOptions<T>(
    val values: T,
    val isCached: Boolean,
)

@Singleton
class CalendarOptionsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val calendarDao: CalendarDao,
    private val inviteeDao: CalendarInviteeDao,
    private val collaborationDao: CollaborationDao,
    private val offlineCollaborationRepository: OfflineCollaborationRepository,
    private val api: TimeLeafApi,
) {
    private val inviteesLoadedAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    suspend fun calendars(): CachedOptions<List<CalendarDto>> {
        val cached = calendarDao.getAllCalendarsOnce()
        val snapshot = owner()?.let { collaborationDao.snapshot(it, CollaborationDao.CALENDARS_KEY) }
        return try {
            val response = api.getCalendars()
            response.error?.let { throw ApiFailureException(it.code) }
            val remote = checkNotNull(response.data) { "Calendar response missing" }
            remote.forEach { calendarDao.upsertRemoteIfClean(it.toEntity()) }
            owner()?.let {
                collaborationDao.upsertSnapshot(
                    OfflineCacheSnapshotEntity(it, CollaborationDao.CALENDARS_KEY, System.currentTimeMillis()),
                )
            }
            CachedOptions(remote.filter { it.deletedAt == null }, false)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            if (failure.isAuthorizationFailure()) {
                owner()?.let {
                    collaborationDao.deleteSnapshot(it, CollaborationDao.CALENDARS_KEY)
                }
                throw failure
            }
            if (snapshot == null && cached.isEmpty()) throw failure
            CachedOptions(cached.map { it.toDto() }, true)
        }
    }

    suspend fun invitees(calendarId: String): CachedOptions<List<PersonDto>> {
        val cached = inviteeDao.getForCalendar(calendarId)
        val snapshot = owner()?.let {
            collaborationDao.snapshot(it, CollaborationDao.calendarInviteesKey(calendarId))
        }
        return try {
            CachedOptions(fetchInvitees(calendarId), false)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            if (failure.isAuthorizationFailure()) {
                inviteeDao.deleteForCalendar(calendarId)
                owner()?.let {
                    collaborationDao.deleteSnapshot(it, CollaborationDao.calendarInviteesKey(calendarId))
                }
                throw failure
            }
            if (snapshot == null && cached.isEmpty()) throw failure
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
            val known = owner()?.let {
                collaborationDao.snapshot(it, CollaborationDao.calendarInviteesKey(calendarId))
            } != null || inviteeDao.getForCalendar(calendarId).isNotEmpty()
            if (loadedAt != null && System.currentTimeMillis() - loadedAt < INVITEE_PRIME_INTERVAL_MS && known) continue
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
        owner()?.let {
            collaborationDao.upsertSnapshot(
                OfflineCacheSnapshotEntity(
                    it,
                    CollaborationDao.calendarInviteesKey(calendarId),
                    System.currentTimeMillis(),
                ),
            )
        }
        inviteesLoadedAt[calendarId] = System.currentTimeMillis()
        return remote
    }

    suspend fun people(): CachedOptions<List<PersonDto>> {
        val result = offlineCollaborationRepository.people()
        return CachedOptions(result.values, result.isCached)
    }

    private fun owner(): String? = runCatching { SessionStore.userId(context) }.getOrNull()

    private fun Throwable.isAuthorizationFailure(): Boolean =
        this is HttpException && code() in setOf(403, 404) ||
            this is ApiFailureException && errorCode in setOf("FORBIDDEN", "RESOURCE_NOT_FOUND", "NOT_FOUND")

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
