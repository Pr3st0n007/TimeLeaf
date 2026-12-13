package com.timeleaf.data.db.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant

@Entity(tableName = "tasks", indices = [Index("calendarId"), Index("dueDate")])
data class TaskEntity(
    @PrimaryKey val id: String,
    val calendarId: String,
    val createdBy: String,
    val assignedTo: String?,
    val assigneeIds: List<String> = listOfNotNull(assignedTo),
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
    /** RFC 5545 RRULE string. */
    val recurrenceRule: String? = null,
    /** Optional series end; cached for range queries. */
    val recurrenceUntil: Instant? = null,
    /** Set for single-occurrence overrides from a recurring series. */
    val parentTaskId: String? = null,
    /** Minute offsets at which a reminder should fire before [dueDate]. */
    val reminderOffsets: List<Int> = emptyList(),
    /**
     * Edit scope forwarded to PATCH body on flush.
     * One of `this`, `this_and_future`, `all`.
     */
    val pendingScope: String = "this",
    /** Original due_date used for recurring partial-scope edits/deletes. */
    val pendingOccurrenceDueDate: String? = null,
    /** Scoped preview edits must not replace the persisted master cursor offline. */
    val pendingTaskChanges: String? = null,
    val assigneeGroupId: String? = null,
    val recurrenceSeriesId: String? = null,
    val occurrenceDueDate: String? = null,
    val seriesOrderDate: String? = null,
    @androidx.room.ColumnInfo(defaultValue = "'[]'")
    val recurrenceExceptions: List<String> = emptyList(),

)
