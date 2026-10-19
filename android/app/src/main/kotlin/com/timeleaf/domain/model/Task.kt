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
    val personAssigneeIds: List<String> = emptyList(),
)

enum class TaskPriority { LOW, MEDIUM, HIGH, URGENT }
enum class TaskStatus { OPEN, IN_PROGRESS, DONE, CANCELLED }
