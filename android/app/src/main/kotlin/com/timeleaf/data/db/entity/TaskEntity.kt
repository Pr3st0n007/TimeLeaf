package com.timeleaf.data.db.entity

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant

@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey val id: String,
    val calendarId: String?,
    val createdBy: String,
    val assignedTo: String?,
    val title: String,
    val description: String?,
    val priority: String,
    val dueDate: String?,
    val status: String,
    val version: Int,
    val syncedAt: Instant?,
    val isDirty: Boolean = false,
    val isDeleted: Boolean = false,
    val createdAt: Instant,
    val updatedAt: Instant,
)
