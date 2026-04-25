package com.timeleaf.data.repository

import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.db.entity.TaskEntity
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TaskRepository @Inject constructor(
    private val taskDao: TaskDao,
) {
    fun getAllTasks(): Flow<List<Task>> {
        return taskDao.getAllTasks().map { entities ->
            entities.map { it.toDomain() }
        }
    }

    private fun TaskEntity.toDomain() = Task(
        id = id,
        calendarId = calendarId,
        createdBy = createdBy,
        assignedTo = assignedTo,
        title = title,
        description = description,
        priority = when (priority) {
            "low" -> TaskPriority.LOW
            "high" -> TaskPriority.HIGH
            "urgent" -> TaskPriority.URGENT
            else -> TaskPriority.MEDIUM
        },
        dueDate = dueDate?.let { LocalDate.parse(it) },
        status = when (status) {
            "in_progress" -> TaskStatus.IN_PROGRESS
            "done" -> TaskStatus.DONE
            "cancelled" -> TaskStatus.CANCELLED
            else -> TaskStatus.OPEN
        },
        version = version,
    )
}
