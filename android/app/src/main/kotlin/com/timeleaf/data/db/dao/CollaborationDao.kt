package com.timeleaf.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.timeleaf.data.db.entity.*
import kotlinx.coroutines.flow.Flow

@Dao
interface CollaborationDao {
    @Query("SELECT * FROM offline_cache_snapshots WHERE ownerUserId = :owner AND cacheKey = :key")
    suspend fun snapshot(owner: String, key: String): OfflineCacheSnapshotEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSnapshot(snapshot: OfflineCacheSnapshotEntity)

    @Query("DELETE FROM offline_cache_snapshots WHERE ownerUserId = :owner AND cacheKey = :key")
    suspend fun deleteSnapshot(owner: String, key: String)

    @Query("SELECT * FROM cached_people WHERE ownerUserId = :owner ORDER BY displayName")
    suspend fun people(owner: String): List<CachedPersonEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPeople(values: List<CachedPersonEntity>)

    @Query("DELETE FROM cached_people WHERE ownerUserId = :owner")
    suspend fun deletePeople(owner: String)

    @Transaction
    suspend fun replacePeople(owner: String, values: List<CachedPersonEntity>, loadedAt: Long) {
        deletePeople(owner)
        upsertPeople(values)
        markLoaded(owner, PEOPLE_KEY, loadedAt)
    }

    @Query("SELECT * FROM cached_groups WHERE ownerUserId = :owner ORDER BY name")
    suspend fun groups(owner: String): List<CachedGroupEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGroups(values: List<CachedGroupEntity>)

    @Query("DELETE FROM cached_groups WHERE ownerUserId = :owner")
    suspend fun deleteGroups(owner: String)

    @Transaction
    suspend fun replaceGroups(owner: String, values: List<CachedGroupEntity>, loadedAt: Long) {
        deleteGroups(owner)
        upsertGroups(values)
        markLoaded(owner, GROUPS_KEY, loadedAt)
    }

    @Query("SELECT * FROM cached_group_members WHERE ownerUserId = :owner AND groupId = :groupId ORDER BY displayName")
    suspend fun groupMembers(owner: String, groupId: String): List<CachedGroupMemberEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGroupMembers(values: List<CachedGroupMemberEntity>)

    @Query("DELETE FROM cached_group_members WHERE ownerUserId = :owner AND groupId = :groupId")
    suspend fun deleteGroupMembers(owner: String, groupId: String)

    @Transaction
    suspend fun replaceGroupMembers(owner: String, groupId: String, values: List<CachedGroupMemberEntity>, loadedAt: Long) {
        deleteGroupMembers(owner, groupId)
        upsertGroupMembers(values)
        markLoaded(owner, groupMembersKey(groupId), loadedAt)
    }

    @Query("SELECT * FROM cached_person_shares WHERE ownerUserId = :owner AND personId = :personId ORDER BY recipientId")
    suspend fun personShares(owner: String, personId: String): List<CachedPersonShareEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPersonShares(values: List<CachedPersonShareEntity>)

    @Query("DELETE FROM cached_person_shares WHERE ownerUserId = :owner AND personId = :personId")
    suspend fun deletePersonShares(owner: String, personId: String)

    @Query("SELECT * FROM cached_person_managers WHERE ownerUserId = :owner AND personId = :personId ORDER BY displayName")
    suspend fun personManagers(owner: String, personId: String): List<CachedPersonManagerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPersonManagers(values: List<CachedPersonManagerEntity>)

    @Query("DELETE FROM cached_person_managers WHERE ownerUserId = :owner AND personId = :personId")
    suspend fun deletePersonManagers(owner: String, personId: String)

    @Transaction
    suspend fun replacePersonDetails(
        owner: String,
        personId: String,
        shares: List<CachedPersonShareEntity>,
        managers: List<CachedPersonManagerEntity>,
        loadedAt: Long,
    ) {
        deletePersonShares(owner, personId)
        deletePersonManagers(owner, personId)
        upsertPersonShares(shares)
        upsertPersonManagers(managers)
        markLoaded(owner, personDetailsKey(personId), loadedAt)
    }

    @Query("SELECT * FROM cached_event_attendees WHERE ownerUserId = :owner AND eventId = :eventId")
    suspend fun eventAttendees(owner: String, eventId: String): List<CachedEventAttendeeEntity>

    @Query("SELECT * FROM cached_event_attendees WHERE ownerUserId = :owner AND eventId IN (:eventIds)")
    suspend fun eventAttendeesForEvents(owner: String, eventIds: List<String>): List<CachedEventAttendeeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEventAttendees(values: List<CachedEventAttendeeEntity>)

    @Query("DELETE FROM cached_event_attendees WHERE ownerUserId = :owner AND eventId = :eventId")
    suspend fun deleteEventAttendees(owner: String, eventId: String)

    @Transaction
    suspend fun replaceEventAttendees(owner: String, eventId: String, values: List<CachedEventAttendeeEntity>, loadedAt: Long) {
        deleteEventAttendees(owner, eventId)
        upsertEventAttendees(values)
        markLoaded(owner, eventAttendeesKey(eventId), loadedAt)
    }

    @Query("SELECT * FROM cached_event_permissions WHERE ownerUserId = :owner AND eventId = :eventId ORDER BY personId")
    suspend fun eventPermissions(owner: String, eventId: String): List<CachedEventPermissionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEventPermissions(values: List<CachedEventPermissionEntity>)

    @Query("DELETE FROM cached_event_permissions WHERE ownerUserId = :owner AND eventId = :eventId")
    suspend fun deleteEventPermissions(owner: String, eventId: String)

    @Transaction
    suspend fun replaceEventPermissions(owner: String, eventId: String, values: List<CachedEventPermissionEntity>, loadedAt: Long) {
        deleteEventPermissions(owner, eventId)
        upsertEventPermissions(values)
        markLoaded(owner, eventPermissionsKey(eventId), loadedAt)
    }

    @Query("SELECT * FROM pending_attendee_mutations WHERE ownerUserId = :owner ORDER BY queuedAt")
    suspend fun pendingAttendeeMutations(owner: String): List<PendingAttendeeMutationEntity>

    @Query("SELECT * FROM pending_attendee_mutations WHERE ownerUserId = :owner AND eventId = :eventId")
    suspend fun pendingAttendeeMutation(owner: String, eventId: String): PendingAttendeeMutationEntity?

    @Query("SELECT * FROM pending_attendee_mutations WHERE ownerUserId = :owner ORDER BY queuedAt")
    fun observePendingAttendeeMutations(owner: String): Flow<List<PendingAttendeeMutationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPendingAttendeeMutation(mutation: PendingAttendeeMutationEntity)

    @Query("DELETE FROM pending_attendee_mutations WHERE ownerUserId = :owner AND eventId = :eventId")
    suspend fun deletePendingAttendeeMutation(owner: String, eventId: String)

    @Query("DELETE FROM pending_attendee_mutations WHERE ownerUserId != :owner")
    suspend fun deletePendingAttendeeMutationsForOtherOwners(owner: String)

    companion object {
        const val PEOPLE_KEY = "people"
        const val GROUPS_KEY = "groups"
        const val CALENDARS_KEY = "calendars"
        fun groupMembersKey(groupId: String) = "group:$groupId:members"
        fun personDetailsKey(personId: String) = "person:$personId:details"
        fun calendarInviteesKey(calendarId: String) = "calendar:$calendarId:invitees"
        fun eventAttendeesKey(eventId: String) = "event:$eventId:attendees"
        fun eventPermissionsKey(eventId: String) = "event:$eventId:permissions"
    }

    private suspend fun markLoaded(owner: String, key: String, loadedAt: Long) {
        upsertSnapshot(OfflineCacheSnapshotEntity(owner, key, loadedAt))
    }
}
