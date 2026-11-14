package com.timeleaf.data.sync

import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.db.entity.TaskEntity
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.Instant

class ConflictResolverTest {
    private val eventDao = mockk<EventDao>(relaxed = true)
    private val taskDao = mockk<TaskDao>(relaxed = true)
    private val resolver = ConflictResolver(eventDao, taskDao)
    private val instant = Instant.parse("2026-11-14T12:00:00Z")

    private val event = EventEntity(
        id = "event", calendarId = "calendar", createdBy = "user", title = "Local event",
        description = "Keep local fields", startAt = instant, endAt = instant.plusSeconds(3600),
        allDay = false, location = "Home", recurrenceRule = null, status = "confirmed",
        version = 3, syncedAt = instant, isDirty = true, createdAt = instant, updatedAt = instant,
        pendingScope = "this_and_future", participantIds = listOf("person"),
    )
    private val task = TaskEntity(
        id = "task", calendarId = "calendar", createdBy = "user", assignedTo = "person",
        title = "Local task", description = "Keep local fields", priority = "high",
        dueDate = "2026-11-14", status = "open", version = 3, syncedAt = instant,
        isDirty = true, createdAt = instant, updatedAt = instant, pendingScope = "all",
    )

    @Test
    fun `server wins event clears only dirty flag`() = runTest {
        resolver.resolveEventConflict(event, serverVersion = 7)
        coVerify(exactly = 1) { eventDao.upsert(event.copy(isDirty = false)) }
        coVerify(exactly = 0) { taskDao.upsert(any()) }
    }

    @Test
    fun `client wins event adopts server version or keeps local version`() = runTest {
        for (version in listOf(7, null)) {
            resolver.resolveEventConflict(event.copy(isDirty = false),
                ConflictResolver.ConflictStrategy.CLIENT_WINS, serverVersion = version)
            coVerify(exactly = 1) {
                eventDao.upsert(event.copy(isDirty = true, version = version ?: event.version))
            }
        }
        coVerify(exactly = 0) { taskDao.upsert(any()) }
    }

    @Test
    fun `server wins task clears only dirty flag`() = runTest {
        resolver.resolveTaskConflict(task, serverVersion = 7)
        coVerify(exactly = 1) { taskDao.upsert(task.copy(isDirty = false)) }
        coVerify(exactly = 0) { eventDao.upsert(any()) }
    }

    @Test
    fun `client wins task adopts server version or keeps local version`() = runTest {
        for (version in listOf(7, null)) {
            resolver.resolveTaskConflict(task.copy(isDirty = false),
                ConflictResolver.ConflictStrategy.CLIENT_WINS, serverVersion = version)
            coVerify(exactly = 1) {
                taskDao.upsert(task.copy(isDirty = true, version = version ?: task.version))
            }
        }
        coVerify(exactly = 0) { eventDao.upsert(any()) }
    }
}
