package com.timeleaf.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.db.entity.CalendarEntity
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.db.entity.TaskEntity
import com.timeleaf.data.db.TimeLeafDatabase
import com.timeleaf.data.db.dao.NotificationDao
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.notifications.ReminderScheduler
import com.timeleaf.data.sync.ConflictEventBus
import com.timeleaf.data.sync.ConflictSessionBoundary
import com.timeleaf.data.sync.TaskConflictEvent
import com.timeleaf.ui.widgets.MonthCalendarWidget
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.Test

class SyncRepositoryTest {
    @Test
    fun `logout reset fences an in flight pull before it can restore prior account data`() = runTest {
        ConflictSessionBoundary.activate()
        val context = mockk<Context>()
        val prefs = mockk<SharedPreferences>(relaxed = true)
        every { context.getSharedPreferences(any(), Context.MODE_PRIVATE) } returns prefs
        val api = mockk<com.timeleaf.data.network.TimeLeafApi>()
        val eventDao = mockk<EventDao>(relaxed = true)
        val changes = CompletableDeferred<com.timeleaf.data.network.ApiResponse<com.timeleaf.data.network.SyncChanges>>()
        val requestStarted = CompletableDeferred<Unit>()
        coEvery { api.getChanges(any()) } coAnswers {
            requestStarted.complete(Unit)
            changes.await()
        }
        coEvery { api.getCalendars() } returns com.timeleaf.data.network.ApiResponse(emptyList(), null)
        val database = mockk<TimeLeafDatabase>(relaxed = true)
        val repository = SyncRepository(
            context,
            api,
            database,
            eventDao,
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk<NotificationDao>(relaxed = true),
            mockk<ReminderScheduler>(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
        )

        val pull = async { repository.pullAll(force = false) }
        requestStarted.await()
        val reset = async { repository.resetLocalStateForEnvironmentSwitch() }
        runCurrent()
        changes.complete(
            com.timeleaf.data.network.ApiResponse(
                com.timeleaf.data.network.SyncChanges(
                    calendars = emptyList(),
                    events = emptyList(),
                    tasks = emptyList(),
                    notifications = emptyList(),
                    eventSnapshot = true,
                ),
                null,
            ),
        )
        pull.await()
        reset.await()
        advanceUntilIdle()

        coVerify(exactly = 1) { database.clearAllTables() }
        coVerify(exactly = 0) { eventDao.upsertAll(any()) }
        coVerify(exactly = 0) { eventDao.delete(any()) }
    }

    @Test
    fun `environment reset clears conflicts and fences prior work`() = runTest {
        ConflictSessionBoundary.activate()
        val bus = ConflictEventBus()
        val generation = ConflictSessionBoundary.capture()
        val conflict = TaskConflictEvent(mapOf("title" to "Private"), emptyMap(), "task", 2)
        bus.emitTaskConflict(conflict, generation)
        val context = mockk<Context>()
        val prefs = mockk<SharedPreferences>(relaxed = true)
        every { context.getSharedPreferences(any(), Context.MODE_PRIVATE) } returns prefs
        val repository = SyncRepository(context, mockk(), mockk(relaxed = true), mockk(), mockk(),
            mockk(), mockk(), mockk(), mockk(relaxed = true), mockk(relaxed = true), mockk())

        repository.resetLocalStateForEnvironmentSwitch()

        assertThat(bus.taskConflicts.value).isEmpty()
        ConflictSessionBoundary.activate()
        bus.emitTaskConflict(conflict, generation)
        assertThat(bus.taskConflicts.value).isEmpty()
    }

    @Test
    fun `revoked calendar removes clean children but preserves visible attendance and pending writes`() = runTest {
        val context = mockk<Context>()
        every {
            context.getSharedPreferences(any(), Context.MODE_PRIVATE)
        } returns mockk<SharedPreferences>(relaxed = true)
        val calendars = mockk<CalendarDao>(relaxed = true)
        val events = mockk<EventDao>(relaxed = true)
        val tasks = mockk<TaskDao>(relaxed = true)
        val reminders = mockk<ReminderScheduler>(relaxed = true)
        val removedCalendar = mockk<CalendarEntity>()
        every { removedCalendar.id } returns "removed"
        every { removedCalendar.isDirty } returns false
        val offlineCalendar = mockk<CalendarEntity>()
        every { offlineCalendar.id } returns "offline"
        every { offlineCalendar.isDirty } returns true
        coEvery { calendars.getAllCalendarsOnce() } returns listOf(removedCalendar, offlineCalendar)
        val draft = mockk<EventEntity>()
        every { draft.id } returns "draft"
        every { draft.reminderOffsets } returns listOf(10)
        val pendingEvent = mockk<EventEntity>()
        every { pendingEvent.id } returns "pending-event"
        every { pendingEvent.reminderOffsets } returns listOf(20)
        val attendance = mockk<EventEntity>()
        every { attendance.id } returns "attending"
        coEvery { events.getEventsForCalendar("removed") } returns listOf(draft, pendingEvent, attendance)
        coEvery { events.deleteRemoteIfClean("draft") } returns true
        coEvery { events.deleteRemoteIfClean("pending-event") } returns false
        val task = mockk<TaskEntity>()
        every { task.id } returns "task"
        every { task.reminderOffsets } returns listOf(30)
        val pendingTask = mockk<TaskEntity>()
        every { pendingTask.id } returns "pending-task"
        every { pendingTask.reminderOffsets } returns listOf(40)
        coEvery { tasks.getTasksForCalendar("removed") } returns listOf(task, pendingTask)
        coEvery { tasks.deleteRemoteIfClean("task") } returns true
        coEvery { tasks.deleteRemoteIfClean("pending-task") } returns false
        val repository = SyncRepository(context, mockk(), mockk(), events, tasks, calendars, mockk(), reminders,
            mockk(relaxed = true), mockk(relaxed = true), mockk())

        repository.reconcileCalendarSnapshot(emptyList(), setOf("attending"))

        coVerify { events.deleteRemoteIfClean("draft") }
        coVerify { events.deleteRemoteIfClean("pending-event") }
        coVerify { tasks.deleteRemoteIfClean("task") }
        coVerify { tasks.deleteRemoteIfClean("pending-task") }
        coVerify(exactly = 0) { events.delete(any()) }
        coVerify(exactly = 0) { tasks.delete(any()) }
        coVerify { reminders.cancel("draft", listOf(10)) }
        coVerify { reminders.cancelTaskReminders("task", listOf(30)) }
        coVerify(exactly = 0) { reminders.cancel("pending-event", any()) }
        coVerify(exactly = 0) { reminders.cancelTaskReminders("pending-task", any()) }
        coVerify { calendars.delete("removed") }
        coVerify(exactly = 0) { events.delete("attending") }
        coVerify(exactly = 0) { calendars.delete("offline") }
    }
    @Test
    fun `task pulls preserve series identity exceptions and ordering anchors`() = runTest {
        ConflictSessionBoundary.activate()
        val context = mockk<Context>()
        every {
            context.getSharedPreferences(any(), Context.MODE_PRIVATE)
        } returns mockk<SharedPreferences>(relaxed = true)
        val api = mockk<com.timeleaf.data.network.TimeLeafApi>()
        val tasks = mockk<TaskDao>(relaxed = true)
        val dto = com.timeleaf.data.network.TaskDto(
            id = "master", calendarId = "calendar", createdBy = "user", assignedTo = null,
            title = "Routine", description = null, priority = "medium", dueDate = "2020-01-01", status = "open",
            version = 2, createdAt = "2020-01-01T00:00:00Z", updatedAt = "2020-01-01T00:00:00Z",
            recurrenceRule = "FREQ=DAILY", recurrenceSeriesId = "series", occurrenceDueDate = "2020-01-03",
            recurrenceExceptions = listOf("2020-01-02T00:00:00Z"),
        )
        coEvery { api.getChanges(any()) } returns com.timeleaf.data.network.ApiResponse(
            com.timeleaf.data.network.SyncChanges(emptyList(), emptyList(), listOf(dto), emptyList()), null)
        val repository = SyncRepository(context, api, mockk(), mockk(relaxed = true), tasks,
            mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
            mockk(relaxed = true), mockk(relaxed = true), mockk())
        repository.pullTasks()
        coVerify { tasks.upsertRemoteIfClean(match { row -> row.recurrenceSeriesId == "series" &&
            row.seriesOrderDate == "2020-01-03" && row.recurrenceExceptions == dto.recurrenceExceptions }) }
    }

    @Test
    fun `SSE and pull event changes use dirty-row guards for updates and deletes`() = runTest {
        ConflictSessionBoundary.activate()
        val context = mockk<Context>()
        every { context.getSharedPreferences(any(), Context.MODE_PRIVATE) } returns
            mockk<SharedPreferences>(relaxed = true)
        val event = com.timeleaf.data.network.EventDto(
            id = "event",
            calendarId = "calendar",
            createdBy = "user",
            title = "Server",
            description = null,
            startAt = "2026-01-01T10:00:00Z",
            endAt = "2026-01-01T11:00:00Z",
            allDay = false,
            location = null,
            url = null,
            labelColor = null,
            recurrenceRule = null,
            recurrenceUntil = null,
            reminderOffsets = emptyList(),
            status = "confirmed",
            version = 2,
            createdAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-01-01T00:00:00Z",
            canEdit = false,
            visibility = "busy",
        )
        val events = mockk<EventDao>(relaxed = true)
        val pendingEvent = mockk<EventEntity>()
        every { pendingEvent.id } returns "event"
        every { pendingEvent.isDirty } returns true
        every { pendingEvent.reminderOffsets } returns listOf(15)
        coEvery { events.getEventById("event") } returns pendingEvent
        coEvery { events.upsertRemoteIfClean(any()) } returns false
        val api = mockk<com.timeleaf.data.network.TimeLeafApi>()
        coEvery { api.getChanges(any()) } returns com.timeleaf.data.network.ApiResponse(
            com.timeleaf.data.network.SyncChanges(
                calendars = emptyList(),
                events = listOf(event),
                tasks = emptyList(),
                notifications = emptyList(),
                eventSnapshot = true,
            ),
            null,
        )
        coEvery { api.getCalendars() } returns com.timeleaf.data.network.ApiResponse(emptyList(), null)
        val reminders = mockk<ReminderScheduler>(relaxed = true)
        val repository = SyncRepository(
            context,
            api,
            mockk<TimeLeafDatabase>(relaxed = true),
            events,
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk<NotificationDao>(relaxed = true),
            reminders,
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
        )

        repository.applyRemoteEvent(event)
        repository.applyRemoteEventDelete("event")
        mockkObject(MonthCalendarWidget.Companion)
        try {
            coEvery { MonthCalendarWidget.refreshAll(any(), any()) } returns Unit
            repository.pullAll(force = false)
        } finally {
            unmockkObject(MonthCalendarWidget.Companion)
        }

        coVerify(exactly = 2) {
            events.upsertRemoteIfClean(match {
                it.id == "event" && it.title == "Busy" && it.visibility == "busy" && !it.canEdit
            })
        }
        coVerify(exactly = 1) { events.deleteRemoteIfClean("event") }
        coVerify(exactly = 0) { events.upsertAll(any()) }
        coVerify(exactly = 0) { events.delete("event") }
        coVerify(exactly = 0) { reminders.cancel("event", listOf(15)) }
    }

    @Test
    fun `offline collaboration preload is bounded and only uses local synced event ids`() = runTest {
        ConflictSessionBoundary.activate()
        val context = mockk<Context>()
        every { context.getSharedPreferences(any(), Context.MODE_PRIVATE) } returns
            mockk<SharedPreferences>(relaxed = true)
        val events = mockk<EventDao>()
        val rows = (1..205).map { index ->
            mockk<EventEntity>().also {
                every { it.id } returns "event-$index"
                every { it.isDeleted } returns false
                every { it.visibility } returns "full"
            }
        }
        coEvery { events.getSyncedEvents() } returns rows
        val api = mockk<TimeLeafApi>()
        val requests = mutableListOf<com.timeleaf.data.network.OfflineCacheRequest>()
        coEvery { api.getOfflineCollaborationCache(any()) } coAnswers {
            requests += firstArg<com.timeleaf.data.network.OfflineCacheRequest>()
            ApiResponse(
                com.timeleaf.data.network.OfflineCollaborationSnapshotDto(
                    people = emptyList(),
                    groups = emptyList(),
                    personDetails = emptyList(),
                    groupMembers = emptyList(),
                    calendarInvitees = emptyList(),
                    eventAttendees = emptyList(),
                    unavailableEventIds = emptyList(),
                ),
                null,
            )
        }
        val collaboration = mockk<OfflineCollaborationRepository>(relaxed = true)
        val repository = SyncRepository(
            context,
            api,
            mockk(relaxed = true),
            events,
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            mockk(relaxed = true),
            collaboration,
        )

        repository.primeOfflineCollaboration()

        assertThat(requests.map { it.eventIds.size }).containsExactly(100, 100, 5).inOrder()
        assertThat(requests.map { it.includeMetadata }).containsExactly(true, false, false).inOrder()
        coVerify(exactly = 0) { api.getEventAttendees(any()) }
    }


    @Test
    fun `remote task apply waits for an in flight local create instead of showing both rows`() = runTest {
        ConflictSessionBoundary.activate()
        val context = mockk<Context>()
        every { context.getSharedPreferences(any(), Context.MODE_PRIVATE) } returns mockk<SharedPreferences>(relaxed = true)
        val tasks = mockk<TaskDao>(relaxed = true)
        val queue = com.timeleaf.data.sync.MutationQueue(mockk(), mockk(relaxed = true), tasks, mockk(relaxed = true),
            mockk(relaxed = true), mockk(relaxed = true), ConflictEventBus())
        val dto = com.timeleaf.data.network.TaskDto(
            id = "server", calendarId = "calendar", createdBy = "user", assignedTo = null,
            title = "Same", description = null, priority = "medium", dueDate = "2020-01-01", status = "open",
            version = 1, createdAt = "2020-01-01T00:00:00Z", updatedAt = "2020-01-01T00:00:00Z",
        )
        val repository = SyncRepository(context, mockk(), mockk(), mockk(relaxed = true), tasks,
            mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
            mockk(relaxed = true), mockk(relaxed = true), mockk(), null, queue)
        val createFinishes = CompletableDeferred<Unit>()
        val create = async { queue.withTaskMutation { createFinishes.await() } }
        runCurrent()
        val sse = async { repository.applyRemoteTask(dto) }
        runCurrent()
        coVerify(exactly = 0) { tasks.upsertRemoteIfClean(any()) }
        createFinishes.complete(Unit)
        advanceUntilIdle()
        create.await(); sse.await()
        coVerify(exactly = 1) { tasks.upsertRemoteIfClean(match { it.id == "server" }) }
    }
}
