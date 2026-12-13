package com.timeleaf.ui.tasks

import androidx.lifecycle.viewModelScope
import com.google.common.truth.Truth.assertThat
import com.timeleaf.R
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.repository.SyncRepository
import com.timeleaf.data.repository.TaskRepository
import com.timeleaf.data.sync.ConflictEventBus
import com.timeleaf.data.sync.ConflictSessionBoundary
import com.timeleaf.data.sync.MutationQueue
import com.timeleaf.data.sync.TaskConflictEvent
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class TaskListViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var taskRepository: TaskRepository
    private lateinit var syncRepository: SyncRepository
    private lateinit var conflictEventBus: ConflictEventBus
    private lateinit var calendarDao: CalendarDao

    private fun sampleTask(
        id: String = "t1",
        title: String = "Test task",
        status: TaskStatus = TaskStatus.OPEN,
        dueDate: LocalDate? = null,
        priority: TaskPriority = TaskPriority.MEDIUM,
        calendarId: String = "calendar-1",
    ): Task = Task(
        id = id,
        calendarId = calendarId,
        createdBy = "u1",
        assignedTo = null,
        title = title,
        description = null,
        priority = priority,
        dueDate = dueDate,
        status = status,
        version = 1,
    )

    @Before
    fun setUp() {
        ConflictSessionBoundary.activate()
        Dispatchers.setMain(testDispatcher)
        taskRepository = mockk(relaxed = true)
        syncRepository = mockk(relaxed = true)
        conflictEventBus = mockk(relaxed = true)
        calendarDao = mockk(relaxed = true)
        every { calendarDao.getAllCalendars() } returns flowOf(emptyList())
        coEvery { syncRepository.pullTasks(any()) } returns Unit
        every { conflictEventBus.taskConflicts } returns MutableStateFlow(emptyMap())
        every { conflictEventBus.taskAssignmentErrors } returns MutableStateFlow(emptyMap())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `initial state has OPEN filter and empty query`() = runTest(testDispatcher) {
        coEvery { taskRepository.observeTasks(any(), any()) } returns flowOf(emptyList())

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, calendarDao)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertThat(state.filter).containsExactly(TaskStatus.OPEN)
        assertThat(state.query).isEmpty()
    }

    @Test
    fun `conflicts emitted before screen are retained and can be deferred and reopened`() = runTest(testDispatcher) {
        val bus = ConflictEventBus()
        val first = TaskConflictEvent(mapOf("title" to "mine"), mapOf("version" to 2), "a", 2)
        val second = TaskConflictEvent(mapOf("delete" to true), mapOf("version" to 3), "b", 3)
        val generation = ConflictSessionBoundary.capture()
        bus.emitTaskConflict(first, generation)
        bus.emitTaskConflict(second, generation)
        coEvery { taskRepository.observeTasks(any(), any()) } returns flowOf(emptyList())
        val vm = TaskListViewModel(taskRepository, syncRepository, bus, calendarDao)
        advanceUntilIdle()
        assertThat(vm.pendingConflict.value).isEqualTo(first)
        vm.clearPendingConflict()
        advanceUntilIdle()
        assertThat(vm.pendingConflict.value).isEqualTo(second)
        vm.clearPendingConflict()
        advanceUntilIdle()
        assertThat(vm.pendingConflict.value).isNull()
        assertThat(vm.hasDeferredConflict.value).isTrue()
        assertThat(bus.taskConflicts.value).hasSize(2)
        vm.showDeferredConflict()
        advanceUntilIdle()
        assertThat(vm.pendingConflict.value).isEqualTo(first)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `opening task board does not flush pending creates`() = runTest(testDispatcher) {
        val dao = mockk<TaskDao>()
        every { dao.getAllTasks() } returns flowOf(emptyList())
        val queue = mockk<MutationQueue>(relaxed = true)
        val repository = TaskRepository(dao, mockk(relaxed = true), queue)

        val vm = TaskListViewModel(repository, syncRepository, ConflictEventBus(), calendarDao)
        advanceUntilIdle()

        coVerify(exactly = 0) { queue.flushTasks() }
        coVerify(exactly = 0) { queue.flush() }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `toggleFilter adds and removes a status`() = runTest(testDispatcher) {
        coEvery { taskRepository.observeTasks(any(), any()) } returns flowOf(emptyList())

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, calendarDao)
        advanceUntilIdle()

        vm.toggleFilter(TaskStatus.DONE)
        advanceUntilIdle()
        assertThat(vm.uiState.value.filter).containsExactly(TaskStatus.OPEN, TaskStatus.DONE)

        vm.toggleFilter(TaskStatus.OPEN)
        advanceUntilIdle()
        assertThat(vm.uiState.value.filter).containsExactly(TaskStatus.DONE)
    }

    @Test
    fun `today due date filter only includes tasks due today`() = runTest(testDispatcher) {
        val today = LocalDate.now()
        coEvery { taskRepository.observeTasks(any(), any()) } returns flowOf(
            listOf(
                sampleTask(id = "today", dueDate = today),
                sampleTask(id = "tomorrow", dueDate = today.plusDays(1)),
                sampleTask(id = "no-date"),
            ),
        )

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, calendarDao)
        advanceUntilIdle()
        vm.setDueDateFilter(TaskDueDateFilter.TODAY)
        advanceUntilIdle()

        assertThat(vm.uiState.value.tasks.map { it.id }).containsExactly("today")
        assertThat(vm.uiState.value.dueDateFilter).isEqualTo(TaskDueDateFilter.TODAY)
    }

    @Test
    fun `next seven days excludes today and the eighth day`() = runTest(testDispatcher) {
        val today = LocalDate.now()
        coEvery { taskRepository.observeTasks(any(), any()) } returns flowOf(
            listOf(
                sampleTask(id = "today", dueDate = today),
                sampleTask(id = "tomorrow", dueDate = today.plusDays(1)),
                sampleTask(id = "seventh-day", dueDate = today.plusDays(7)),
                sampleTask(id = "eighth-day", dueDate = today.plusDays(8)),
            ),
        )

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, calendarDao)
        advanceUntilIdle()
        vm.setDueDateFilter(TaskDueDateFilter.NEXT_7_DAYS)
        advanceUntilIdle()

        assertThat(vm.uiState.value.tasks.map { it.id })
            .containsExactly("tomorrow", "seventh-day")
    }

    @Test
    fun `overdue and no due date filters select their respective tasks`() = runTest(testDispatcher) {
        val today = LocalDate.now()
        coEvery { taskRepository.observeTasks(any(), any()) } returns flowOf(
            listOf(
                sampleTask(id = "yesterday", dueDate = today.minusDays(1)),
                sampleTask(id = "today", dueDate = today),
                sampleTask(id = "no-date"),
            ),
        )

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, calendarDao)
        advanceUntilIdle()
        vm.setDueDateFilter(TaskDueDateFilter.OVERDUE)
        advanceUntilIdle()
        assertThat(vm.uiState.value.tasks.map { it.id }).containsExactly("yesterday")

        vm.setDueDateFilter(TaskDueDateFilter.NO_DUE_DATE)
        advanceUntilIdle()
        assertThat(vm.uiState.value.tasks.map { it.id }).containsExactly("no-date")
    }

    @Test
    fun `custom due date range filters tasks and can include no due date`() = runTest(testDispatcher) {
        val today = LocalDate.now()
        coEvery { taskRepository.observeTasks(any(), any()) } returns flowOf(
            listOf(
                sampleTask(id = "before", dueDate = today.minusDays(5)),
                sampleTask(id = "start", dueDate = today.minusDays(2)),
                sampleTask(id = "end", dueDate = today.plusDays(3)),
                sampleTask(id = "after", dueDate = today.plusDays(4)),
                sampleTask(id = "no-date"),
            ),
        )

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, calendarDao)
        advanceUntilIdle()
        vm.setCustomDueDateRange(CustomDueDateRange(today.minusDays(2), today.plusDays(3)))
        advanceUntilIdle()
        assertThat(vm.uiState.value.dueDateFilter).isEqualTo(TaskDueDateFilter.CUSTOM)
        assertThat(vm.uiState.value.tasks.map { it.id }).containsExactly("start", "end")

        vm.setCustomDueDateRange(CustomDueDateRange(from = today.plusDays(3), includeNoDueDate = true))
        advanceUntilIdle()
        assertThat(vm.uiState.value.tasks.map { it.id }).containsExactly("end", "after", "no-date")
    }

    @Suppress("UnusedFlow")
    @Test
    fun `setQuery propagates after debounce`() = runTest(testDispatcher) {
        val flow = MutableStateFlow(listOf(sampleTask()))
        coEvery { taskRepository.observeTasks(any(), any()) } returns flow

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, calendarDao)
        advanceUntilIdle()

        vm.setQuery("foo")
        // Debounce window is 250 ms — before the window expires the query should
        // already be reflected in the UI state (raw value) but the repository
        // should not have been called with the new query yet.
        advanceTimeBy(50.milliseconds)
        assertThat(vm.uiState.value.query).isEqualTo("foo")

        advanceTimeBy(300.milliseconds)
        advanceUntilIdle()
        // MockK verifies this Flow-returning call; the ViewModel collects the configured Flow.
        verify { taskRepository.observeTasks(setOf(TaskStatus.OPEN), "foo") }
    }

    @Test
    fun `updateStatus delegates to repository`() = runTest(testDispatcher) {
        coEvery { taskRepository.observeTasks(any(), any()) } returns flowOf(emptyList())
        coEvery { taskRepository.updateStatus(any(), any()) } returns Unit

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, calendarDao)
        advanceUntilIdle()

        vm.updateStatus("t1", TaskStatus.DONE)
        advanceUntilIdle()

        coVerify(timeout = 5_000) { taskRepository.updateStatus("t1", TaskStatus.DONE) }
    }

    @Test
    fun `repository error surfaces in uiState`() = runTest(testDispatcher) {
        coEvery { taskRepository.observeTasks(any(), any()) } throws IllegalStateException("boom")

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, calendarDao)
        advanceUntilIdle()

        assertThat(vm.uiState.value.error).isEqualTo(R.string.common_error_generic)
    }

    @Test
    fun `rejected task assignments surface with the task title`() = runTest(testDispatcher) {
        every { conflictEventBus.taskAssignmentErrors } returns MutableStateFlow(mapOf("t1" to "Buy milk"))

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, calendarDao)
        advanceUntilIdle()

        assertThat(vm.uiState.value.assignmentErrorTitles).containsExactly("Buy milk")
        assertThat(vm.uiState.value.error).isNull()
    }

    @Test
    fun `clearError resets error state`() = runTest(testDispatcher) {
        coEvery { taskRepository.observeTasks(any(), any()) } throws IllegalStateException("boom")

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, calendarDao)
        advanceUntilIdle()
        assertThat(vm.uiState.value.error).isNotNull()

        vm.clearError()
        advanceUntilIdle()
        assertThat(vm.uiState.value.error).isNull()
    }

    @Test
    fun `priority and multiple calendar filters narrow the visible tasks and clearFilters resets them`() = runTest(testDispatcher) {
        coEvery { taskRepository.observeTasks(any(), any()) } returns flowOf(
            listOf(
                sampleTask(id = "urgent-a", priority = TaskPriority.URGENT, calendarId = "cal-a"),
                sampleTask(id = "high-b", priority = TaskPriority.HIGH, calendarId = "cal-b"),
                sampleTask(id = "low-a", priority = TaskPriority.LOW, calendarId = "cal-a"),
                sampleTask(id = "high-c", priority = TaskPriority.HIGH, calendarId = "cal-c"),
            ),
        )

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, calendarDao)
        advanceUntilIdle()
        assertThat(vm.uiState.value.hasActiveFilters).isFalse()

        vm.togglePriorityFilter(TaskPriority.URGENT)
        vm.togglePriorityFilter(TaskPriority.HIGH)
        advanceUntilIdle()
        assertThat(vm.uiState.value.tasks.map { it.id }).containsExactly("urgent-a", "high-b", "high-c")
        assertThat(vm.uiState.value.hasActiveFilters).isTrue()

        vm.setCalendarFilter(setOf("cal-a", "cal-b"))
        advanceUntilIdle()
        assertThat(vm.uiState.value.tasks.map { it.id }).containsExactly("urgent-a", "high-b")

        vm.clearFilters()
        advanceUntilIdle()
        assertThat(vm.uiState.value.tasks).hasSize(4)
        assertThat(vm.uiState.value.priorityFilter).isEmpty()
        assertThat(vm.uiState.value.calendarFilter).isEmpty()
        assertThat(vm.uiState.value.hasActiveFilters).isFalse()
    }

    @Suppress("UnusedFlow")
    @Test
    fun `applied combinations retain multiple statuses priorities calendars and custom date range`() = runTest(testDispatcher) {
        val today = LocalDate.now()
        val all = listOf(
            sampleTask(id = "match", dueDate = today, priority = TaskPriority.HIGH, calendarId = "a"),
            sampleTask(id = "match-b", dueDate = today.plusDays(1), priority = TaskPriority.URGENT, calendarId = "b"),
            sampleTask(id = "undated", priority = TaskPriority.URGENT, calendarId = "a"),
            sampleTask(id = "wrong-calendar", dueDate = today, priority = TaskPriority.HIGH, calendarId = "c"),
            sampleTask(id = "wrong-priority", dueDate = today, priority = TaskPriority.LOW, calendarId = "a"),
            sampleTask(id = "outside", dueDate = today.plusDays(2), priority = TaskPriority.HIGH, calendarId = "a"),
        )
        every { taskRepository.observeTasks(any(), any()) } returns flowOf(all)
        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, calendarDao)
        advanceUntilIdle()
        val filters = TaskFilters(
            statuses = setOf(TaskStatus.OPEN, TaskStatus.DONE),
            dueDate = TaskDueDateFilter.CUSTOM,
            customRange = CustomDueDateRange(today, today.plusDays(1), includeNoDueDate = true),
            priorities = setOf(TaskPriority.HIGH, TaskPriority.URGENT),
            calendarIds = setOf("a", "b"),
        )
        vm.applyFilters(filters)
        advanceUntilIdle()
        assertThat(vm.uiState.value.filters()).isEqualTo(filters)
        assertThat(vm.uiState.value.tasks.map { it.id }).containsExactly("match", "match-b", "undated")
        verify { taskRepository.observeTasks(setOf(TaskStatus.OPEN, TaskStatus.DONE), "") }

        vm.applyFilters(TaskFilters(statuses = emptySet()))
        advanceUntilIdle()
        assertThat(vm.uiState.value.tasks).hasSize(6)
        verify { taskRepository.observeTasks(emptySet(), "") }
        vm.viewModelScope.cancel()
    }

    @Test
    fun `all calendars follows future tasks while an explicit selection stays fixed`() = runTest(testDispatcher) {
        val tasks = MutableStateFlow(
            listOf(
                sampleTask(id = "a-task", calendarId = "a"),
                sampleTask(id = "b-task", calendarId = "b"),
            ),
        )
        every { taskRepository.observeTasks(any(), any()) } returns tasks
        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, calendarDao)
        advanceUntilIdle()

        vm.setCalendarFilter(setOf("a", "b"))
        advanceUntilIdle()
        tasks.value += sampleTask(id = "future-task", calendarId = "future")
        advanceUntilIdle()
        assertThat(vm.uiState.value.tasks.map { it.id }).containsExactly("a-task", "b-task")

        vm.setCalendarFilter(emptySet())
        advanceUntilIdle()
        assertThat(vm.uiState.value.tasks.map { it.id })
            .containsExactly("a-task", "b-task", "future-task")
        vm.viewModelScope.cancel()
    }

    @Suppress("UnusedFlow")
    @Test
    fun `reset immediately clears even whitespace search without waiting for debounce`() = runTest(testDispatcher) {
        every { taskRepository.observeTasks(any(), any()) } returns flowOf(emptyList())
        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, calendarDao)
        advanceUntilIdle()
        vm.setQuery("   ")
        advanceUntilIdle()
        assertThat(vm.uiState.value.hasActiveFilters).isTrue()
        vm.clearFilters()
        runCurrent()
        assertThat(vm.uiState.value.filters()).isEqualTo(TaskFilters())
        verify(exactly = 2) { taskRepository.observeTasks(setOf(TaskStatus.OPEN), "") }
        vm.viewModelScope.cancel()
    }

    @Suppress("UnusedFlow")
    @Test
    fun `widget status override still observes all statuses without discarding other filters`() = runTest(testDispatcher) {
        every { taskRepository.observeTasks(any(), any()) } returns flowOf(emptyList())
        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, calendarDao)
        advanceUntilIdle()
        vm.togglePriorityFilter(TaskPriority.URGENT)
        vm.setFilter(emptySet())
        vm.setQuery("")
        advanceUntilIdle()
        verify { taskRepository.observeTasks(emptySet(), "") }
        assertThat(vm.uiState.value.priorityFilter).containsExactly(TaskPriority.URGENT)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `date filters keep inclusive custom bounds and next seven excludes today`() {
        val today = LocalDate.of(2026, 12, 31)
        assertThat(TaskDueDateFilter.TODAY.matches(today, today)).isTrue()
        assertThat(TaskDueDateFilter.NEXT_7_DAYS.matches(today, today)).isFalse()
        assertThat(TaskDueDateFilter.NEXT_7_DAYS.matches(today.plusDays(1), today)).isTrue()
        assertThat(TaskDueDateFilter.NEXT_7_DAYS.matches(today.plusDays(7), today)).isTrue()
        assertThat(TaskDueDateFilter.NEXT_7_DAYS.matches(today.plusDays(8), today)).isFalse()
        assertThat(TaskDueDateFilter.OVERDUE.matches(today.minusDays(1), today)).isTrue()
        assertThat(TaskDueDateFilter.OVERDUE.matches(today, today)).isFalse()
        assertThat(TaskDueDateFilter.NO_DUE_DATE.matches(null, today)).isTrue()
        val range = CustomDueDateRange(today, today.plusDays(1), includeNoDueDate = true)
        assertThat(range.matches(today)).isTrue()
        assertThat(range.matches(today.plusDays(1))).isTrue()
        assertThat(range.matches(today.plusDays(2))).isFalse()
        assertThat(range.matches(null)).isTrue()
    }
}
