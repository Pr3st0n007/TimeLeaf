package com.timeleaf.ui.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.timeleaf.R
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.repository.SyncRepository
import com.timeleaf.data.repository.TaskRepository
import com.timeleaf.data.sync.ConflictEventBus
import com.timeleaf.data.sync.TaskConflictEvent
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import com.timeleaf.ui.util.userFacingErrorResource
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import javax.inject.Inject

enum class TaskDueDateFilter {
    ALL,
    TODAY,
    NEXT_7_DAYS,
    OVERDUE,
    NO_DUE_DATE,
    CUSTOM;

    fun matches(
        dueDate: LocalDate?,
        today: LocalDate,
        custom: CustomDueDateRange = CustomDueDateRange(),
    ): Boolean = when (this) {
        ALL -> true
        TODAY -> dueDate == today
        NEXT_7_DAYS -> dueDate != null &&
            dueDate >= today.plusDays(1) && dueDate <= today.plusDays(7)
        OVERDUE -> dueDate != null && dueDate < today
        NO_DUE_DATE -> dueDate == null
        CUSTOM -> custom.matches(dueDate)
    }
}

/** User-configured due date range. A null bound is open-ended. */
data class CustomDueDateRange(
    val from: LocalDate? = null,
    val to: LocalDate? = null,
    val includeNoDueDate: Boolean = false,
) {
    fun matches(dueDate: LocalDate?): Boolean {
        if (dueDate == null) return includeNoDueDate
        return (from == null || dueDate >= from) && (to == null || dueDate <= to)
    }
}

/** Calendar option offered by the task calendar filter. */
data class TaskCalendarOption(val id: String, val name: String, val color: String)

data class TaskFilters(
    val statuses: Set<TaskStatus> = setOf(TaskStatus.OPEN),
    val dueDate: TaskDueDateFilter = TaskDueDateFilter.ALL,
    val customRange: CustomDueDateRange = CustomDueDateRange(),
    val priorities: Set<TaskPriority> = emptySet(),
    val calendarIds: Set<String> = emptySet(),
    val query: String = "",
)

data class TaskListUiState(
    val tasks: List<Task> = emptyList(),
    val filter: Set<TaskStatus> = setOf(TaskStatus.OPEN),
    val dueDateFilter: TaskDueDateFilter = TaskDueDateFilter.ALL,
    val customDueDateRange: CustomDueDateRange = CustomDueDateRange(),
    /** Empty = every priority (web "All priorities"). */
    val priorityFilter: Set<TaskPriority> = emptySet(),
    /** Empty = every calendar (web "All calendars"). */
    val calendarFilter: Set<String> = emptySet(),
    val calendars: List<TaskCalendarOption> = emptyList(),
    val query: String = "",
    val isLoading: Boolean = true,
    val error: Int? = null,
    /** Titles of tasks that could not be synced because their people or calendar no longer fit. */
    val assignmentErrorTitles: List<String> = emptyList(),
) {
    val hasActiveFilters: Boolean
        get() = filter != setOf(TaskStatus.OPEN) || dueDateFilter != TaskDueDateFilter.ALL ||
            priorityFilter.isNotEmpty() || calendarFilter.isNotEmpty() || query.isNotEmpty()

    fun filters() = TaskFilters(filter, dueDateFilter, customDueDateRange, priorityFilter, calendarFilter, query)
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
@HiltViewModel
class TaskListViewModel @Inject constructor(
    private val taskRepository: TaskRepository,
    private val syncRepository: SyncRepository,
    conflictEventBus: ConflictEventBus,
    calendarDao: CalendarDao,
) : ViewModel() {

    private val filter = MutableStateFlow(setOf(TaskStatus.OPEN))
    private val dueDateFilter = MutableStateFlow(TaskDueDateFilter.ALL)
    private val customRange = MutableStateFlow(CustomDueDateRange())
    private val priorityFilter = MutableStateFlow<Set<TaskPriority>>(emptySet())
    private val calendarFilter = MutableStateFlow<Set<String>>(emptySet())
    private val calendars: StateFlow<List<TaskCalendarOption>> = calendarDao.getAllCalendars()
        .map { entities ->
            entities.filterNot { it.isDeleted }
                .sortedWith(compareByDescending<com.timeleaf.data.db.entity.CalendarEntity> { it.isDefault }.thenBy { it.name.lowercase() })
                .map { TaskCalendarOption(it.id, it.name, it.color) }
        }
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val rawQuery = MutableStateFlow("")
    private val isLoading = MutableStateFlow(true)
    private val error = MutableStateFlow<Int?>(null)

    private val dismissedConflict = MutableStateFlow<Set<String>>(emptySet())
    private val resolvingConflict = MutableStateFlow(false)
    val pendingConflict: StateFlow<TaskConflictEvent?> = combine(
        conflictEventBus.taskConflicts, dismissedConflict,
    ) { conflicts, dismissed -> conflicts.values.firstOrNull { it.taskId !in dismissed } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val hasDeferredConflict: StateFlow<Boolean> = combine(
        conflictEventBus.taskConflicts, dismissedConflict,
    ) { conflicts, dismissed -> conflicts.keys.any { it in dismissed } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val isResolvingConflict: StateFlow<Boolean> = resolvingConflict

    /**
     * Debounced text query — feeds into the DB observation. Kept separate from
     * [rawQuery] so the search field can update immediately in the UI while
     * the actual filter waits 250 ms.
     */
    private val debouncedQuery: StateFlow<String> = rawQuery
        .debounce { if (it.isEmpty()) 0L else 250L }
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
                error.value = userFacingErrorResource(e)
                isLoading.value = false
                emit(emptyList())
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val dueDateFilterAndLoading = combine(dueDateFilter, customRange, isLoading, ::Triple)
    private val scopeFilters = combine(priorityFilter, calendarFilter, calendars, ::Triple)
    private val visibleError = combine(error, conflictEventBus.taskAssignmentErrors) { failure, assignments ->
        failure to assignments.values.toList()
    }

    val uiState: StateFlow<TaskListUiState> = combine(
        combine(tasksFlow, filter, rawQuery, ::Triple),
        dueDateFilterAndLoading,
        scopeFilters,
        visibleError,
    ) { tasksAndQuery, dateFilterAndLoading, scope, err ->
        val (tasks, currentFilter, currentQuery) = tasksAndQuery
        val (currentDueDateFilter, currentCustomRange, loading) = dateFilterAndLoading
        val (currentPriorities, currentCalendarIds, currentCalendars) = scope
        val today = LocalDate.now()
        TaskListUiState(
            tasks = tasks.filter { task ->
                currentDueDateFilter.matches(task.dueDate, today, currentCustomRange) &&
                    (currentPriorities.isEmpty() || task.priority in currentPriorities) &&
                    (currentCalendarIds.isEmpty() || task.calendarId in currentCalendarIds)
            },
            filter = currentFilter,
            dueDateFilter = currentDueDateFilter,
            customDueDateRange = currentCustomRange,
            priorityFilter = currentPriorities,
            calendarFilter = currentCalendarIds,
            calendars = currentCalendars,
            query = currentQuery,
            isLoading = loading,
            error = err.first,
            assignmentErrorTitles = err.second,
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
                error.value = userFacingErrorResource(e)
            }
            isLoading.value = false
        }
    }

    fun clearPendingConflict() {
        pendingConflict.value?.let { dismissedConflict.value += it.taskId }
    }

    fun showDeferredConflict() { dismissedConflict.value = emptySet() }

    /** Resolve exactly the displayed snapshot; failed or stale choices stay pending. */
    fun resolveConflict(event: TaskConflictEvent, serverWins: Boolean) {
        if (resolvingConflict.value) return
        resolvingConflict.value = true
        viewModelScope.launch {
            try {
                val resolved = withContext(Dispatchers.IO) {
                    taskRepository.resolveConflict(event, serverWins)
                }
                if (!resolved) error.value = R.string.conflict_retry_error
                else error.value = null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error.value = R.string.conflict_retry_error
            } finally {
                resolvingConflict.value = false
            }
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

    fun setDueDateFilter(value: TaskDueDateFilter) {
        dueDateFilter.value = value
    }

    fun togglePriorityFilter(priority: TaskPriority) {
        val current = priorityFilter.value
        priorityFilter.value = if (priority in current) current - priority else current + priority
    }

    fun setCalendarFilter(calendarIds: Set<String>) {
        calendarFilter.value = calendarIds
    }

    /** Resets every filter to its default (status = open, everything else = all). */
    fun clearFilters() {
        applyFilters(TaskFilters())
    }

    fun applyFilters(value: TaskFilters) {
        filter.value = value.statuses
        dueDateFilter.value = value.dueDate
        customRange.value = value.customRange
        priorityFilter.value = value.priorities
        calendarFilter.value = value.calendarIds
        rawQuery.value = value.query
    }

    fun setCustomDueDateRange(range: CustomDueDateRange) {
        customRange.value = range
        dueDateFilter.value = TaskDueDateFilter.CUSTOM
    }

    fun clearError() {
        error.value = null
    }

    fun updateStatus(id: String, status: TaskStatus) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    taskRepository.updateStatus(id, status)
                    syncRepository.pullTasks()
                }
            }.onFailure { e ->
                error.value = userFacingErrorResource(e)
            }
        }
    }

    fun createTask(
        calendarId: String,
        title: String,
        description: String?,
        priority: TaskPriority,
        status: TaskStatus,
        dueDate: LocalDate?,
        assigneeIds: List<String>,
        assigneeGroupId: String?,
        createdBy: String,
        recurrenceRule: String? = null,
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
                        assigneeIds = assigneeIds,
                        assigneeGroupId = assigneeGroupId,
                        createdBy = createdBy,
                        recurrenceRule = recurrenceRule,
                    )
                }
            }.onFailure { e ->
                error.value = userFacingErrorResource(e)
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
        assigneeIds: List<String>,
        assigneeGroupId: String?,
        calendarId: String,
        recurrenceRule: String? = null,
        editScope: String = "this",
        occurrenceDueDate: String? = null,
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
                        assigneeIds = assigneeIds,
                        assigneeGroupId = assigneeGroupId,
                        calendarId = calendarId,
                        recurrenceRule = recurrenceRule,
                        editScope = editScope,
                        occurrenceDueDate = occurrenceDueDate,
                    )
                    syncRepository.pullTasks()
                }
            }.onFailure { e ->
                error.value = userFacingErrorResource(e)
            }
        }
    }

    fun deleteTask(id: String, scope: String = "all", occurrenceDueDate: String? = null) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { taskRepository.deleteTask(id, scope, occurrenceDueDate) }
            }.onFailure { e ->
                error.value = userFacingErrorResource(e)
            }
        }
    }
}
