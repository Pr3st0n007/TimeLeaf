package com.timeleaf.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.db.entity.CalendarEntity
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.db.entity.TaskEntity
import com.timeleaf.notifications.ReminderScheduler
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test

class SyncRepositoryTest {
    @Test
    fun `revoked calendar removes dirty drafts tasks and reminders but preserves visible attendance`() = runTest {
        val context = mockk<Context>()
        every { context.getSharedPreferences(any(), any()) } returns mockk<SharedPreferences>(relaxed = true)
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
        val attendance = mockk<EventEntity>()
        every { attendance.id } returns "attending"
        coEvery { events.getEventsForCalendar("removed") } returns listOf(draft, attendance)
        val task = mockk<TaskEntity>()
        every { task.id } returns "task"
        every { task.reminderOffsets } returns listOf(30)
        coEvery { tasks.getTasksForCalendar("removed") } returns listOf(task)
        val repository = SyncRepository(context, mockk(), mockk(), events, tasks, calendars, mockk(), reminders,
            mockk(relaxed = true), mockk(relaxed = true), mockk())

        repository.reconcileCalendarSnapshot(emptyList(), setOf("attending"))

        coVerify { events.delete("draft") }
        coVerify { tasks.delete("task") }
        coVerify { reminders.cancel("draft", listOf(10)) }
        coVerify { reminders.cancelTaskReminders("task", listOf(30)) }
        coVerify { calendars.delete("removed") }
        coVerify(exactly = 0) { events.delete("attending") }
        coVerify(exactly = 0) { calendars.delete("offline") }
    }
}