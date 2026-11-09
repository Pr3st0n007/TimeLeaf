package com.timeleaf.data.sync

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

data class TaskConflictEvent(
    val localChanges: Map<String, Any?>,
    val serverState: Map<String, Any?>,
    val taskId: String,
    val serverVersion: Int,
)

@Singleton
class ConflictEventBus @Inject constructor() {
    private val _taskAssignmentErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val taskAssignmentErrors = _taskAssignmentErrors.asStateFlow()

    private val _eventPermissionErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val eventPermissionErrors = _eventPermissionErrors.asStateFlow()

    fun rejectEventPermission(eventId: String, title: String) {
        _eventPermissionErrors.update { it + (eventId to title) }
    }

    fun clearEventPermissionError(eventId: String) {
        _eventPermissionErrors.update { it - eventId }
    }

    fun rejectTaskAssignment(taskId: String, title: String) {
        _taskAssignmentErrors.update { it + (taskId to "Could not sync \"$title\". Calendar membership changed. Reopen the task and correct its people or calendar.") }
    }

    fun clearTaskAssignmentError(taskId: String) {
        _taskAssignmentErrors.update { it - taskId }
    }

    private val _taskConflicts = MutableSharedFlow<TaskConflictEvent>(extraBufferCapacity = 8)
    val taskConflicts: SharedFlow<TaskConflictEvent> = _taskConflicts.asSharedFlow()

    suspend fun emitTaskConflict(event: TaskConflictEvent) {
        _taskConflicts.emit(event)
    }
}
