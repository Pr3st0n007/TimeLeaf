package com.timeleaf.data.sync

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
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
    private val _taskConflicts = MutableSharedFlow<TaskConflictEvent>(extraBufferCapacity = 8)
    val taskConflicts: SharedFlow<TaskConflictEvent> = _taskConflicts.asSharedFlow()

    suspend fun emitTaskConflict(event: TaskConflictEvent) {
        _taskConflicts.emit(event)
    }
}
