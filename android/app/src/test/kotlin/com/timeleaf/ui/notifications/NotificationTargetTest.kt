package com.timeleaf.ui.notifications

import com.timeleaf.data.repository.Notification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class NotificationTargetTest {
    private val owner = "10000000-0000-4000-8000-000000000001"
    private val notificationId = "10000000-0000-4000-8000-000000000002"
    private val targetId = "10000000-0000-4000-8000-000000000003"

    @Test
    fun `event route preserves occurrence and account-bound read identity`() {
        val route = notificationTargetRoute(notification(
            targetType = "event",
            targetId = targetId,
            eventId = targetId,
            occurrenceStart = "2026-10-19T10:00:00Z",
        ), owner)

        assertEquals(
            "event_detail/$targetId?notificationId=$notificationId&notificationOwner=$owner&occurrenceStart=2026-10-19T10%3A00%3A00Z",
            route,
        )
    }

    @Test
    fun `task and invitation routes include only identified targets`() {
        assertEquals(
            "task/$targetId?notificationId=$notificationId&notificationOwner=$owner",
            notificationTargetRoute(notification(targetType = "task", targetId = targetId), owner),
        )
        assertEquals(
            "settings/calendars?notificationId=$notificationId&notificationOwner=$owner&notificationInvite=$targetId&notificationCalendar=$targetId",
            notificationTargetRoute(notification(
                type = "invite",
                targetType = "calendar",
                targetId = targetId,
                inviteId = targetId,
            ), owner),
        )
    }

    @Test
    fun `missing identifiers and account changes do not create a route`() {
        assertNull(notificationTargetRoute(notification(targetType = "event", targetId = null), owner))
        assertNull(notificationTargetRoute(notification(targetType = "event", targetId = targetId), "10000000-0000-4000-8000-000000000004"))
        assertNull(notificationTargetRoute(notification(
            targetType = "event",
            targetId = "not-a-uuid",
        ), owner))
    }

    @Test
    fun `notifications whose target access was lost cannot navigate`() {
        assertNull(notificationTargetRoute(notification(
            targetType = "event",
            targetId = targetId,
        ).copy(targetUnavailable = true), owner))
    }

    private fun notification(
        type: String = "reminder",
        targetType: String?,
        targetId: String?,
        eventId: String? = null,
        inviteId: String? = null,
        occurrenceStart: String? = null,
    ) = Notification(
        id = notificationId,
        type = type,
        title = "title",
        body = "body",
        createdAt = 0L,
        readAt = null,
        eventId = eventId,
        calendarId = targetId.takeIf { targetType == "calendar" },
        ownerUserId = owner,
        targetType = targetType,
        targetId = targetId,
        inviteId = inviteId,
        occurrenceStart = occurrenceStart?.let { java.time.Instant.parse(it).toEpochMilli() },
    )
}
