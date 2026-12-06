package com.timeleaf.ui.widgets

import android.annotation.SuppressLint
import com.google.gson.Gson
import com.timeleaf.data.network.EventAttendeeDto
import com.timeleaf.data.network.EventDto
import com.timeleaf.data.network.PersonDto
import com.timeleaf.data.preferences.MonthDensity
import com.timeleaf.data.repository.toEntity
import com.timeleaf.ui.calendar.chipMetrics
import com.timeleaf.ui.calendar.monthVisibleCount
import com.timeleaf.ui.calendar.widgetSpanMetrics
import com.timeleaf.data.network.TaskDto
import com.timeleaf.data.db.entity.CachedEventAttendeeEntity
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.io.IOException
import androidx.work.NetworkType
import androidx.work.OutOfQuotaPolicy
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class MonthWidgetDataTest {
    @Test
    fun `sync filter IDs stay separate from the event editor participant list`() {
        val cached = event().copy(filterPersonIds = listOf("child")).toEntity()

        assertEquals(listOf("child"), cached.filterPersonIds)
        assertTrue(cached.participantIds.isEmpty())
    }

    @Test
    fun `Room event projection omits recurrence exceptions`() {
        val start = LocalDate.parse("2026-12-17").atTime(10, 0).toInstant(ZoneOffset.UTC)
        val recurring = event(start = start.toString()).copy(
            recurrenceRule = "FREQ=DAILY;COUNT=3",
            recurrenceExceptions = listOf(start.plusSeconds(86_400).toString()),
        ).toEntity()

        val entries = projectMonthWidgetRoomEvents(
            events = listOf(recurring),
            selectedPeople = emptySet(),
            selectedCalendars = setOf("calendar"),
            people = emptyList(),
            calendarColors = emptyMap(),
            from = start,
            to = start.plusSeconds(3 * 86_400L),
        )

        assertEquals(listOf(start, start.plusSeconds(2 * 86_400L)), entries.map { Instant.parse(it.start) })
    }

    @Test
    fun `Room event projection shows pending state and hides a pending recurring deletion`() {
        val start = Instant.parse("2026-12-17T10:00:00Z")
        val deletedStart = start.plusSeconds(86_400)
        val recurring = event(start = start.toString()).copy(
            recurrenceRule = "FREQ=DAILY;COUNT=3",
        ).toEntity().copy(
            isDeleted = true,
            isDirty = true,
            pendingScope = "this",
            pendingOccurrenceStart = deletedStart,
        )

        val entries = projectMonthWidgetRoomEvents(
            events = listOf(recurring),
            selectedPeople = emptySet(),
            selectedCalendars = setOf("calendar"),
            people = emptyList(),
            calendarColors = emptyMap(),
            from = start,
            to = start.plusSeconds(3 * 86_400L),
        )

        assertEquals(listOf(start, start.plusSeconds(2 * 86_400L)), entries.map { Instant.parse(it.start) })
        assertTrue(entries.all { it.pending })
    }

    @Test
    fun `Room event projection shows cached participant response status`() {
        val start = Instant.parse("2026-12-17T10:00:00Z")
        val cachedEvent = event(start = start.toString()).toEntity().copy(
            filterPersonIds = listOf("alex", "sam"),
        )

        val entries = projectMonthWidgetRoomEvents(
            events = listOf(cachedEvent),
            selectedPeople = setOf("alex", "sam"),
            selectedCalendars = emptySet(),
            people = listOf(MonthWidgetPerson("alex", "Alex"), MonthWidgetPerson("sam", "Sam")),
            calendarColors = emptyMap(),
            from = start,
            to = start.plusSeconds(3_600),
            cachedAttendees = mapOf(
                "event" to listOf(
                    CachedEventAttendeeEntity("owner", "event", "a", "alex", "pending", "Alex", false),
                    CachedEventAttendeeEntity("owner", "event", "s", "sam", "accepted", "Sam", false),
                ),
            ),
        )

        assertEquals("Alex (Offen) · Sam", entries.single().people)
    }

    @Test
    @SuppressLint("RestrictedApi")
    fun `month sync request is an expedited network job where the platform supports it`() {
        val expedited = buildMonthWidgetSyncRequest(42, sdkInt = 31).workSpec
        assertTrue(expedited.expedited)
        assertEquals(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST, expedited.outOfQuotaPolicy)
        assertEquals(NetworkType.CONNECTED, expedited.constraints.requiredNetworkType)

        val legacy = buildMonthWidgetSyncRequest(42, sdkInt = 30).workSpec
        assertFalse(legacy.expedited)
        assertEquals(NetworkType.CONNECTED, legacy.constraints.requiredNetworkType)
    }

    @Test
    fun `widget retries transient failures but not permanent API errors`() {
        assertTrue(isRetryableWidgetFailure(IOException("offline")))
        assertTrue(isRetryableWidgetFailure(HttpException(Response.error<Any>(503, "{}".toResponseBody()))))
        assertTrue(isRetryableWidgetFailure(WidgetRequestException("RATE_LIMITED")))
        assertFalse(isRetryableWidgetFailure(HttpException(Response.error<Any>(403, "{}".toResponseBody()))))
        assertFalse(isRetryableWidgetFailure(WidgetRequestException("FORBIDDEN")))
        assertFalse(isRetryableWidgetFailure(IllegalStateException("invalid response")))
    }

    @Test
    fun `compact fits more chips while overflow and large fonts consume real space`() {
        fun visible(density: MonthDensity, scale: Float, hiddenSpans: Int = 0, total: Int = 12): Int {
            val metrics = density.chipMetrics()
            return monthVisibleCount(total, 100f, metrics.height(scale), metrics.gap, 14f * scale, hiddenSpans)
        }
        assertEquals(6, visible(MonthDensity.STANDARD, 1f))
        assertEquals(7, visible(MonthDensity.COMPACT, 1f))
        assertEquals(4, visible(MonthDensity.STANDARD, 1.3f))
        assertEquals(5, visible(MonthDensity.COMPACT, 1.3f))
        assertEquals(5, visible(MonthDensity.STANDARD, 1f, total = 5))
        assertEquals(5, visible(MonthDensity.STANDARD, 1f, hiddenSpans = 2, total = 5))
        assertEquals(2, 5 - visible(MonthDensity.STANDARD, 1f, hiddenSpans = 2, total = 5) + 2)
        assertEquals(0, monthVisibleCount(12, 0f, 18f, 1.5f, 14f))
        assertEquals(0, monthVisibleCount(0, 100f, 18f, 1.5f, 14f, hiddenSpans = 4))
    }

    @Test
    fun `widget span pitch includes font scale padding and gaps`() {
        val standard = MonthDensity.STANDARD.widgetSpanMetrics()
        val compact = MonthDensity.COMPACT.widgetSpanMetrics()
        assertEquals(12f, standard.pitch(1f), 0.01f)
        assertEquals(10f, compact.pitch(1f), 0.01f)
        assertTrue(standard.pitch(1.3f) > standard.pitch(1f))
        assertEquals(1, (25.8f / standard.pitch(1.3f)).toInt())
        assertEquals(2, (25.8f / compact.pitch(1.3f)).toInt())
    }

    private val people = listOf(PersonDto("self", "account", "Alex", true), PersonDto("child", null, "Emma", true))
    private fun event(visibility: String = "full", start: String = "2026-10-17T10:00:00Z"): EventDto =
        Gson().fromJson("""{"id":"event","calendar_id":"calendar","created_by":"self","title":"Private title",
            "start_at":"$start","end_at":"2026-10-17T11:00:00Z","visibility":"$visibility",
            "created_at":"2026-10-01T00:00:00Z","updated_at":"2026-10-01T00:00:00Z",
            "status":"confirmed","label_color":null,"response_status":"pending"}""", EventDto::class.java)

    @Test
    fun `task projection follows widget assignments or calendars and calendar status semantics`() {
        val task = Gson().fromJson("""{"id":"task","calendar_id":"other","created_by":"self",
            "assigned_to":"child","title":"Homework","due_date":"2026-10-17T00:00:00Z",
            "status":"open","priority":"medium","version":1,
            "created_at":"2026-10-01T00:00:00Z","updated_at":"2026-10-01T00:00:00Z"}""", TaskDto::class.java)
        val gridStart = LocalDate.parse("2026-09-28")
        val zone = ZoneId.of("Europe/Berlin")
        val tasks = listOf(task, task, task.copy(id = "in-progress", status = "in_progress"),
            task.copy(id = "calendar-task", assignedTo = null, calendarId = "chosen"),
            task.copy(id = "unassigned-authored", assignedTo = null),
            task.copy(id = "other-person", assignedTo = "stranger"),
            task.copy(id = "done", status = "done"), task.copy(id = "cancelled", status = "cancelled"),
            task.copy(id = "deleted", deletedAt = "2026-10-17T00:00:00Z"),
            task.copy(id = "undated", dueDate = null), task.copy(id = "invalid", dueDate = "bad"),
            task.copy(id = "before", dueDate = gridStart.minusDays(1).toString()),
            task.copy(id = "after", dueDate = gridStart.plusDays(42).toString()))
        val entries = projectMonthWidgetTasks(tasks, setOf("child"), setOf("chosen"), gridStart, zone)
        assertEquals(listOf("task", "in-progress", "calendar-task"), entries.map { it.id })
        assertTrue(entries.all { it.task && it.allDay && !it.busy && !it.pending })
        assertEquals("2026-10-16T22:00:00Z", entries.first().start)
        assertEquals("2026-10-17T22:00:00Z", entries.first().end)
        assertTrue(projectMonthWidgetTasks(tasks, emptySet(), emptySet(), gridStart, zone).isEmpty())
        val boundaries = projectMonthWidgetTasks(listOf(task.copy(dueDate = gridStart.toString()),
            task.copy(dueDate = gridStart.plusDays(41).toString())), setOf("child"), emptySet(), gridStart, zone)
        assertEquals(2, boundaries.size)
    }

    @Test
    fun `old snapshot entries remain events when task discriminator is absent`() {
        val old = Gson().fromJson("""{"id":"event","title":"Event","start":"2026-10-17T10:00:00Z",
            "end":"2026-10-17T11:00:00Z","allDay":false,"busy":false,"people":"","pending":false}""",
            MonthWidgetEntry::class.java)
        assertFalse(old.task)
    }

    private fun recurringTask(rule: String = "FREQ=DAILY"): TaskDto = Gson().fromJson(
        """{"id":"master","calendar_id":"other","created_by":"self","assigned_to":"child",
            "title":"Routine","due_date":"2026-09-21","status":"open","priority":"medium","version":1,
            "created_at":"2026-09-01T00:00:00Z","updated_at":"2026-09-01T00:00:00Z"}""", TaskDto::class.java)
        .copy(recurrenceRule = rule, recurrenceSeriesId = "series")

    @Test
    fun `masters before grid expand all 42 days and preserve weekly monthly and distinct occurrences`() {
        val start = LocalDate.parse("2026-09-28")
        val zone = ZoneId.of("Europe/Berlin")
        val daily = recurringTask()
        val weekly = daily.copy(id = "weekly", recurrenceRule = "FREQ=WEEKLY")
        val monthly = daily.copy(id = "monthly", dueDate = "2026-08-05", recurrenceRule = "FREQ=MONTHLY")
        val entries = projectMonthWidgetTasks(listOf(daily, daily, weekly, monthly), setOf("child"), emptySet(), start, zone)
        fun dates(id: String) = entries.filter { it.id == id }.map { java.time.Instant.parse(it.start).atZone(zone).toLocalDate() }
        assertEquals((0L..41L).map(start::plusDays), dates("master"))
        assertEquals((0L..5L).map { start.plusWeeks(it) }, dates("weekly"))
        assertEquals(listOf(LocalDate.parse("2026-10-05"), LocalDate.parse("2026-11-05")), dates("monthly"))
        assertTrue(entries.all { it.task && it.allDay && !it.busy && !it.pending })
        assertEquals(entries.size, entries.distinctBy { it.id to it.start }.size)
        val dstDay = entries.single { it.id == "master" && it.start == "2026-10-24T22:00:00Z" }
        assertEquals("2026-10-25T23:00:00Z", dstDay.end)
        val west = projectMonthWidgetTasks(listOf(daily.copy(dueDate = "2026-09-21T00:00:00Z")),
            setOf("child"), emptySet(), start, ZoneId.of("America/Los_Angeles"))
        assertEquals("2026-09-28T07:00:00Z", west.first().start)
        assertEquals("2026-11-09T08:00:00Z", west.last().end)
    }

    @Test
    fun `recurring tasks retain people OR calendars and explicit empty assignee roster semantics`() {
        val start = LocalDate.parse("2026-09-28")
        val task = recurringTask("FREQ=WEEKLY")
        val tasks = listOf(task.copy(assignedTo = "stranger", assigneeIds = listOf("stranger", "child")),
            task.copy(id = "calendar", calendarId = "chosen", assigneeIds = emptyList()),
            task.copy(id = "cleared", assigneeIds = emptyList()),
            task.copy(id = "creator-only", assignedTo = null),
            task.copy(id = "account-not-person", assignedTo = "account"))
        val entries = projectMonthWidgetTasks(tasks, setOf("child"), setOf("chosen"), start, ZoneId.of("UTC"))
        assertEquals(mapOf("master" to 6, "calendar" to 6), entries.groupingBy { it.id }.eachCount())
        assertTrue(projectMonthWidgetTasks(tasks, emptySet(), emptySet(), start, ZoneId.of("UTC")).isEmpty())
    }

    @Test
    fun `exceptions moved overrides COUNT DTSTART and until survive API mapping`() {
        val start = LocalDate.parse("2026-09-28")
        val task = recurringTask("DTSTART:20260921T000000Z\nRRULE:FREQ=DAILY;COUNT=12").copy(
            dueDate = "2026-09-27T00:00:00Z",
            recurrenceExceptions = listOf("2026-09-29T00:00:00.000Z", "2026-09-30"))
        val moved = task.copy(id = "moved", recurrenceRule = null, parentTaskId = "master",
            dueDate = "2026-10-05", occurrenceDueDate = "2026-09-29")
        val limited = task.copy(id = "until", recurrenceExceptions = emptyList(),
            recurrenceUntil = "2026-09-30T00:00:00Z")
        val ruleUntil = task.copy(id = "rule-until", recurrenceRule = "FREQ=DAILY;UNTIL=20260929T000000Z",
            recurrenceExceptions = emptyList())
        val entries = projectMonthWidgetTasks(listOf(task, moved, moved, limited, ruleUntil), setOf("child"), emptySet(), start, ZoneId.of("UTC"))
        fun dates(id: String) = entries.filter { it.id == id }.map { it.start.substringBefore('T') }
        assertEquals(listOf("2026-09-28", "2026-10-01", "2026-10-02"), dates("master"))
        assertEquals(listOf("2026-10-05"), dates("moved"))
        assertEquals(listOf("2026-09-28", "2026-09-29", "2026-09-30"), dates("until"))
        assertEquals(listOf("2026-09-28", "2026-09-29"), dates("rule-until"))
    }

    @Test
    fun `deleted cancelled completed undated and exhausted masters never generate previews`() {
        val task = recurringTask()
        val tasks = listOf(task.copy(deletedAt = "2026-09-22T00:00:00Z"),
            task.copy(id = "cancelled", status = "cancelled"), task.copy(id = "done", status = "done"),
            task.copy(id = "count", recurrenceRule = "FREQ=DAILY;COUNT=2"),
            task.copy(id = "until", recurrenceUntil = "2026-09-22T00:00:00Z"),
            task.copy(id = "undated", dueDate = null), task.copy(id = "invalid", dueDate = "bad"))
        assertTrue(projectMonthWidgetTasks(tasks, setOf("child"), emptySet(), LocalDate.parse("2026-09-28"), ZoneId.of("UTC")).isEmpty())
    }

    @Test
    fun `busy projection cannot expose title color names or invitation status`() {
        val result = projectMonthWidgetEntries(listOf(event("busy").copy(labelColor = "#ff0000")), people,
            mapOf("event" to listOf(EventAttendeeDto("attendance", "event", "child", "pending"))),
            mapOf("calendar" to "#00ff00"), mapOf("calendar" to "Family")).single()
        assertEquals("Belegt", result.title)
        assertNull(result.color)
        assertNull(result.labelColor)
        assertNull(result.calendarName)
        assertEquals("", result.people)
        assertFalse(result.pending)
        assertTrue(result.busy)
    }

    @Test
    fun `full event projection prefers label color and preserves alpha per occurrence`() {
        val master = event().copy(labelColor = "#FF000080")
        val occurrence = event(start = "2026-10-18T10:00:00Z").copy(
            id = "occurrence",
            parentEventId = "event",
            labelColor = "#0000FF40",
        )
        val allDay = event(start = "2026-10-19T00:00:00Z").copy(
            id = "all-day",
            allDay = true,
            labelColor = "#00FF00",
        )
        val result = projectMonthWidgetEntries(listOf(master, occurrence, allDay), people, emptyMap(),
            mapOf("calendar" to "#00ff00"), mapOf("calendar" to "Family"))

        assertEquals("#00ff00", result.single { it.id == "event" }.color)
        assertEquals("#FF000080", result.single { it.id == "event" }.labelColor)
        assertEquals("Family", result.single { it.id == "event" }.calendarName)
        assertEquals("#00ff00", result.single { it.id == "occurrence" }.color)
        assertEquals("#0000FF40", result.single { it.id == "occurrence" }.labelColor)
        assertEquals("#00ff00", result.single { it.id == "all-day" }.color)
        assertEquals("#00FF00", result.single { it.id == "all-day" }.labelColor)
        assertEquals(0x80FF0000.toInt(), parseCalendarColorInt(result.first().labelColor))

        val transparent = projectMonthWidgetEntries(
            listOf(event().copy(labelColor = "#FF000000")),
            people,
            emptyMap(),
            mapOf("calendar" to "#00ff00"),
        ).single()
        assertEquals("#00ff00", transparent.color)
        assertEquals("#FF000000", transparent.labelColor)
        assertEquals(0x00FF0000, parseCalendarColorInt(transparent.labelColor))

        val fallback = projectMonthWidgetEntries(listOf(event().copy(labelColor = null)), people,
            emptyMap(), mapOf("calendar" to "#00ff00")).single()
        assertEquals("#00ff00", fallback.color)
        assertNull(fallback.labelColor)
    }

    @Test
    fun `limited visibility projection never exposes label color`() {
        for (visibility in listOf("busy", "title")) {
            val result = projectMonthWidgetEntries(
                listOf(event(visibility).copy(labelColor = "#FF0000")),
                people,
                emptyMap(),
                mapOf("calendar" to "#00ff00"),
            ).single()

            assertNull(result.color)
            assertNull(result.labelColor)
            assertNull(result.calendarName)
        }
    }

    @Test
    fun `unknown and hidden visibility produce no entries`() {
        assertTrue(projectMonthWidgetEntries(listOf(event("none"), event("unknown"), event().copy(visibility = null)),
            people, emptyMap(), emptyMap()).isEmpty())
    }

    @Test
    fun `shared events are deduplicated but recurring occurrences remain distinct`() {
        val result = projectMonthWidgetEntries(listOf(event(), event(), event(start = "2026-10-18T10:00:00Z")), people, emptyMap(), emptyMap())
        assertEquals(2, result.size)
    }

    @Test
    fun `mixed responses stay person specific and exclude declined or unselected people`() {
        val attendees = listOf(EventAttendeeDto("1", "event", "self", "accepted"),
            EventAttendeeDto("2", "event", "child", "pending"), EventAttendeeDto("3", "event", "stranger", "accepted"))
        val result = projectMonthWidgetEntries(listOf(event()), people, mapOf("event" to attendees), mapOf("calendar" to "#00ff00")).single()
        assertEquals("Alex · Emma (Offen)", result.people)
        assertFalse(result.pending)
        assertEquals("#00ff00", result.color)
        val declined = projectMonthWidgetEntries(listOf(event()), people,
            mapOf("event" to attendees.map { it.copy(responseStatus = "declined") }), emptyMap()).single()
        assertEquals("", declined.people)
        assertFalse(declined.pending)
    }

    @Test
    fun `union prefers the most detailed authorized projection in either order`() {
        for (events in listOf(listOf(event("busy"), event("full")), listOf(event("full"), event("busy")))) {
            val entry = projectMonthWidgetEntries(events, people, emptyMap(), mapOf("calendar" to "#00ff00")).single()
            assertEquals("Private title", entry.title)
            assertFalse(entry.busy)
            assertEquals("#00ff00", entry.color)
        }
        val title = projectMonthWidgetEntries(listOf(event("busy"), event("title")), people, emptyMap(), emptyMap()).single()
        assertEquals("Private title", title.title)
        assertNull(title.color)
    }

    @Test
    fun `recurring override uses parent attendance and normalized occurrence keys`() {
        val occurrence = event().copy(parentEventId = "parent")
        val entry = projectMonthWidgetEntries(listOf(occurrence,
            occurrence.copy(startAt = "2026-10-17T12:00:00+02:00")), people,
            mapOf("event" to listOf(EventAttendeeDto("1", "parent", "child", "pending"))), emptyMap()).single()
        assertEquals("Emma (Offen)", entry.people)
        assertTrue(entry.pending)
    }

    @Test
    fun `assignment uses Person id never the linked account id`() {
        val task = Gson().fromJson("""{"id":"task","calendar_id":"other","created_by":"self",
            "assigned_to":"account","title":"Not assigned to this person","due_date":"2026-10-17","status":"open",
            "priority":"medium","created_at":"2026-10-01T00:00:00Z","updated_at":"2026-10-01T00:00:00Z"}""",
            TaskDto::class.java)
        assertTrue(projectMonthWidgetTasks(listOf(task), setOf("self"), emptySet(),
            LocalDate.parse("2026-09-28"), ZoneId.of("UTC")).isEmpty())
        assertEquals(1, projectMonthWidgetTasks(listOf(task.copy(assignedTo = "self")), setOf("self"), emptySet(),
            LocalDate.parse("2026-09-28"), ZoneId.of("UTC")).size)
    }

    @Test
    fun `pending status comes from authorized attendees not viewer status`() {
        val result = projectMonthWidgetEntries(listOf(event()), people, emptyMap(), emptyMap()).single()
        assertFalse(result.pending)
    }

    @Test
    fun `task projection matches any assignee and treats an explicit empty roster as unassigned`() {
        val day = LocalDate.of(2026, 10, 17)
        val zone = ZoneId.of("Europe/Berlin")
        val task = Gson().fromJson("""{"id":"multi","calendar_id":"other","created_by":"account",
            "assigned_to":"stranger","assignee_ids":["stranger","child"],
            "title":"Shared task","due_date":"$day","status":"open","priority":"medium",
            "created_at":"2026-10-01T00:00:00Z","updated_at":"2026-10-01T00:00:00Z"}""", TaskDto::class.java)
        val result = projectMonthWidgetTasks(listOf(task,
            task.copy(id = "cleared", assignedTo = "child", assigneeIds = emptyList())),
            setOf("child"), emptySet(), day, zone)
        assertEquals(listOf("multi"), result.map { it.id })
        assertEquals(day.atStartOfDay(zone).toInstant().toString(), result.single().start)
    }
}