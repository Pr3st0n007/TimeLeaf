package com.timeleaf.ui.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.timeleaf.data.repository.SyncRepository
import com.timeleaf.data.repository.TaskRepository
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject

data class TaskListUiState(
    val tasks: List<Task> = emptyList(),
    val filter: Set<TaskStatus> = setOf(TaskStatus.OPEN),
    val query: String = "",
    val isLoading: Boolean = true,
    val error: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class TaskListViewModel @Inject constructor(
    private val taskRepository: TaskRepository,
    private val syncRepository: SyncRepository,
) : ViewModel() {

    private val filter = MutableStateFlow<Set<TaskStatus>>(setOf(TaskStatus.OPEN))
    private val rawQuery = MutableStateFlow("")
    private val isLoading = MutableStateFlow(true)
    private val error = MutableStateFlow<String?>(null)

    /**
     * Debounced text query — feeds into the DB observation. Kept separate from
     * [rawQuery] so the search field can update immediately in the UI while
     * the actual filter waits 250 ms.
     */
    private val debouncedQuery: StateFlow<String> = rawQuery
        .debounce(250)
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    private val tasksFlow = combine(filter, debouncedQuery, ::Pair)
        .flatMapLatest { (statuses, query) ->
            flow {
                emitAll(
                    taskRepository.observeTasks(statuses, query)
                        .onEach { isLoading.value = false }
                )
            }.catch { e ->
                error.value = e.message ?: "Failed to load tasks"
                isLoading.value = false
                emit(emptyList())
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val uiState: StateFlow<TaskListUiState> = combine(
        tasksFlow,
        filter,
        rawQuery,
        isLoading,
        error,
    ) { tasks, currentFilter, currentQuery, loading, err ->
        TaskListUiState(
            tasks = tasks,
            filter = currentFilter,
            query = currentQuery,
            isLoading = loading,
            error = err,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = TaskListUiState(),
    )

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            isLoading.value = true
            error.value = null
            runCatching {
                withContext(Dispatchers.IO) { syncRepository.pullTasks(updatedAfter = null) }
            }.onFailure { e ->
                error.value = e.message ?: "Failed to load tasks"
            }
            isLoading.value = false
        }
    }

    fun setQuery(value: String) {
        rawQuery.value = value
    }

    fun toggleFilter(status: TaskStatus) {
        val current = filter.value
        filter.value = if (status in current) current - status else current + status
    }

    fun setFilter(statuses: Set<TaskStatus>) {
        filter.value = statuses
    }

    fun clearError() {
        error.value = null
    }

    fun updateStatus(id: String, status: TaskStatus) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { taskRepository.updateStatus(id, status) }
            }.onFailure { e ->
                error.value = e.message ?: "Failed to update task"
            }
        }
    }

    fun createTask(
        calendarId: String?,
        title: String,
        description: String?,
        priority: TaskPriority,
        status: TaskStatus,
        dueDate: LocalDate?,
        assignedTo: String?,
        createdBy: String,
    ) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    taskRepository.createTask(
                        calendarId = calendarId,
                        title = title,
                        description = description,
                        priority = priority,
                        status = status,
                        dueDate = dueDate,
                        assignedTo = assignedTo,
                        createdBy = createdBy,
                    )
                }
            }.onFailure { e ->
                error.value = e.message ?: "Failed to create task"
            }
        }
    }

    fun updateTask(
        id: String,
        title: String,
        description: String?,
        priority: TaskPriority,
        status: TaskStatus,
        dueDate: LocalDate?,
        assignedTo: String?,
        calendarId: String?,
    ) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    taskRepository.updateTask(
                        id = id,
                        title = title,
                        description = description,
                        priority = priority,
                        status = status,
                        dueDate = dueDate,
                        assignedTo = assignedTo,
                        calendarId = calendarId,
                    )
                }
            }.onFailure { e ->
                error.value = e.message ?: "Failed to update task"
            }
        }
    }

    fun deleteTask(id: String) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { taskRepository.deleteTask(id) }
            }.onFailure { e ->
                error.value = e.message ?: "Failed to delete task"
            }
        }
    }
}
