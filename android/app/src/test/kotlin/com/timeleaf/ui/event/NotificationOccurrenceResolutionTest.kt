package com.timeleaf.ui.event

import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventStatus
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationOccurrenceResolutionTest {
    private val occurrence = Instant.parse("2026-10-19T10:00:00Z")
    private val event = Event(
        id = "event-1",
        calendarId = "calendar-1",
        createdBy = "owner-1",
        title = "Product Sync",
        description = null,
        startAt = occurrence,
        endAt = occurrence.plusSeconds(3_600),
        allDay = false,
        location = null,
        recurrenceRule = null,
        status = EventStatus.CONFIRMED,
        version = 1,
        syncedAt = occurrence,
        isDirty = false,
    )

    @Test
    fun `accessible one-off event verifies directly without calendar range access`() = runTest {
        var rangeLookupCount = 0

        val resolution = resolveNotificationOccurrence(event, event.id, occurrence) { _, _ ->
            rangeLookupCount++
            false
        }

        assertEquals(NotificationOccurrenceResolution.AVAILABLE, resolution)
        assertEquals(0, rangeLookupCount)
        assertTrue(shouldMarkNotificationOpened(
            event,
            event.id,
            eventLoading = false,
            occurrenceVerified = true,
            occurrenceUnavailable = false,
            notificationId = "notification-1",
            notificationOwner = "owner-1",
            currentUserId = "owner-1",
        ))
    }

    @Test
    fun `missing or stale one-off target remains unavailable and unread`() = runTest {
        val missing = resolveNotificationOccurrence(null, event.id, occurrence) { _, _ -> true }
        val stale = resolveNotificationOccurrence(
            event,
            event.id,
            occurrence.plusSeconds(1),
        ) { _, _ -> true }

        assertEquals(NotificationOccurrenceResolution.UNAVAILABLE, missing)
        assertEquals(NotificationOccurrenceResolution.UNAVAILABLE, stale)
        assertFalse(shouldMarkNotificationOpened(
            event,
            event.id,
            eventLoading = false,
            occurrenceVerified = true,
            occurrenceUnavailable = true,
            notificationId = "notification-1",
            notificationOwner = "owner-1",
            currentUserId = "owner-1",
        ))
    }

    @Test
    fun `recurring occurrence keeps exact lookup and series fallback`() = runTest {
        val recurring = event.copy(recurrenceRule = "FREQ=WEEKLY")

        val exact = resolveNotificationOccurrence(recurring, recurring.id, occurrence) { calendarId, requested ->
            assertEquals(recurring.calendarId, calendarId)
            assertEquals(occurrence, requested)
            true
        }
        val fallback = resolveNotificationOccurrence(recurring, recurring.id, occurrence) { _, _ -> false }

        assertEquals(NotificationOccurrenceResolution.AVAILABLE, exact)
        assertEquals(NotificationOccurrenceResolution.SERIES_FALLBACK, fallback)
        assertTrue(shouldMarkNotificationOpened(
            recurring,
            recurring.id,
            eventLoading = false,
            occurrenceVerified = true,
            occurrenceUnavailable = false,
            notificationId = "notification-1",
            notificationOwner = "owner-1",
            currentUserId = "owner-1",
        ))
    }
}
