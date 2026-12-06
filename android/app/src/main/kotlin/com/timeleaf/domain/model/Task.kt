package com.timeleaf.domain.model

import java.time.LocalDate

data class Task(
    val id: String,
    val calendarId: String,
    val createdBy: String,
    val assignedTo: String?,
    val assigneeIds: List<String> = listOfNotNull(assignedTo),
    val title: String,
    val description: String?,
    val priority: TaskPriority,
    val dueDate: LocalDate?,
    val status: TaskStatus,
    val version: Int,
    val recurrenceRule: String? = null,
    val parentTaskId: String? = null,
    val assigneeGroupId: String? = null,
    val recurrenceSeriesId: String? = null,
    val occurrenceDueDate: String? = null,
    val seriesOrderDate: String? = null,
    val recurrenceExceptions: List<String> = emptyList(),
    val recurrenceUntil: java.time.Instant? = null,
    val canComplete: Boolean = true,
    val hasPendingScopedMutation: Boolean = false,
    val isDirty: Boolean = false,
    val createdAt: java.time.Instant = java.time.Instant.EPOCH,
)

enum class TaskPriority { LOW, MEDIUM, HIGH, URGENT }
enum class TaskStatus { OPEN, IN_PROGRESS, DONE, CANCELLED }
