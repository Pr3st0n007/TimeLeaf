package com.timeleaf.ui.notifications

import com.timeleaf.data.repository.Notification
import com.timeleaf.notifications.NotificationType
import com.timeleaf.ui.Screen
import com.timeleaf.ui.widgets.QuickAddWidget
import java.net.URI
import java.net.URLDecoder
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/** Why the Inbox is shown instead of the target a notification points to. */
internal enum class InboxNotice { TARGET_UNAVAILABLE, OTHER_ACCOUNT }

/** A local reminder's item, whose matching inbox entries are read when it is opened. */
internal data class ReminderTarget(val targetType: String, val targetId: String)

/**
 * Everything an entry point knows about where the app should go: the extras of a
 * notification PendingIntent, a widget action, or an external `timeleaf://` URI.
 */
internal data class AppLink(
    val action: String? = null,
    val uri: String? = null,
    val notificationId: String? = null,
    val notificationOwner: String? = null,
    val notificationType: String? = null,
    val targetType: String? = null,
    val targetId: String? = null,
    val inviteId: String? = null,
    val occurrenceStart: String? = null,
    val localReminder: Boolean = false,
    /** Pre-inbox reminder PendingIntents carried only an event id. */
    val legacyEventId: String? = null,
)

internal fun resolvedInvitationOutcome(notification: Notification): String? {
    if (NotificationType.fromWire(notification.type) != NotificationType.CALENDAR_INVITE) return null
    return when (val outcome = notification.invitationOutcome) {
        null -> INVITATION_UNAVAILABLE
        INVITATION_PENDING ->
            INVITATION_UNAVAILABLE.takeIf { notification.targetUnavailable }
        "accepted", "declined", "withdrawn", "deleted_calendar", "unknown" -> outcome
        else -> "unknown"
    }
}

internal sealed interface RouteDecision {
    /** Navigate to [route]. Notification targets open above the Inbox ([viaInbox]). */
    data class Open(
        val route: Screen,
        val viaInbox: Boolean,
        val reminderTarget: ReminderTarget? = null,
    ) : RouteDecision

    /** Show the current user's Inbox, optionally explaining why the target was not opened. */
    data class Inbox(val notice: InboxNotice? = null) : RouteDecision

    /**
     * Route by the stored inbox entry so a system-notification tap and an inbox tap
     * agree; [fallback] applies when the entry is not stored on this device.
     */
    data class Lookup(
        val notificationId: String,
        val ownerUserId: String,
        val refresh: Boolean,
        val fallback: RouteDecision,
    ) : RouteDecision

    data object None : RouteDecision
}

/**
 * The single mapping from entry points (push, local reminders, inbox taps, widgets and
 * external URIs) to navigation routes. Pure: no Android framework or session access.
 */
internal object NotificationRouter {
    private val unavailable = RouteDecision.Inbox(InboxNotice.TARGET_UNAVAILABLE)

    fun resolve(link: AppLink, currentUserId: String?, today: LocalDate): RouteDecision {
        if (link.localReminder) return localReminder(link, currentUserId)
        if (link.notificationId != null) return systemNotification(link, link.notificationId, currentUserId)
        if (link.action == QuickAddWidget.ACTION_QUICK_ADD) {
            return RouteDecision.Open(Screen.CalendarDate(date = today.toString(), create = true), viaInbox = false)
        }
        link.legacyEventId?.takeIf(::isSafeId)?.let {
            return RouteDecision.Open(eventDetail(it, fromNotification = true), viaInbox = true)
        }
        return link.uri?.let(::deepLink) ?: RouteDecision.None
    }

    /** Routes an inbox entry; used for inbox taps and for looked-up system notifications. */
    fun forNotification(notification: Notification, currentUserId: String?): RouteDecision {
        val owner = notification.ownerUserId ?: return unavailable
        if (owner != currentUserId) return RouteDecision.Inbox(InboxNotice.OTHER_ACCOUNT)
        val type = NotificationType.fromWire(notification.type)
        // The entry itself is the message; there is nothing further to open.
        if (type == NotificationType.UNAVAILABLE) return RouteDecision.Inbox()
        if (notification.targetUnavailable) return unavailable
        if (!isUuid(owner) || !isUuid(notification.id)) return unavailable
        val targetId = notification.targetId?.takeIf(::isUuid) ?: return unavailable
        val route: Screen = when (notification.targetType) {
            TARGET_EVENT -> {
                if (notification.eventId != targetId) return unavailable
                val occurrence = notification.occurrenceStart?.let { raw ->
                    runCatching { Instant.ofEpochMilli(raw).toString() }.getOrNull() ?: return unavailable
                }
                Screen.EventDetail(
                    eventId = targetId,
                    notificationId = notification.id,
                    notificationOwner = owner,
                    occurrenceStart = occurrence,
                )
            }
            TARGET_TASK -> Screen.Task(targetId, notificationId = notification.id, notificationOwner = owner)
            TARGET_CALENDAR -> when (type) {
                NotificationType.CALENDAR_INVITE -> {
                    if (notification.invitationOutcome != INVITATION_PENDING) return unavailable
                    val inviteId = notification.inviteId?.takeIf(::isUuid) ?: return unavailable
                    Screen.Calendars(
                        notificationId = notification.id,
                        notificationOwner = owner,
                        notificationInvite = inviteId,
                        notificationCalendar = targetId,
                        // The Inbox is always beneath a notification target.
                        fromInbox = true,
                    )
                }
                NotificationType.EVENT_UPDATE, NotificationType.CALENDAR_MEMBERSHIP ->
                    Screen.CalendarDetail(targetId, notificationId = notification.id, notificationOwner = owner)
                else -> return unavailable
            }
            else -> return unavailable
        }
        return RouteDecision.Open(route, viaInbox = true)
    }

    fun eventDetail(
        eventId: String,
        occurrenceStart: String? = null,
        widgetDate: String? = null,
        fromNotification: Boolean = false,
    ): Screen.EventDetail = Screen.EventDetail(
        eventId = eventId,
        occurrenceStart = occurrenceStart,
        widgetDate = widgetDate,
        fromNotification = fromNotification,
    )

    fun isIsoDate(value: String): Boolean = runCatching {
        value.length == 10 && LocalDate.parse(value) != null
    }.getOrDefault(false)

    private fun localReminder(link: AppLink, currentUserId: String?): RouteDecision {
        // Reminders posted before the owner extra existed cannot be checked.
        if (link.notificationOwner != null && link.notificationOwner != currentUserId) {
            return RouteDecision.Inbox(InboxNotice.OTHER_ACCOUNT)
        }
        val targetType = link.targetType ?: return unavailable
        val targetId = link.targetId?.takeIf(::isSafeId) ?: return unavailable
        val route: Screen = when (targetType) {
            TARGET_EVENT -> eventDetail(
                targetId,
                occurrenceStart = link.occurrenceStart?.takeIf(::isIsoInstant),
                fromNotification = true,
            )
            TARGET_TASK -> Screen.Task(targetId, fromNotification = true)
            else -> return unavailable
        }
        return RouteDecision.Open(route, viaInbox = true, reminderTarget = ReminderTarget(targetType, targetId))
    }

    private fun systemNotification(link: AppLink, notificationId: String, currentUserId: String?): RouteDecision {
        val owner = link.notificationOwner ?: return unavailable
        if (owner != currentUserId) return RouteDecision.Inbox(InboxNotice.OTHER_ACCOUNT)
        // Whether an invitation is still pending is only known from its inbox entry.
        val isInvite = NotificationType.fromWire(link.notificationType) == NotificationType.CALENDAR_INVITE
        val fallback = if (isInvite) unavailable else forIntentExtras(link, notificationId, owner)
        return RouteDecision.Lookup(notificationId, owner, refresh = isInvite, fallback = fallback)
    }

    private fun forIntentExtras(link: AppLink, notificationId: String, owner: String): RouteDecision {
        val occurrence = link.occurrenceStart?.let {
            runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() ?: return unavailable
        }
        return forNotification(
            Notification(
                id = notificationId,
                type = link.notificationType.orEmpty(),
                title = "",
                body = "",
                createdAt = 0L,
                readAt = null,
                eventId = link.targetId.takeIf { link.targetType == TARGET_EVENT },
                calendarId = link.targetId.takeIf { link.targetType == TARGET_CALENDAR },
                ownerUserId = owner,
                targetType = link.targetType,
                targetId = link.targetId,
                inviteId = link.inviteId,
                occurrenceStart = occurrence,
            ),
            owner,
        )
    }

    private fun deepLink(raw: String): RouteDecision {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return RouteDecision.None
        if (uri.scheme != "timeleaf") return RouteDecision.None
        val firstSegment = uri.rawPath.orEmpty().split('/').firstOrNull { it.isNotEmpty() }?.let(::decode)
        val query = uri.rawQuery.orEmpty().split('&').filter { it.isNotEmpty() }.associate {
            decode(it.substringBefore('=')) to decode(it.substringAfter('=', ""))
        }
        val route: Screen = when (uri.host) {
            "tasks" -> Screen.Tasks
            "calendar" -> calendar(query) ?: Screen.Calendar
            "task" -> firstSegment?.takeIf(::isSafeId)?.let { Screen.Task(it) }
            "event" -> firstSegment?.takeIf(::isSafeId)?.let { eventId ->
                if (query["details"] != "true") {
                    Screen.CalendarEvent(eventId)
                } else {
                    eventDetail(
                        eventId,
                        occurrenceStart = query["occurrenceStart"]?.takeIf(::isIsoInstant),
                        widgetDate = query["widgetDate"]?.takeIf(::isIsoDate),
                    )
                }
            }
            else -> null
        } ?: return RouteDecision.None
        return RouteDecision.Open(route, viaInbox = false)
    }

    private fun calendar(query: Map<String, String>): Screen.CalendarDate? {
        val date = query["date"]?.takeIf(::isIsoDate) ?: return null
        fun flag(name: String) = query[name] == "true"
        return Screen.CalendarDate(date, create = flag("create"), openDay = flag("openDay"), monthView = flag("monthView"))
    }

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

    private fun isIsoInstant(value: String): Boolean = runCatching {
        Instant.parse(value) != null
    }.getOrDefault(false)

    /** UUIDs or short slugs, maximum 64 characters. */
    private fun isSafeId(value: String): Boolean =
        value.isNotEmpty() && value.length <= 64 && value.all { c ->
            c.isLetterOrDigit() || c == '-' || c == '_'
        }

    private fun isUuid(value: String): Boolean =
        runCatching { UUID.fromString(value).toString().equals(value, ignoreCase = true) }.getOrDefault(false)

    private const val TARGET_EVENT = "event"
    private const val TARGET_TASK = "task"
    private const val TARGET_CALENDAR = "calendar"
}

private const val INVITATION_PENDING = "pending"
private const val INVITATION_UNAVAILABLE = "unavailable"
