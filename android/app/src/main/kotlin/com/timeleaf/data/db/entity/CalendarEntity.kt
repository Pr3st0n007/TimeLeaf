package com.timeleaf.data.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant

@Entity(tableName = "calendars")
data class CalendarEntity(
    @PrimaryKey val id: String,
    val ownerId: String?,
    val name: String,
    val color: String,
    val description: String?,
    val isDefault: Boolean,
    val syncedAt: Instant?,
    val isDirty: Boolean = false,
    val isDeleted: Boolean = false,
    val createdAt: Instant,
    val updatedAt: Instant,
    val personalUserId: String? = null,
    val defaultEventDurationMinutes: Int? = null,
    val defaultEventStartHour: Int? = null,
    val defaultEventAssignment: String? = null,
    val defaultTaskAssignment: String? = null,
    val groupId: String? = null,
    val defaultVisibility: String? = null,
    val role: String? = null,
)
