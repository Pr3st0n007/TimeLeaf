package com.timeleaf.ui.notifications

import android.net.Uri
import com.timeleaf.data.repository.Notification
import java.time.Instant
import java.util.UUID

internal const val INVITATION_PENDING = "pending"

internal fun isCalendarInvitation(notification: Notification): Boolean =
    notification.type == "invite" || notification.type == "calendar_invite"

internal fun resolvedInvitationOutcome(notification: Notification): String? {
    if (!isCalendarInvitation(notification)) return null
    if (notification.targetUnavailable && notification.invitationOutcome == INVITATION_PENDING) {
        return "unavailable"
    }
    return when (notification.invitationOutcome) {
        INVITATION_PENDING -> null
        "accepted", "declined", "withdrawn", "deleted_calendar", "unknown" ->
            notification.invitationOutcome
        else -> "unavailable"
    }
}

internal fun notificationTargetRoute(notification: Notification, currentUserId: String?): String? {
    if (notification.type == "event_unavailable") return null
    if (isCalendarInvitation(notification)) {
        if (notification.targetUnavailable || notification.invitationOutcome != INVITATION_PENDING) return null
    } else if (notification.targetUnavailable) {
        return null
    }
    val ownerUserId = notification.ownerUserId ?: return null
    if (ownerUserId != currentUserId || !isUuid(ownerUserId) || !isUuid(notification.id)) return null
    val targetId = notification.targetId ?: return null
    if (!isUuid(targetId)) return null
    val params = mutableListOf(
        "notificationId=${Uri.encode(notification.id)}",
        "notificationOwner=${Uri.encode(ownerUserId)}",
    )
    return when (notification.targetType) {
        "event" -> {
            if (notification.eventId != targetId) return null
            notification.occurrenceStart?.let { raw ->
                val occurrence = runCatching { Instant.ofEpochMilli(raw).toString() }.getOrNull() ?: return null
                params += "occurrenceStart=${Uri.encode(occurrence)}"
            }
            "event_detail/${Uri.encode(targetId)}?${params.joinToString("&")}"
        }
        "task" -> "task/${Uri.encode(targetId)}?${params.joinToString("&")}"
        "calendar" -> {
            if (notification.type == "invite" || notification.type == "calendar_invite") {
                val inviteId = notification.inviteId?.takeIf(::isUuid) ?: return null
                params += "notificationInvite=${Uri.encode(inviteId)}"
                params += "notificationCalendar=${Uri.encode(targetId)}"
                "settings/calendars?${params.joinToString("&")}"
            } else if (notification.type == "update" || notification.type == "calendar_membership") {
                "calendar_detail/${Uri.encode(targetId)}?${params.joinToString("&")}"
            } else {
                null
            }
        }
        else -> null
    }
}

internal fun notificationIntentRoute(
    notificationId: String?,
    ownerUserId: String?,
    notificationType: String?,
    targetType: String?,
    targetId: String?,
    inviteId: String?,
    occurrenceStart: String?,
    currentUserId: String?,
    targetUnavailable: Boolean = false,
    invitationOutcome: String? = null,
): String? {
    val occurrenceMillis = occurrenceStart?.let {
        runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() ?: return null
    }
    val isInvite = notificationType == "invite" || notificationType == "calendar_invite"
    if (targetType == "calendar" && isInvite && inviteId == null) return null
    return notificationTargetRoute(
        Notification(
            id = notificationId.orEmpty(),
            type = notificationType.orEmpty(),
            title = "",
            body = "",
            createdAt = 0L,
            readAt = null,
            eventId = targetId.takeIf { targetType == "event" },
            calendarId = targetId.takeIf { targetType == "calendar" },
            ownerUserId = ownerUserId,
            targetType = targetType,
            targetId = targetId,
            inviteId = inviteId,
            occurrenceStart = occurrenceMillis,
            targetUnavailable = targetUnavailable,
            invitationOutcome = invitationOutcome,
        ),
        currentUserId,
    )
}

private fun isUuid(value: String): Boolean =
    runCatching { UUID.fromString(value).toString().equals(value, ignoreCase = true) }.getOrDefault(false)
