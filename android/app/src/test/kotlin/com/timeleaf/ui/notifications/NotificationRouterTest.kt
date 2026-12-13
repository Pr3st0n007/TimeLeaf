package com.timeleaf.ui.notifications

import com.timeleaf.data.repository.Notification
import com.timeleaf.ui.Screen
import com.timeleaf.ui.widgets.QuickAddWidget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class NotificationRouterTest {
    private val owner = "10000000-0000-4000-8000-000000000001"
    private val notificationId = "10000000-0000-4000-8000-000000000002"
    private val targetId = "10000000-0000-4000-8000-000000000003"
    private val otherUser = "10000000-0000-4000-8000-000000000004"
    private val today = LocalDate.of(2026, 11, 15)
    private val unavailable = RouteDecision.Inbox(InboxNotice.TARGET_UNAVAILABLE)
    private val otherAccount = RouteDecision.Inbox(InboxNotice.OTHER_ACCOUNT)

    private fun open(route: Screen) = RouteDecision.Open(route, viaInbox = true)

    @Test
    fun `every notification type routes to its target above the inbox`() {
        val event = Screen.EventDetail(targetId, notificationId = notificationId, notificationOwner = owner)
        val task = Screen.Task(targetId, notificationId = notificationId, notificationOwner = owner)
        val calendar = Screen.CalendarDetail(targetId, notificationId = notificationId, notificationOwner = owner)
        val invite = Screen.Calendars(
            notificationId = notificationId,
            notificationOwner = owner,
            notificationInvite = targetId,
            notificationCalendar = targetId,
            fromInbox = true,
        )
        val expected = listOf(
            Triple("reminder", "event", open(event)),
            Triple("reminder", "task", open(task)),
            Triple("new_event", "event", open(event)),
            Triple("event_update", "event", open(event)),
            Triple("update", "event", open(event)),
            Triple("event_activity", "event", open(event)),
            Triple("comment", "event", open(event)),
            Triple("reaction", "event", open(event)),
            Triple("task_assignment", "task", open(task)),
            Triple("calendar_membership", "calendar", open(calendar)),
            Triple("update", "calendar", open(calendar)),
            Triple("event_update", "calendar", open(calendar)),
            Triple("calendar_invite", "calendar", open(invite)),
            Triple("invite", "calendar", open(invite)),
            Triple("event_unavailable", "event", RouteDecision.Inbox()),
            Triple("some_future_type", "event", open(event)),
            Triple("reminder", "calendar", unavailable),
            Triple("reminder", "unknown", unavailable),
        )
        expected.forEach { (type, targetType, decision) ->
            assertEquals(
                "$type/$targetType",
                decision,
                NotificationRouter.forNotification(notification(type, targetType), owner),
            )
        }
    }

    @Test
    fun `event route keeps the occurrence`() {
        val decision = NotificationRouter.forNotification(
            notification("reminder", "event", occurrenceStart = "2026-10-19T10:00:00Z"),
            owner,
        )
        assertEquals(
            open(
                Screen.EventDetail(
                    targetId,
                    notificationId = notificationId,
                    notificationOwner = owner,
                    occurrenceStart = "2026-10-19T10:00:00Z",
                ),
            ),
            decision,
        )
    }

    @Test
    fun `missing or unusable targets fall back to the inbox with a notice`() {
        listOf(
            notification("reminder", "event").copy(targetId = null),
            notification("reminder", "event").copy(targetId = "not-a-uuid", eventId = "not-a-uuid"),
            notification("reminder", "event").copy(eventId = null),
            notification("reminder", "event").copy(targetUnavailable = true),
            notification("reminder", null),
            notification("reminder", "task").copy(ownerUserId = null),
            notification("calendar_invite", "calendar").copy(inviteId = null),
            notification("calendar_invite", "calendar").copy(targetUnavailable = true),
            notification("calendar_invite", "calendar").copy(invitationOutcome = null),
        ).forEach { assertEquals(it.toString(), unavailable, NotificationRouter.forNotification(it, owner)) }
    }

    @Test
    fun `only pending invitation outcomes can navigate`() {
        listOf("accepted", "declined", "withdrawn", "deleted_calendar", "unknown").forEach { outcome ->
            val resolved = notification("calendar_invite", "calendar").copy(invitationOutcome = outcome)
            assertEquals(unavailable, NotificationRouter.forNotification(resolved, owner))
            assertEquals(outcome, resolvedInvitationOutcome(resolved))
        }
        val legacy = notification("calendar_invite", "calendar").copy(invitationOutcome = null)
        assertEquals("unavailable", resolvedInvitationOutcome(legacy))
        val contradictory = notification("calendar_invite", "calendar").copy(targetUnavailable = true)
        assertEquals("unavailable", resolvedInvitationOutcome(contradictory))
        assertNull(resolvedInvitationOutcome(notification("calendar_invite", "calendar")))
    }

    @Test
    fun `a foreign owner never reaches the target`() {
        assertEquals(otherAccount, NotificationRouter.forNotification(notification("reminder", "event"), otherUser))
        assertEquals(otherAccount, NotificationRouter.forNotification(notification("reminder", "event"), null))
        assertEquals(
            otherAccount,
            NotificationRouter.resolve(systemLink("reminder", "event"), otherUser, today),
        )
        assertEquals(
            otherAccount,
            NotificationRouter.resolve(
                AppLink(localReminder = true, targetType = "task", targetId = "task-9", notificationOwner = owner),
                otherUser,
                today,
            ),
        )
        // Without an owner the account cannot be verified, so the target stays closed.
        assertEquals(
            unavailable,
            NotificationRouter.resolve(systemLink("reminder", "event").copy(notificationOwner = null), owner, today),
        )
    }

    @Test
    fun `system notification tap and inbox tap agree`() {
        listOf("reminder" to "event", "task_assignment" to "task", "calendar_membership" to "calendar")
            .forEach { (type, targetType) ->
                val lookup = NotificationRouter.resolve(systemLink(type, targetType), owner, today)
                    as RouteDecision.Lookup
                assertEquals(notificationId, lookup.notificationId)
                assertEquals(owner, lookup.ownerUserId)
                assertEquals(false, lookup.refresh)
                assertEquals(
                    NotificationRouter.forNotification(notification(type, targetType), owner),
                    lookup.fallback,
                )
            }
        val occurrence = "2026-10-19T10:00:00Z"
        val recurring = NotificationRouter.resolve(
            systemLink("reminder", "event").copy(occurrenceStart = occurrence),
            owner,
            today,
        ) as RouteDecision.Lookup
        assertEquals(
            NotificationRouter.forNotification(notification("reminder", "event", occurrenceStart = occurrence), owner),
            recurring.fallback,
        )
        val malformed = NotificationRouter.resolve(
            systemLink("reminder", "event").copy(occurrenceStart = "yesterday"),
            owner,
            today,
        ) as RouteDecision.Lookup
        assertEquals(unavailable, malformed.fallback)
    }

    @Test
    fun `invitation taps need the refreshed inbox entry`() {
        val lookup = NotificationRouter.resolve(
            systemLink("calendar_invite", "calendar").copy(inviteId = targetId),
            owner,
            today,
        ) as RouteDecision.Lookup
        assertTrue(lookup.refresh)
        assertEquals(unavailable, lookup.fallback)
    }

    @Test
    fun `local reminders open their item and read the matching inbox entries`() {
        assertEquals(
            RouteDecision.Open(
                Screen.Task("task-9", fromNotification = true),
                viaInbox = true,
                ReminderTarget("task", "task-9"),
            ),
            NotificationRouter.resolve(
                AppLink(localReminder = true, targetType = "task", targetId = "task-9", notificationOwner = owner),
                owner,
                today,
            ),
        )
        // Reminders posted before the owner extra existed keep working.
        assertEquals(
            RouteDecision.Open(
                Screen.EventDetail("event-123", occurrenceStart = "2026-11-09T08:00:00Z", fromNotification = true),
                viaInbox = true,
                ReminderTarget("event", "event-123"),
            ),
            NotificationRouter.resolve(
                AppLink(
                    localReminder = true,
                    targetType = "event",
                    targetId = "event-123",
                    occurrenceStart = "2026-11-09T08:00:00Z",
                ),
                owner,
                today,
            ),
        )
        listOf(
            AppLink(localReminder = true, targetType = "task", targetId = "../task"),
            AppLink(localReminder = true, targetType = "calendar", targetId = "cal-1"),
            AppLink(localReminder = true, targetType = "task"),
        ).forEach { assertEquals(unavailable, NotificationRouter.resolve(it, owner, today)) }
    }

    @Test
    fun `old-format reminder intent with only an event id still opens the event`() {
        assertEquals(
            open(Screen.EventDetail("event-123", fromNotification = true)),
            NotificationRouter.resolve(AppLink(legacyEventId = "event-123"), owner, today),
        )
        assertEquals(RouteDecision.None, NotificationRouter.resolve(AppLink(legacyEventId = "../event"), owner, today))
    }

    @Test
    fun `widgets and external uris keep their routes`() {
        fun route(link: AppLink) = (NotificationRouter.resolve(link, owner, today) as? RouteDecision.Open)
            ?.also { assertEquals(false, it.viaInbox) }
            ?.route
        assertEquals(
            Screen.CalendarDate(date = "2026-11-15", create = true),
            route(AppLink(action = QuickAddWidget.ACTION_QUICK_ADD)),
        )
        assertEquals(Screen.Tasks, route(AppLink(uri = "timeleaf://tasks")))
        assertEquals(Screen.Calendar, route(AppLink(uri = "timeleaf://calendar")))
        assertEquals(Screen.Calendar, route(AppLink(uri = "timeleaf://calendar?date=invalid&openDay=true")))
        assertEquals(
            Screen.CalendarDate(date = "2026-11-09", openDay = true, monthView = true),
            route(AppLink(uri = "timeleaf://calendar?date=2026-11-09&openDay=true&monthView=true")),
        )
        assertEquals(Screen.Task("task-1"), route(AppLink(uri = "timeleaf://task/task-1")))
        assertEquals(Screen.CalendarEvent("event-123"), route(AppLink(uri = "timeleaf://event/event-123")))
        assertEquals(
            Screen.EventDetail("event-123", occurrenceStart = "2026-11-09T08:00:00Z", widgetDate = "2026-11-10"),
            route(
                AppLink(
                    uri = "timeleaf://event/event-123?details=true" +
                        "&occurrenceStart=2026-11-09T08%3A00%3A00Z&widgetDate=2026-11-10",
                ),
            ),
        )
        assertNull(route(AppLink(uri = "timeleaf://task/..%2Ftask")))
        assertNull(route(AppLink(uri = "timeleaf://widget/month/3/configure")))
        assertNull(route(AppLink(uri = "https://example.com/event/event-123")))
        assertNull(route(AppLink()))
    }

    private fun systemLink(type: String, targetType: String) = AppLink(
        notificationId = notificationId,
        notificationOwner = owner,
        notificationType = type,
        targetType = targetType,
        targetId = targetId,
        legacyEventId = targetId.takeIf { targetType == "event" },
    )

    private fun notification(
        type: String,
        targetType: String?,
        occurrenceStart: String? = null,
    ) = Notification(
        id = notificationId,
        type = type,
        title = "title",
        body = "body",
        createdAt = 0L,
        readAt = null,
        eventId = targetId.takeIf { targetType == "event" },
        calendarId = targetId.takeIf { targetType == "calendar" },
        ownerUserId = owner,
        targetType = targetType,
        targetId = targetId,
        inviteId = targetId.takeIf { targetType == "calendar" },
        invitationOutcome = "pending".takeIf { targetType == "calendar" },
        occurrenceStart = occurrenceStart?.let { Instant.parse(it).toEpochMilli() },
    )
}
