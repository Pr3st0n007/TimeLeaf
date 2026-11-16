package com.timeleaf.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Locally cached notification. `payloadJson` stores the raw server payload as JSON
 * so it can be inspected for deep-link parameters without a schema migration.
 */
@Entity(
    tableName = "notifications",
    indices = [
        Index(value = ["createdAt"]),
        Index(value = ["readAt"]),
        Index(value = ["ownerUserId"]),
    ],
)
data class NotificationEntity(
    @PrimaryKey val id: String,
    val type: String,
    val title: String,
    val body: String,
    val payloadJson: String,
    val readAt: Long?,
    val createdAt: Long,
    val eventId: String?,
    val calendarId: String?,
    val isDirty: Boolean = false,
    val ownerUserId: String? = null,
    val targetType: String? = null,
    val targetId: String? = null,
    val inviteId: String? = null,
    val occurrenceStart: String? = null,
)
