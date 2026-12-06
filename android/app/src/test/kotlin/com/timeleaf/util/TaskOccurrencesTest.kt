package com.timeleaf.util

import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class TaskOccurrencesTest {
    private fun task(id: String = "master", due: String = "2020-01-01", rule: String? = "FREQ=DAILY") = Task(
        id = id, calendarId = "calendar", createdBy = "user", assignedTo = null,
        title = "Routine", description = null, priority = TaskPriority.MEDIUM,
        dueDate = LocalDate.parse(due), status = TaskStatus.OPEN, version = 1,
        recurrenceRule = rule, recurrenceSeriesId = "series",
    )

    @Test fun `overdue master expands all future previews and only its first occurrence is completable`() {
        val future = expandTaskOccurrences(listOf(task()), LocalDate.parse("2030-01-01"), LocalDate.parse("2030-01-05"))
        assertEquals(5, future.size)
        assertEquals(5, future.map { it.occurrenceDueDate }.distinct().size)
        assertTrue(future.none { it.canComplete })
        val original = expandTaskOccurrences(listOf(task()), LocalDate.parse("2020-01-01"), LocalDate.parse("2020-01-03"))
        assertEquals(listOf(true, false, false), original.map { it.canComplete })
    }

    @Test fun `future earliest occurrence is completable before its due date`() {
        assertTrue(expandTaskOccurrences(listOf(task(due = "2090-01-01")),
            LocalDate.parse("2090-01-01"), LocalDate.parse("2090-01-01")).single().canComplete)
    }

    @Test fun `moved override and split segment cannot bypass earlier unfinished work`() {
        val master = task().copy(recurrenceExceptions = listOf("2020-01-02T00:00:00.000Z"))
        val override = task("override", "2019-12-01", null).copy(parentTaskId = master.id, occurrenceDueDate = "2020-01-02")
        assertEquals(listOf(true, false), withTaskCompletion(listOf(master, override)).map { it.canComplete })
        val next = task("next", "2020-01-03", "DTSTART:20200101T000000Z\nRRULE:FREQ=DAILY")
        assertEquals(listOf(false, true), withTaskCompletion(listOf(next, override)).map { it.canComplete })
        val split = task("split", "2020-01-05")
        assertEquals(listOf(true, false), withTaskCompletion(listOf(master, split)).map { it.canComplete })
    }

    @Test fun `exceptions and preserved DTSTART honor COUNT and recurrenceUntil`() {
        val task = task(due = "2020-01-02", rule = "DTSTART:20200101T000000Z\nRRULE:FREQ=DAILY;COUNT=4")
            .copy(recurrenceExceptions = listOf("2020-01-03T00:00:00Z"), recurrenceUntil = java.time.Instant.parse("2020-01-04T00:00:00Z"))
        assertEquals(listOf("2020-01-02", "2020-01-04"),
            taskOccurrenceDates(task, LocalDate.parse("2020-01-01"), LocalDate.parse("2020-01-10")).map { it.toString() })
    }

    @Test fun `monthly dates skip nonexistent days without drifting and preserve the original interval`() {
        assertEquals(listOf("2026-01-31", "2026-03-31", "2026-05-31"),
            taskOccurrenceDates(task(due = "2026-01-31", rule = "FREQ=MONTHLY;COUNT=3"),
                LocalDate.parse("2026-01-01"), LocalDate.parse("2026-06-01")).map { it.toString() })
        assertEquals(listOf("2026-10-05", "2026-10-19", "2026-11-02"),
            taskOccurrenceDates(task(due = "2026-10-05", rule = "FREQ=WEEKLY;INTERVAL=2"),
                LocalDate.parse("2026-10-01"), LocalDate.parse("2026-11-03")).map { it.toString() })
    }

    @Test fun `daily weekdays filter matches before consuming COUNT`() {
        val scheduled = task(due = "2026-10-05", rule = "FREQ=DAILY;BYDAY=MO,WE,FR;COUNT=3")
        assertEquals(listOf("2026-10-05", "2026-10-07", "2026-10-09"),
            taskOccurrenceDates(scheduled, LocalDate.parse("2026-10-01"), LocalDate.parse("2026-10-12"))
                .map { it.toString() })
    }

    @Test fun `unsupported recurrence rules do not become one-off completable tasks`() {
        val unsupported = task(rule = "FREQ=MONTHLY;BYMONTHDAY=-1")
        assertTrue(taskOccurrenceDates(unsupported, LocalDate.parse("2020-01-01"),
            LocalDate.parse("2020-12-31")).isEmpty())
        assertFalse(withTaskCompletion(listOf(unsupported)).single().canComplete)
        assertTrue(expandTaskOccurrences(listOf(unsupported), LocalDate.parse("2020-01-01"),
            LocalDate.parse("2020-12-31")).isEmpty())
    }

    @Test fun `expansion is not capped at a thousand occurrences`() {
        assertEquals(1096, taskOccurrenceDates(task(), LocalDate.parse("2020-01-01"), LocalDate.parse("2022-12-31")).size)
    }

    @Test fun `excluded leap day finds the next unfinished occurrence beyond two years`() {
        val master = task(due = "2020-02-29", rule = "FREQ=YEARLY;COUNT=3")
            .copy(recurrenceExceptions = listOf("2020-02-29T00:00:00Z"))
        val projected = withTaskCompletion(listOf(master)).single()
        assertEquals(LocalDate.parse("2024-02-29"), projected.dueDate)
        assertTrue(projected.canComplete)
        val previews = expandTaskOccurrences(listOf(master), LocalDate.parse("2024-01-01"), LocalDate.parse("2028-12-31"))
        assertEquals(listOf("2024-02-29", "2028-02-29"), previews.map { it.dueDate.toString() })
        assertEquals(listOf(true, false), previews.map { it.canComplete })
    }

    @Test fun `century interval skips non-leap centuries without unlocking a later split`() {
        val master = task(due = "2000-02-29", rule = "FREQ=YEARLY;INTERVAL=100;COUNT=2")
            .copy(recurrenceExceptions = listOf("2000-02-29T00:00:00Z"))
        val later = task("split", "2500-01-01")
        val eligible = withTaskCompletion(listOf(master, later))
        assertEquals(LocalDate.parse("2400-02-29"), eligible.first().dueDate)
        assertEquals(listOf(true, false), eligible.map { it.canComplete })
    }

    @Test fun `undated standalone tasks remain completable`() {
        assertTrue(withTaskCompletion(listOf(task(rule = null).copy(dueDate = null, recurrenceSeriesId = null))).single().canComplete)
    }
    @Test fun `split moved earlier remains behind the original earlier segment`() {
        val master = task().copy(recurrenceUntil = java.time.Instant.parse("2020-01-02T00:00:00Z"))
        val split = task("split", "2019-12-01").copy(seriesOrderDate = "2020-01-03")
        assertEquals(listOf(true, false), withTaskCompletion(listOf(master, split)).map { it.canComplete })
        assertTrue(withTaskCompletion(listOf(split)).single().canComplete)
    }
    @Test fun `queued offline completion keeps following previews visible but not completable until sync`() {
        val pending = task().copy(status = TaskStatus.DONE)
        val future = expandTaskOccurrences(listOf(pending), LocalDate.parse("2020-01-01"), LocalDate.parse("2020-01-03"))
        assertEquals(listOf("2020-01-02", "2020-01-03"), future.map { it.dueDate.toString() })
        assertTrue(future.all { it.status == TaskStatus.OPEN && !it.canComplete })
        assertFalse(withTaskCompletion(listOf(pending, task("split", "2020-01-04"))).last().canComplete)
    }
    @Test fun `pending scoped edits preserve preview dates without making future work completable`() {
        val pending = task().copy(hasPendingScopedMutation = true)
        val previews = expandTaskOccurrences(listOf(pending), LocalDate.parse("2030-01-01"), LocalDate.parse("2030-01-03"))
        assertEquals(3, previews.size)
        assertTrue(previews.none { it.canComplete })
    }
    @Test fun `undated override still blocks later work and ambiguous legacy overrides fail closed`() {
        val master = task("next", "2020-01-03")
        val override = task("override", "2020-01-02", null).copy(dueDate = null,
            parentTaskId = master.id, occurrenceDueDate = "2020-01-02")
        assertEquals(listOf(false, true), withTaskCompletion(listOf(master, override)).map { it.canComplete })
        val ambiguous = override.copy(occurrenceDueDate = null, dueDate = LocalDate.parse("2019-01-01"))
        assertTrue(withTaskCompletion(listOf(master, ambiguous)).none { it.canComplete })
    }
    @Test fun `excluded cursor projects the next due date without reanchoring COUNT or interval`() {
        val master = task(rule = "FREQ=DAILY;COUNT=3").copy(recurrenceExceptions = listOf("2020-01-01T00:00:00Z"))
        val projected = withTaskCompletion(listOf(master)).single()
        assertEquals(LocalDate.parse("2020-01-02"), projected.dueDate)
        assertEquals("2020-01-02", projected.occurrenceDueDate)
        assertTrue(projected.canComplete)
        assertTrue(projected.recurrenceRule!!.contains("DTSTART:20200101T000000Z"))
        assertEquals(listOf("2020-01-02", "2020-01-03"), expandTaskOccurrences(listOf(projected),
            LocalDate.parse("2020-01-01"), LocalDate.parse("2020-01-10")).map { it.dueDate.toString() })
    }

    @Test fun `same-day tasks order by creation time then id including recurring and identical titles`() {
        val at = { t: String -> java.time.Instant.parse(t) }
        val newest = task("a-new", "2020-01-02", null).copy(title = "Same", createdAt = at("2020-01-01T12:00:00Z"))
        val oldest = task("z-old", "2020-01-02", null).copy(title = "Same", createdAt = at("2020-01-01T08:00:00Z"))
        val tieB = task("b", "2020-01-02", null).copy(createdAt = at("2020-01-01T10:00:00Z"))
        val tieA = task("a", "2020-01-02", null).copy(createdAt = at("2020-01-01T10:00:00Z"))
        val recurring = task("series", "2020-01-01", "FREQ=DAILY").copy(createdAt = at("2020-01-01T09:00:00Z"))
        val ids = expandTaskOccurrences(listOf(newest, tieB, recurring, tieA, oldest),
            LocalDate.parse("2020-01-02"), LocalDate.parse("2020-01-02")).map { it.id }
        assertEquals(listOf("z-old", "series", "a", "b", "a-new"), ids)
    }
}
