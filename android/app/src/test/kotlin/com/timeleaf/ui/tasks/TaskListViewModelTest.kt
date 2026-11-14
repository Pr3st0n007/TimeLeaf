package com.timeleaf.ui.tasks

import com.google.common.truth.Truth.assertThat
import com.timeleaf.R
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.repository.SyncRepository
import com.timeleaf.data.repository.TaskRepository
import com.timeleaf.data.sync.ConflictEventBus
import com.timeleaf.data.sync.ConflictResolver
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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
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
    private lateinit var conflictResolver: ConflictResolver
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
        Dispatchers.setMain(testDispatcher)
        taskRepository = mockk(relaxed = true)
        syncRepository = mockk(relaxed = true)
        conflictEventBus = mockk(relaxed = true)
        conflictResolver = mockk(relaxed = true)
        calendarDao = mockk(relaxed = true)
        every { calendarDao.getAllCalendars() } returns flowOf(emptyList())
        coEvery { syncRepository.pullTasks(any()) } returns Unit
        every { conflictEventBus.taskConflicts } returns MutableSharedFlow<TaskConflictEvent>()
        every { conflictEventBus.taskAssignmentErrors } returns MutableStateFlow(emptyMap())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `initial state has OPEN filter and empty query`() = runTest(testDispatcher) {
        coEvery { taskRepository.observeTasks(any(), any()) } returns flowOf(emptyList())

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, conflictResolver, calendarDao)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertThat(state.filter).containsExactly(TaskStatus.OPEN)
        assertThat(state.query).isEmpty()
    }

    @Test
    fun `toggleFilter adds and removes a status`() = runTest(testDispatcher) {
        coEvery { taskRepository.observeTasks(any(), any()) } returns flowOf(emptyList())

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, conflictResolver, calendarDao)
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

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, conflictResolver, calendarDao)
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

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, conflictResolver, calendarDao)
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

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, conflictResolver, calendarDao)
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

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, conflictResolver, calendarDao)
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

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, conflictResolver, calendarDao)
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

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, conflictResolver, calendarDao)
        advanceUntilIdle()

        vm.updateStatus("t1", TaskStatus.DONE)
        advanceUntilIdle()

        coVerify { taskRepository.updateStatus("t1", TaskStatus.DONE) }
    }

    @Test
    fun `repository error surfaces in uiState`() = runTest(testDispatcher) {
        coEvery { taskRepository.observeTasks(any(), any()) } throws IllegalStateException("boom")

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, conflictResolver, calendarDao)
        advanceUntilIdle()

        assertThat(vm.uiState.value.error).isEqualTo(R.string.common_error_generic)
    }

    @Test
    fun `clearError resets error state`() = runTest(testDispatcher) {
        coEvery { taskRepository.observeTasks(any(), any()) } throws IllegalStateException("boom")

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, conflictResolver, calendarDao)
        advanceUntilIdle()
        assertThat(vm.uiState.value.error).isNotNull()

        vm.clearError()
        advanceUntilIdle()
        assertThat(vm.uiState.value.error).isNull()
    }

    @Test
    fun `priority and calendar filters narrow the visible tasks and clearFilters resets them`() = runTest(testDispatcher) {
        coEvery { taskRepository.observeTasks(any(), any()) } returns flowOf(
            listOf(
                sampleTask(id = "urgent-a", priority = TaskPriority.URGENT, calendarId = "cal-a"),
                sampleTask(id = "high-b", priority = TaskPriority.HIGH, calendarId = "cal-b"),
                sampleTask(id = "low-a", priority = TaskPriority.LOW, calendarId = "cal-a"),
            ),
        )

        val vm = TaskListViewModel(taskRepository, syncRepository, conflictEventBus, conflictResolver, calendarDao)
        advanceUntilIdle()
        assertThat(vm.uiState.value.hasActiveFilters).isFalse()

        vm.togglePriorityFilter(TaskPriority.URGENT)
        vm.togglePriorityFilter(TaskPriority.HIGH)
        advanceUntilIdle()
        assertThat(vm.uiState.value.tasks.map { it.id }).containsExactly("urgent-a", "high-b")
        assertThat(vm.uiState.value.hasActiveFilters).isTrue()

        vm.setCalendarFilter("cal-a")
        advanceUntilIdle()
        assertThat(vm.uiState.value.tasks.map { it.id }).containsExactly("urgent-a")

        vm.clearFilters()
        advanceUntilIdle()
        assertThat(vm.uiState.value.tasks).hasSize(3)
        assertThat(vm.uiState.value.priorityFilter).isEmpty()
        assertThat(vm.uiState.value.calendarFilter).isNull()
        assertThat(vm.uiState.value.hasActiveFilters).isFalse()
    }
}
