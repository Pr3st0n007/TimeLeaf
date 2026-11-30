package com.timeleaf.ui.notifications

import com.timeleaf.data.repository.Notification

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
