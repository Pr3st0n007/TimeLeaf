package com.timeleaf.data.repository

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.db.dao.CalendarInviteeDao
import com.timeleaf.data.db.dao.CollaborationDao
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.entity.*
import com.timeleaf.data.network.*
import com.timeleaf.data.sync.ConflictSessionBoundary
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import retrofit2.HttpException
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

class OfflineCacheUnavailableException(resource: String) :
    IllegalStateException("Offline $resource have not been synchronized")

data class OfflineCachedOptions<T>(
    val values: T,
    val isCached: Boolean,
    val loadedAt: Long?,
)

data class OfflinePersonDetails(
    val profileId: String,
    val shares: List<PersonShareDto>,
    val managers: List<PersonManagerDto>,
)

data class PendingAttendeeMutation(
    val eventId: String,
    val baseAttendees: List<EventAttendeeDto>,
    val expectedAttendees: List<EventAttendeeDto>,
    val desiredAttendees: List<EventAttendeeDto>,
    val queuedAt: Long,
    val attemptCount: Int,
    val lastErrorCode: String?,
    val lastErrorMessage: String?,
)

@Singleton
class OfflineCollaborationRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dao: CollaborationDao,
    private val inviteeDao: CalendarInviteeDao,
    private val eventDao: EventDao,
    private val api: TimeLeafApi,
) {
    private val gson = Gson()

    suspend fun people(): OfflineCachedOptions<List<PersonDto>> =
        cacheOrFetch(
            resource = "people",
            key = CollaborationDao.PEOPLE_KEY,
            load = { dao.people(owner()).map(CachedPersonEntity::toDto) },
            fetch = {
                api.getPeople().requiredOfflineData()
            },
            replace = { values, now ->
                dao.replacePeople(owner(), values.map { it.toEntity(owner()) }, now)
            },
        )

    suspend fun groups(): OfflineCachedOptions<List<GroupDto>> =
        cacheOrFetch(
            resource = "groups",
            key = CollaborationDao.GROUPS_KEY,
            load = { dao.groups(owner()).map(CachedGroupEntity::toDto) },
            fetch = {
                api.getGroups().requiredOfflineData()
            },
            replace = { values, now ->
                dao.replaceGroups(owner(), values.map { it.toEntity(owner()) }, now)
            },
        )

    suspend fun groupMembers(groupId: String): OfflineCachedOptions<List<GroupMemberDto>> =
        cacheOrFetch(
            resource = "group members",
            key = CollaborationDao.groupMembersKey(groupId),
            load = { dao.groupMembers(owner(), groupId).map(CachedGroupMemberEntity::toDto) },
            fetch = { api.getGroupMembers(groupId).requiredOfflineData() },
            replace = { values, now ->
                dao.replaceGroupMembers(owner(), groupId, values.map { it.toEntity(owner(), groupId) }, now)
            },
        )

    suspend fun personDetails(personId: String): OfflineCachedOptions<OfflinePersonDetails> {
        val key = CollaborationDao.personDetailsKey(personId)
        val cached = suspend {
            OfflinePersonDetails(
                personId,
                dao.personShares(owner(), personId).map(CachedPersonShareEntity::toDto),
                dao.personManagers(owner(), personId).map(CachedPersonManagerEntity::toDto),
            )
        }
        val loaded = dao.snapshot(owner(), key)?.loadedAt
        return try {
            val remote = OfflinePersonDetails(
                personId,
                api.getPersonShares(personId).requiredOfflineData(),
                api.getPersonManagers(personId).requiredOfflineData(),
            )
            replacePersonDetails(personId, remote, System.currentTimeMillis())
            OfflineCachedOptions(remote, false, System.currentTimeMillis())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (!failure.isOfflineFailure() || loaded == null) {
                if (failure.isAuthorizationFailure()) {
                    dao.deletePersonShares(owner(), personId)
                    dao.deletePersonManagers(owner(), personId)
                    dao.deleteSnapshot(owner(), key)
                }
                throw failure
            }
            OfflineCachedOptions(cached(), true, loaded)
        }
    }

    suspend fun eventAttendees(eventId: String): OfflineCachedOptions<List<EventAttendeeDto>> {
        val pending = pendingAttendeeMutation(eventId)
        if (pending != null) return OfflineCachedOptions(pending.desiredAttendees, true, pending.queuedAt)
        val result = cacheOrFetch(
            resource = "event attendees",
            key = CollaborationDao.eventAttendeesKey(eventId),
            load = { dao.eventAttendees(owner(), eventId).map(CachedEventAttendeeEntity::toDto) },
            fetch = { api.getEventAttendees(eventId).requiredOfflineData() },
            replace = { values, now -> replaceEventAttendees(eventId, values, now) },
        )
        return result
    }

    suspend fun eventPermissions(eventId: String): OfflineCachedOptions<List<EventPermissionDto>> =
        cacheOrFetch(
            resource = "event permissions",
            key = CollaborationDao.eventPermissionsKey(eventId),
            load = { dao.eventPermissions(owner(), eventId).map(CachedEventPermissionEntity::toDto) },
            fetch = { api.getEventPermissions(eventId).requiredOfflineData() },
            replace = { values, now ->
                dao.replaceEventPermissions(owner(), eventId, values.map { it.toEntity(owner(), eventId) }, now)
            },
        )

    suspend fun applySnapshot(
        snapshot: OfflineCollaborationSnapshotDto,
        includeMetadata: Boolean = true,
    ) {
        val currentOwner = owner()
        val now = System.currentTimeMillis()
        if (includeMetadata) {
            dao.replacePeople(currentOwner, snapshot.people.map { it.toEntity(currentOwner) }, now)
            dao.replaceGroups(currentOwner, snapshot.groups.map { it.toEntity(currentOwner) }, now)
            snapshot.groupMembers.forEach {
                dao.replaceGroupMembers(
                    currentOwner,
                    it.groupId,
                    it.members.map { member -> member.toEntity(currentOwner, it.groupId) },
                    now,
                )
            }
            snapshot.personDetails.forEach {
                dao.replacePersonDetails(
                    currentOwner,
                    it.personId,
                    it.shares.map { share -> share.toEntity(currentOwner, it.personId) },
                    it.managers.map { manager -> manager.toEntity(currentOwner, it.personId) },
                    now,
                )
            }
            snapshot.calendarInvitees.forEach {
                inviteeDao.replaceForCalendar(
                    it.calendarId,
                    it.people.map { person ->
                        CalendarInviteeEntity(
                            calendarId = it.calendarId,
                            id = person.id,
                            userId = person.userId,
                            displayName = person.displayName,
                            canManage = person.canManage,
                            canRelease = person.canRelease,
                        )
                    },
                )
                dao.upsertSnapshot(
                    OfflineCacheSnapshotEntity(
                        currentOwner,
                        CollaborationDao.calendarInviteesKey(it.calendarId),
                        now,
                    ),
                )
            }
        }
        val pendingEventIds = dao.pendingAttendeeMutations(currentOwner).mapTo(mutableSetOf()) { it.eventId }
        snapshot.eventAttendees.forEach {
            if (it.eventId !in pendingEventIds) {
                replaceEventAttendees(it.eventId, it.attendees, now)
            }
        }

        snapshot.unavailableEventIds.forEach { eventId ->
            dao.deleteEventAttendees(currentOwner, eventId)
            dao.deleteSnapshot(currentOwner, CollaborationDao.eventAttendeesKey(eventId))
        }
    }

    suspend fun markCalendarSnapshotLoaded() {
        dao.upsertSnapshot(
            OfflineCacheSnapshotEntity(owner(), CollaborationDao.CALENDARS_KEY, System.currentTimeMillis()),
        )
    }

    suspend fun cacheEventAttendees(eventId: String, attendees: List<EventAttendeeDto>) {
        if (pendingAttendeeMutation(eventId) == null) {
            replaceEventAttendees(eventId, attendees, System.currentTimeMillis())
        }
    }

    suspend fun stageParticipantSelection(
        eventId: String,
        participantIds: Set<String>,
        optionalParticipantIds: Set<String>,
    ): Boolean {
        val generation = ConflictSessionBoundary.capture()
        if (!ConflictSessionBoundary.isCurrent(generation)) return false
        val currentOwner = owner()
        val event = eventDao.getEventById(eventId) ?: throw OfflineCacheUnavailableException("event")
        check(event.canEdit || event.syncedAt == null) { "Event is read-only" }
        check(event.visibility == "full") { "Full event details required" }
        val rosterEventId = event.parentEventId ?: event.id
        val existingMutation = dao.pendingAttendeeMutation(currentOwner, rosterEventId)?.toModel()
        val loadedRoster = if (existingMutation == null) eventAttendees(eventId) else null
        val expected = existingMutation?.expectedAttendees ?: loadedRoster!!.values
        val currentDesired = existingMutation?.desiredAttendees ?: expected
        val mutableOptional = optionalParticipantIds.intersect(participantIds)
        val changesExistingOptional = expected.any { attendee ->
            attendee.userId in participantIds && attendee.isOptional != (attendee.userId in mutableOptional)
        }
        if (changesExistingOptional) {
            if (existingMutation != null || loadedRoster?.isCached == true) {
                throw IllegalArgumentException("Offline optional/required changes are not supported")
            }
            return false
        }
        val retained = expected.associateBy { it.userId }
        val people = dao.people(currentOwner).associateBy { it.id }
        val desired = participantIds.map { id ->
            retained[id] ?: currentDesired.firstOrNull { it.userId == id } ?: EventAttendeeDto(
                id = "pending-$id",
                eventId = eventId,
                userId = id,
                responseStatus = "pending",
                displayName = people[id]?.displayName ?: id,
                isOptional = id in mutableOptional,
            )
        }
        val mutation = PendingAttendeeMutationEntity(
            currentOwner,
            rosterEventId,
            gson.toJson(existingMutation?.baseAttendees ?: expected),
            gson.toJson(expected),
            gson.toJson(desired),
            existingMutation?.queuedAt ?: System.currentTimeMillis(),
            existingMutation?.attemptCount ?: 0,
            existingMutation?.lastErrorCode,
            existingMutation?.lastErrorMessage,
        )
        dao.upsertPendingAttendeeMutation(mutation)
        eventFamily(event).forEach { cached ->
            eventDao.upsert(
                cached.copy(
                participantIds = desired.map { it.userId },
                optionalParticipantIds = desired.filter { it.isOptional }.map { it.userId },
                filterPersonIds = desired.filter { it.responseStatus != "declined" }.map { it.userId },
                attendeesLoaded = true,
                attendeeSyncPending = true,
                isDirty = true,
                updatedAt = java.time.Instant.now(),
                ),
            )
        }
        return true
    }

    suspend fun pendingAttendeeMutation(eventId: String): PendingAttendeeMutation? {
        val target = eventDao.getEventByIdIncludingDeleted(eventId)?.parentEventId ?: eventId
        return dao.pendingAttendeeMutation(owner(), target)?.toModel()
    }

    suspend fun pendingAttendeeMutations(): List<PendingAttendeeMutation> =
        dao.pendingAttendeeMutations(owner()).map(PendingAttendeeMutationEntity::toModel)

    fun observePendingAttendeeMutations(): Flow<List<PendingAttendeeMutation>> {
        val currentOwner = SessionStore.userId(context) ?: return kotlinx.coroutines.flow.emptyFlow()
        return dao.observePendingAttendeeMutations(currentOwner).map { rows -> rows.map(PendingAttendeeMutationEntity::toModel) }
    }

    suspend fun recordAttendeeMutationFailure(mutation: PendingAttendeeMutation, code: String, message: String?) {
        val row = dao.pendingAttendeeMutation(owner(), mutation.eventId) ?: return
        dao.upsertPendingAttendeeMutation(
            row.copy(
                attemptCount = row.attemptCount + 1,
                lastErrorCode = code,
                lastErrorMessage = message,
            ),
        )
    }

    suspend fun acknowledgeAttendeeMutation(mutation: PendingAttendeeMutation, server: List<EventAttendeeDto>) {
        val currentOwner = owner()
        val row = dao.pendingAttendeeMutation(currentOwner, mutation.eventId) ?: return
        if (row.toModel() != mutation) return
        dao.deletePendingAttendeeMutation(currentOwner, mutation.eventId)
        eventDao.getEventByIdIncludingDeleted(mutation.eventId)?.let { event ->
            eventFamily(event).forEach { cached ->
                replaceEventAttendees(
                    cached.id,
                    server.map { it.copy(eventId = cached.id) },
                    System.currentTimeMillis(),
                )
                eventDao.upsert(
                    cached.copy(
                    participantIds = server.map { it.userId },
                    optionalParticipantIds = server.filter { it.isOptional }.map { it.userId },
                    filterPersonIds = server.filter { it.responseStatus != "declined" }.map { it.userId },
                    attendeeSyncPending = false,
                    isDirty = cached.syncedAt == null || cached.isDeleted || cached.pendingEventBaseValues != null,
                    ),
                )
            }
        }
    }

    suspend fun acceptServerAttendeeConflict(mutation: PendingAttendeeMutation, server: List<EventAttendeeDto>) =
        acknowledgeAttendeeMutation(mutation, server)

    suspend fun rebaseAttendeeMutation(mutation: PendingAttendeeMutation, server: List<EventAttendeeDto>) {
        val current = dao.pendingAttendeeMutation(owner(), mutation.eventId) ?: return
        if (current.toModel() != mutation) return
        dao.upsertPendingAttendeeMutation(current.copy(expectedAttendeesJson = gson.toJson(server)))
        replaceEventAttendees(mutation.eventId, server, System.currentTimeMillis())
    }

    suspend fun retainAfterAuthorizationFailure(eventId: String) {
        val currentOwner = owner()
        val target = eventDao.getEventByIdIncludingDeleted(eventId)
        val protectedRows = target?.let { eventFamily(it) } ?: listOfNotNull(target)
        (protectedRows.map { it.id } + eventId).distinct().forEach { protectedEventId ->
            dao.deleteEventAttendees(currentOwner, protectedEventId)
            dao.deleteEventPermissions(currentOwner, protectedEventId)
            dao.deleteSnapshot(currentOwner, CollaborationDao.eventAttendeesKey(protectedEventId))
            dao.deleteSnapshot(currentOwner, CollaborationDao.eventPermissionsKey(protectedEventId))
            eventDao.delete(protectedEventId)
        }
    }

    suspend fun replaceEventAttendees(eventId: String, attendees: List<EventAttendeeDto>, loadedAt: Long = System.currentTimeMillis()) {
        dao.replaceEventAttendees(owner(), eventId, attendees.map { it.toEntity(owner(), eventId) }, loadedAt)
    }

    suspend fun replacePersonDetails(personId: String, details: OfflinePersonDetails, loadedAt: Long) {
        dao.replacePersonDetails(
            owner(),
            personId,
            details.shares.map { it.toEntity(owner(), personId) },
            details.managers.map { it.toEntity(owner(), personId) },
            loadedAt,
        )
    }

    fun attendeeMutationRequestFor(mutation: PendingAttendeeMutation): EventAttendeeMutationRequest {
        val expectedById = mutation.expectedAttendees.associateBy { it.userId }
        val baseIds = mutation.baseAttendees.mapTo(mutableSetOf()) { it.userId }
        val desiredById = mutation.desiredAttendees.associateBy { it.userId }
        return EventAttendeeMutationRequest(
            expectedAttendees = mutation.expectedAttendees.map {
                ExpectedEventAttendeeDto(it.userId, it.responseStatus, it.isOptional)
            },
            additions = desiredById.values.filter {
                it.userId !in baseIds && it.userId !in expectedById
            }.map {
                EventAttendeeAdditionDto(it.userId, it.isOptional)
            },
            removals = expectedById.keys.filter {
                it in baseIds && it !in desiredById
            }.toList(),
        )
    }

    private suspend fun <T> cacheOrFetch(
        resource: String,
        key: String,
        load: suspend () -> T,
        fetch: suspend () -> T,
        replace: suspend (T, Long) -> Unit,
    ): OfflineCachedOptions<T> {
        val snapshot = dao.snapshot(owner(), key)
        return try {
            val remote = fetch()
            val loadedAt = System.currentTimeMillis()
            replace(remote, loadedAt)
            OfflineCachedOptions(remote, false, loadedAt)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (!failure.isOfflineFailure()) {
                if (failure.isAuthorizationFailure()) {
                    dao.deleteSnapshot(owner(), key)
                }
                throw failure
            }
            if (snapshot == null) throw OfflineCacheUnavailableException(resource)
            OfflineCachedOptions(load(), true, snapshot.loadedAt)
        }
    }

    private fun owner(): String =
        checkNotNull(SessionStore.userId(context)) { "No signed-in account" }

    private suspend fun eventFamily(event: EventEntity): List<EventEntity> {
        val rosterEventId = event.parentEventId ?: event.id
        return (eventDao.getEventsForCalendar(event.calendarId).filter {
            it.id == rosterEventId ||
                it.parentEventId == rosterEventId ||
                event.recurrenceSeriesId != null && it.recurrenceSeriesId == event.recurrenceSeriesId
        } + event).distinctBy { it.id }
    }

    private fun PendingAttendeeMutationEntity.toModel(): PendingAttendeeMutation {
        val type = object : TypeToken<List<EventAttendeeDto>>() {}.type
        return PendingAttendeeMutation(
            eventId,
            gson.fromJson(baseAttendeesJson, type),
            gson.fromJson(expectedAttendeesJson, type),
            gson.fromJson(desiredAttendeesJson, type),
            queuedAt,
            attemptCount,
            lastErrorCode,
            lastErrorMessage,
        )
    }

    private companion object {
        fun Throwable.isOfflineFailure(): Boolean = this is IOException ||
            this is HttpException && (code() == 408 || code() == 429 || code() >= 500)

        fun Throwable.isAuthorizationFailure(): Boolean =
            this is HttpException && code() in setOf(403, 404) ||
                this is ApiFailureException && errorCode in setOf("FORBIDDEN", "RESOURCE_NOT_FOUND", "NOT_FOUND")

        fun <T> ApiResponse<T>.requiredOfflineData(): T {
            error?.let { throw ApiFailureException(it.code) }
            return checkNotNull(data) { "Response missing data" }
        }
    }
}

private fun PersonDto.toEntity(owner: String) = CachedPersonEntity(owner, id, userId, displayName, canManage, canRelease)
private fun CachedPersonEntity.toDto() = PersonDto(id, userId, displayName, canManage, canRelease)
private fun GroupDto.toEntity(owner: String) = CachedGroupEntity(owner, id, name, role, acceptedAt)
private fun CachedGroupEntity.toDto() = GroupDto(id, name, role, acceptedAt)
private fun GroupMemberDto.toEntity(owner: String, groupId: String) =
    CachedGroupMemberEntity(owner, groupId, id, personId, displayName, role, calendarRole, acceptedAt)
private fun CachedGroupMemberEntity.toDto() =
    GroupMemberDto(id, personId, displayName, role, calendarRole, acceptedAt)
private fun PersonShareDto.toEntity(owner: String, personId: String) =
    CachedPersonShareEntity(owner, personId, recipientId, visibility)
private fun CachedPersonShareEntity.toDto() = PersonShareDto(recipientId, visibility)
private fun PersonManagerDto.toEntity(owner: String, personId: String) =
    CachedPersonManagerEntity(owner, personId, managerId, displayName, canRevoke)
private fun CachedPersonManagerEntity.toDto() = PersonManagerDto(managerId, displayName, canRevoke)
private fun EventAttendeeDto.toEntity(owner: String, eventId: String) =
    CachedEventAttendeeEntity(owner, eventId, id, userId, responseStatus, displayName, isOptional)
private fun CachedEventAttendeeEntity.toDto() =
    EventAttendeeDto(attendeeId, eventId, userId, responseStatus, displayName, isOptional)
private fun EventPermissionDto.toEntity(owner: String, eventId: String) =
    CachedEventPermissionEntity(owner, eventId, personId, visibility, canEdit)
private fun CachedEventPermissionEntity.toDto() = EventPermissionDto(personId, visibility, canEdit)
