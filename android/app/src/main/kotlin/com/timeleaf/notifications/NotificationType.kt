package com.timeleaf.notifications

import android.app.NotificationManager
import com.timeleaf.R

/** The system notification channels. Importance follows how urgent a type is for the user. */
enum class NotificationChannelSpec(
    val id: String,
    val nameRes: Int,
    val descriptionRes: Int,
    val importance: Int,
) {
    REMINDERS(
        "reminders",
        R.string.reminder_channel_name,
        R.string.reminder_channel_description,
        NotificationManager.IMPORTANCE_HIGH,
    ),
    INVITATIONS(
        "invitations",
        R.string.notification_channel_invitations,
        R.string.notification_channel_invitations_description,
        NotificationManager.IMPORTANCE_DEFAULT,
    ),
    UPDATES(
        "updates",
        R.string.notification_channel_updates,
        R.string.notification_channel_updates_description,
        NotificationManager.IMPORTANCE_DEFAULT,
    ),
    ACTIVITY(
        "activity",
        R.string.notification_channel_activity,
        R.string.notification_channel_activity_description,
        NotificationManager.IMPORTANCE_LOW,
    ),
}

/**
 * Single taxonomy for every notification, shared by the inbox and the system
 * tray. [wireTypes] are the backend `type` values, including legacy aliases.
 */
enum class NotificationType(
    private val wireTypes: Set<String>,
    val labelRes: Int,
    /** Generic sentence used when no item title is known, and on the lock screen. */
    val summaryRes: Int,
    val channel: NotificationChannelSpec,
) {
    REMINDER(
        setOf("reminder"),
        R.string.notification_type_reminder,
        R.string.notification_summary_reminder,
        NotificationChannelSpec.REMINDERS,
    ),
    CALENDAR_INVITE(
        setOf("calendar_invite", "invite"),
        R.string.notification_type_calendar_invite,
        R.string.notification_summary_calendar_invite,
        NotificationChannelSpec.INVITATIONS,
    ),
    TASK_ASSIGNMENT(
        setOf("task_assignment"),
        R.string.notification_type_task_assignment,
        R.string.notification_summary_task_assignment,
        NotificationChannelSpec.INVITATIONS,
    ),
    NEW_EVENT(
        setOf("new_event"),
        R.string.notification_type_new_event,
        R.string.notification_summary_new_event,
        NotificationChannelSpec.UPDATES,
    ),
    EVENT_UPDATE(
        setOf("event_update", "update"),
        R.string.notification_type_event_update,
        R.string.notification_summary_event_update,
        NotificationChannelSpec.UPDATES,
    ),
    CALENDAR_MEMBERSHIP(
        setOf("calendar_membership"),
        R.string.notification_type_calendar_membership,
        R.string.notification_summary_calendar_membership,
        NotificationChannelSpec.UPDATES,
    ),
    UNAVAILABLE(
        setOf("event_unavailable"),
        R.string.notification_type_unavailable,
        R.string.notification_summary_unavailable,
        NotificationChannelSpec.UPDATES,
    ),
    EVENT_ACTIVITY(
        setOf("event_activity", "comment", "reaction"),
        R.string.notification_type_event_activity,
        R.string.notification_summary_event_activity,
        NotificationChannelSpec.ACTIVITY,
    ),
    OTHER(
        emptySet(),
        R.string.reminder_notifications,
        R.string.notification_summary_other,
        NotificationChannelSpec.UPDATES,
    );

    companion object {
        fun fromWire(type: String?): NotificationType =
            entries.firstOrNull { type != null && type in it.wireTypes } ?: OTHER
    }
}
