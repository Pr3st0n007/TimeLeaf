package com.timeleaf.notifications

import com.timeleaf.notifications.ReminderScheduler.Companion.computeReminderTimes
import com.timeleaf.notifications.ReminderScheduler.Companion.requestCode
import com.timeleaf.domain.model.EffectiveEventReminder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class ReminderSchedulerTest {

    private val now: Instant = Instant.parse("2026-05-29T10:00:00Z")
    private val startsAt: Instant = now.plus(Duration.ofMinutes(60))

    @Test
    fun `computes reminder times for future offsets`() {
        val targets = computeReminderTimes(startsAt, listOf(15, 5, 0), now)
        // 60-min lead: 15 -> startsAt-15m (45m from now), 5 -> 55m, 0 -> 60m.
        assertEquals(3, targets.size)
        assertEquals(15, targets[0].first)
        assertEquals(startsAt.minus(Duration.ofMinutes(15)), targets[0].second)
        assertEquals(5, targets[1].first)
        assertEquals(0, targets[2].first)
        assertEquals(startsAt, targets[2].second)
    }

    @Test
    fun `filters past triggers`() {
        // 120-min offset against a startsAt that is only 60min in the
        // future puts the trigger 60min in the past and must be dropped.
        val targets = computeReminderTimes(startsAt, listOf(120, 30), now)
        assertEquals(1, targets.size)
        assertEquals(30, targets.single().first)
    }

    @Test
    fun `sorts ascending by trigger time`() {
        val targets = computeReminderTimes(startsAt, listOf(5, 30, 1, 15), now)
        val triggers = targets.map { it.second }
        assertEquals(triggers.sorted(), triggers)
    }

    @Test
    fun `de-duplicates and ignores negative offsets`() {
        val targets = computeReminderTimes(startsAt, listOf(5, 5, -1, 10), now)
        val offsets = targets.map { it.first }
        assertEquals(listOf(10, 5), offsets)
    }

    @Test
    fun `day offsets preserve local wall clock across daylight saving time`() {
        val startsAt = Instant.parse("2026-03-08T13:00:00Z")
        val trigger = computeReminderTimes(
            startsAt,
            listOf(60, 1440, 2880),
            Instant.parse("2026-03-06T00:00:00Z"),
            java.time.ZoneId.of("America/New_York"),
        ).toMap()

        assertEquals(Instant.parse("2026-03-08T12:00:00Z"), trigger.getValue(60))
        assertEquals(Instant.parse("2026-03-07T14:00:00Z"), trigger.getValue(1440))
        assertEquals(Instant.parse("2026-03-06T14:00:00Z"), trigger.getValue(2880))
    }

    @Test
    fun `all day reminder uses configured local time on the calendar day before`() {
        val startsAt = Instant.parse("2026-03-08T00:00:00Z")
        val trigger = computeReminderTimes(
            startsAt,
            listOf(1440),
            Instant.parse("2026-03-06T00:00:00Z"),
            java.time.ZoneId.of("America/New_York"),
            allDay = true,
            timeOfDay = "09:00",
        )

        assertEquals(Instant.parse("2026-03-07T14:00:00Z"), trigger.single().second)
    }

    @Test
    fun `request code is deterministic`() {
        val a = requestCode("event-123", 15)
        val b = requestCode("event-123", 15)
        assertEquals(a, b)
    }

    @Test
    fun `request code differs across event ids and offsets`() {
        val a = requestCode("event-123", 15)
        val b = requestCode("event-124", 15)
        val c = requestCode("event-123", 30)
        assertNotEquals(a, b)
        assertNotEquals(a, c)
    }

    @Test
    fun `empty offsets yields empty target list`() {
        assertTrue(computeReminderTimes(startsAt, emptyList(), now).isEmpty())
    }

    @Test
    fun `startsAt in past yields empty target list`() {
        val past = now.minus(Duration.ofHours(1))
        assertTrue(computeReminderTimes(past, listOf(0, 5, 15), now).isEmpty())
    }

    @Test
    fun `event reminders are scheduled only when the calendar subscription is enabled`() {
        val reminder = EffectiveEventReminder(
            mode = "custom",
            reminderOffsets = listOf(15, 1440),
            subscriptionEnabled = false,
        )

        assertTrue(schedulableReminderOffsets(reminder).isEmpty())
        assertEquals(
            listOf(15, 1440),
            schedulableReminderOffsets(reminder.copy(subscriptionEnabled = true)),
        )
    }

    @Test
    fun `recurring series reminds for the next occurrence instead of the series start`() {
        val seriesStart = Instant.parse("2026-01-05T09:00:00Z")
        val skipped = "2026-05-30T09:00:00Z"

        val targets = ReminderScheduler.computeEventReminderTargets(
            startsAt = seriesStart,
            recurrenceRule = "FREQ=DAILY",
            recurrenceExceptions = listOf(skipped),
            offsets = listOf(15),
            now = now,
            zoneId = java.time.ZoneOffset.UTC,
        )

        // 2026-05-29 09:00 has passed and 2026-05-30 is an exception.
        val occurrence = Instant.parse("2026-05-31T09:00:00Z")
        assertEquals(
            listOf(ReminderScheduler.ReminderTarget(15, occurrence, occurrence.minus(Duration.ofMinutes(15)))),
            targets,
        )
    }

    @Test
    fun `task reminders count back from midnight UTC of the due date like the backend`() {
        val targets = ReminderScheduler.computeTaskReminderTimes("2026-05-30", listOf(0, 60), now)

        assertEquals(
            listOf(60 to Instant.parse("2026-05-29T23:00:00Z"), 0 to Instant.parse("2026-05-30T00:00:00Z")),
            targets,
        )
        assertTrue(ReminderScheduler.computeTaskReminderTimes("not-a-date", listOf(0), now).isEmpty())
    }

    @Test
    fun `reminders only surface for the account that scheduled them`() {
        assertTrue(belongsToCurrentAccount(currentUserId = "u1", alarmOwnerId = "u1"))
        assertTrue(belongsToCurrentAccount(currentUserId = "u1", alarmOwnerId = null))
        assertTrue(!belongsToCurrentAccount(currentUserId = "u2", alarmOwnerId = "u1"))
        assertTrue(!belongsToCurrentAccount(currentUserId = null, alarmOwnerId = "u1"))
    }
}
