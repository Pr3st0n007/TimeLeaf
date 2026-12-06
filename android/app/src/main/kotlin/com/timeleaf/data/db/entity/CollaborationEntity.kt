package com.timeleaf.data.db.entity

import androidx.room.Entity
import androidx.room.Index
@Entity(
    tableName = "offline_cache_snapshots",
    primaryKeys = ["ownerUserId", "cacheKey"],
)
data class OfflineCacheSnapshotEntity(
    val ownerUserId: String,
    val cacheKey: String,
    val loadedAt: Long,
)

@Entity(
    tableName = "cached_people",
    primaryKeys = ["ownerUserId", "id"],
)
data class CachedPersonEntity(
    val ownerUserId: String,
    val id: String,
    val userId: String?,
    val displayName: String,
    val canManage: Boolean,
    val canRelease: Boolean,
)

@Entity(
    tableName = "cached_groups",
    primaryKeys = ["ownerUserId", "id"],
)
data class CachedGroupEntity(
    val ownerUserId: String,
    val id: String,
    val name: String,
    val role: String,
    val acceptedAt: String?,
)

@Entity(
    tableName = "cached_group_members",
    primaryKeys = ["ownerUserId", "groupId", "id"],
    indices = [Index("ownerUserId", "groupId")],
)
data class CachedGroupMemberEntity(
    val ownerUserId: String,
    val groupId: String,
    val id: String,
    val personId: String,
    val displayName: String,
    val role: String,
    val calendarRole: String,
    val acceptedAt: String?,
)

@Entity(
    tableName = "cached_person_shares",
    primaryKeys = ["ownerUserId", "personId", "recipientId"],
    indices = [Index("ownerUserId", "personId")],
)
data class CachedPersonShareEntity(
    val ownerUserId: String,
    val personId: String,
    val recipientId: String,
    val visibility: String,
)

@Entity(
    tableName = "cached_person_managers",
    primaryKeys = ["ownerUserId", "personId", "managerId"],
    indices = [Index("ownerUserId", "personId")],
)
data class CachedPersonManagerEntity(
    val ownerUserId: String,
    val personId: String,
    val managerId: String,
    val displayName: String,
    val canRevoke: Boolean,
)

@Entity(
    tableName = "cached_event_attendees",
    primaryKeys = ["ownerUserId", "eventId", "userId"],
    indices = [Index("ownerUserId", "eventId")],
)
data class CachedEventAttendeeEntity(
    val ownerUserId: String,
    val eventId: String,
    val attendeeId: String,
    val userId: String,
    val responseStatus: String?,
    val displayName: String?,
    val isOptional: Boolean,
)

@Entity(
    tableName = "cached_event_permissions",
    primaryKeys = ["ownerUserId", "eventId", "personId"],
    indices = [Index("ownerUserId", "eventId")],
)
data class CachedEventPermissionEntity(
    val ownerUserId: String,
    val eventId: String,
    val personId: String,
    val visibility: String?,
    val canEdit: Boolean?,
)

@Entity(
    tableName = "pending_attendee_mutations",
    primaryKeys = ["ownerUserId", "eventId"],
    indices = [Index("queuedAt"), Index("ownerUserId", "eventId")],
)
data class PendingAttendeeMutationEntity(
    val ownerUserId: String,
    val eventId: String,
    val baseAttendeesJson: String,
    val expectedAttendeesJson: String,
    val desiredAttendeesJson: String,
    val queuedAt: Long,
    val attemptCount: Int = 0,
    val lastErrorCode: String? = null,
    val lastErrorMessage: String? = null,
)
