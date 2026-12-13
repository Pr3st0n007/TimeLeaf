package com.timeleaf.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.timeleaf.R
import com.timeleaf.data.repository.Notification
import com.timeleaf.ui.MainActivity
import com.timeleaf.util.AppLanguage
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The only place that posts or removes system notifications.
 *
 * Every notification is rendered from the shared [NotificationType] taxonomy,
 * so a local reminder alarm, a push and an inbox row describe the same thing
 * with the same words. The inbox stays the source of truth for read state:
 * [cancel] and [cancelAll] are called whenever entries are read there.
 */
@Singleton
class SystemNotifier @Inject constructor(
    @ApplicationContext private val appContext: Context,
) {
    private val dedupePrefs: SharedPreferences =
        appContext.getSharedPreferences(DEDUPE_PREFS, Context.MODE_PRIVATE)

    /** Creates or refreshes all channels; names follow the current app language. */
    fun ensureChannels() {
        val system = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val localized = AppLanguage.wrap(appContext)
        for (spec in NotificationChannelSpec.entries) {
            val channel = NotificationChannel(
                spec.id,
                localized.getString(spec.nameRes),
                spec.importance,
            ).apply {
                description = localized.getString(spec.descriptionRes)
                setShowBadge(true)
            }
            system.createNotificationChannel(channel)
        }
        system.deleteNotificationChannel(LEGACY_PUSH_CHANNEL_ID)
    }

    /** Shows the system notification for an inbox entry. Returns false when it could not be shown. */
    fun post(notification: Notification, nowMs: Long = System.currentTimeMillis()): Boolean {
        val context = AppLanguage.wrap(appContext)
        val type = NotificationType.fromWire(notification.type)
        val content = notificationText(context, notification, nowMs)
        return show(
            context = context,
            tag = tagFor(notification),
            type = type,
            title = content.title,
            text = content.text,
            contentIntent = inboxIntent(notification),
        )
    }

    /**
     * Shows a reminder fired by a local alarm. Returns false when the same
     * reminder was already shown, for example by the matching push.
     */
    fun postLocalReminder(
        targetType: String,
        targetId: String,
        title: String?,
        startsAtMs: Long?,
        triggerAtMs: Long,
        occurrenceStart: String? = null,
        ownerUserId: String? = null,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        if (!claimReminder(targetType, targetId, triggerAtMs, nowMs)) return false
        val context = AppLanguage.wrap(appContext)
        val fallbackTitle = context.getString(
            if (targetType == TARGET_TASK) R.string.reminder_default_task_title
            else R.string.reminder_default_title,
        )
        val shown = show(
            context = context,
            tag = reminderTag(targetType, targetId),
            type = NotificationType.REMINDER,
            title = title?.trim().orEmpty().ifEmpty { fallbackTitle },
            text = reminderText(context, targetType, startsAtMs, nowMs),
            contentIntent = localReminderIntent(targetType, targetId, occurrenceStart, ownerUserId),
        )
        if (!shown) releaseReminder(targetType, targetId, triggerAtMs)
        return true
    }

    /**
     * Records that the reminder identified by its target and scheduled trigger
     * time is being shown. Returns false when it was shown before, so a local
     * alarm and the server push for the same reminder surface only once.
     */
    fun claimReminder(
        targetType: String,
        targetId: String,
        triggerAtMs: Long,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        val key = reminderKey(targetType, targetId, triggerAtMs)
        return synchronized(dedupePrefs) {
            if (dedupePrefs.contains(key)) {
                false
            } else {
                val expired = dedupePrefs.all
                    .filterValues { value -> ((value as? Long) ?: 0L) < nowMs - DEDUPE_RETENTION_MS }
                    .keys
                dedupePrefs.edit(commit = true) {
                    expired.forEach { remove(it) }
                    putLong(key, nowMs)
                }
                true
            }
        }
    }

    /**
     * Gives up a claim whose notification could not be shown (notifications blocked),
     * so a later delivery of the same reminder is not suppressed.
     */
    fun releaseReminder(targetType: String, targetId: String, triggerAtMs: Long) {
        val key = reminderKey(targetType, targetId, triggerAtMs)
        synchronized(dedupePrefs) { dedupePrefs.edit(commit = true) { remove(key) } }
    }

    private fun reminderKey(targetType: String, targetId: String, triggerAtMs: Long): String =
        "$targetType|$targetId|${triggerAtMs / 60_000L}"

    /** Removes the system notification that belongs to an inbox entry. */
    fun cancel(notification: Notification) {
        NotificationManagerCompat.from(appContext).cancel(tagFor(notification), NOTIFICATION_ID)
    }

    fun cancelAll() {
        NotificationManagerCompat.from(appContext).cancelAll()
    }

    /** Clears everything tied to the signed-in account. */
    fun reset() {
        cancelAll()
        synchronized(dedupePrefs) { dedupePrefs.edit(commit = true) { clear() } }
    }

    private fun show(
        context: Context,
        tag: String,
        type: NotificationType,
        title: String,
        text: String,
        contentIntent: PendingIntent,
    ): Boolean {
        ensureChannels()
        val permissionGranted =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        if (!canPostSystemNotification(Build.VERSION.SDK_INT, permissionGranted)) return false

        // The lock screen only reveals the kind of notification, never item titles.
        val publicVersion = baseBuilder(context, type)
            .setContentTitle(context.getString(type.labelRes))
            .setContentText(context.getString(type.summaryRes))
            .build()
        val notification = baseBuilder(context, type)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setAutoCancel(true)
            // A redelivered push must not alert twice; a later reminder for the same item must.
            .setOnlyAlertOnce(type != NotificationType.REMINDER)
            .setContentIntent(contentIntent)
            .build()
        NotificationManagerCompat.from(context).notify(tag, NOTIFICATION_ID, notification)
        return true
    }

    private fun baseBuilder(context: Context, type: NotificationType): NotificationCompat.Builder =
        NotificationCompat.Builder(context, type.channel.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.timetree_green))
            .setCategory(
                when (type.channel) {
                    NotificationChannelSpec.REMINDERS -> NotificationCompat.CATEGORY_REMINDER
                    NotificationChannelSpec.ACTIVITY -> NotificationCompat.CATEGORY_SOCIAL
                    else -> NotificationCompat.CATEGORY_EVENT
                },
            )

    private fun inboxIntent(notification: Notification): PendingIntent {
        val launch = Intent(appContext, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(MainActivity.EXTRA_NOTIFICATION_ID, notification.id)
            putExtra(MainActivity.EXTRA_NOTIFICATION_TYPE, notification.type)
            notification.eventId?.let { putExtra(MainActivity.EXTRA_EVENT_ID, it) }
            notification.targetType?.let { putExtra(MainActivity.EXTRA_TARGET_TYPE, it) }
            notification.targetId?.let { putExtra(MainActivity.EXTRA_TARGET_ID, it) }
            notification.inviteId?.let { putExtra(MainActivity.EXTRA_INVITE_ID, it) }
            notification.ownerUserId?.let { putExtra(MainActivity.EXTRA_NOTIFICATION_OWNER, it) }
            notification.occurrenceStart
                ?.takeIf { notification.targetType == TARGET_EVENT }
                ?.let { putExtra(MainActivity.EXTRA_OCCURRENCE_START, Instant.ofEpochMilli(it).toString()) }
        }
        return PendingIntent.getActivity(
            appContext,
            tagFor(notification).hashCode(),
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun localReminderIntent(
        targetType: String,
        targetId: String,
        occurrenceStart: String?,
        ownerUserId: String?,
    ): PendingIntent {
        val launch = Intent(appContext, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(MainActivity.EXTRA_LOCAL_REMINDER, true)
            putExtra(MainActivity.EXTRA_TARGET_TYPE, targetType)
            putExtra(MainActivity.EXTRA_TARGET_ID, targetId)
            occurrenceStart?.let { putExtra(MainActivity.EXTRA_OCCURRENCE_START, it) }
            ownerUserId?.let { putExtra(MainActivity.EXTRA_NOTIFICATION_OWNER, it) }
        }
        return PendingIntent.getActivity(
            appContext,
            reminderTag(targetType, targetId).hashCode(),
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        const val TARGET_EVENT = "event"
        const val TARGET_TASK = "task"

        private const val NOTIFICATION_ID = 1
        private const val LEGACY_PUSH_CHANNEL_ID = "push"
        private const val DEDUPE_PREFS = "notification_dedupe"
        private const val DEDUPE_RETENTION_MS = 8L * 24 * 60 * 60 * 1000

        /** One system notification per reminded item, shared by local alarms and pushes. */
        fun reminderTag(targetType: String, targetId: String): String = "reminder:$targetType:$targetId"

        fun tagFor(notification: Notification): String {
            val targetType = notification.targetType
            val targetId = notification.targetId
            val isItemReminder = NotificationType.fromWire(notification.type) == NotificationType.REMINDER &&
                (targetType == TARGET_EVENT || targetType == TARGET_TASK) && targetId != null
            return if (isItemReminder) reminderTag(targetType.orEmpty(), targetId.orEmpty()) else "inbox:${notification.id}"
        }
    }
}

internal data class NotificationText(val title: String, val text: String)

/**
 * Shared title/body builder. Reminders lead with the item, everything else
 * leads with what happened and names the item when it is known.
 */
internal fun notificationText(context: Context, notification: Notification, nowMs: Long): NotificationText {
    val type = NotificationType.fromWire(notification.type)
    val label = context.getString(type.labelRes)
    val itemTitle = notification.title.trim()
    return if (type == NotificationType.REMINDER) {
        NotificationText(
            title = itemTitle.ifEmpty { label },
            text = reminderText(context, notification.targetType, notification.occurrenceStart, nowMs),
        )
    } else {
        NotificationText(
            title = label,
            text = itemTitle.ifEmpty { context.getString(type.summaryRes) },
        )
    }
}

internal fun reminderText(context: Context, targetType: String?, startsAtMs: Long?, nowMs: Long): String {
    if (targetType == SystemNotifier.TARGET_TASK) return context.getString(R.string.notification_body_task_reminder)
    if (startsAtMs == null || startsAtMs <= 0L) return context.getString(R.string.notification_summary_reminder)
    val minutesUntilStart = Math.floorDiv(startsAtMs - nowMs + 30_000L, 60_000L)
    return when {
        minutesUntilStart < -5L -> context.getString(R.string.notification_summary_reminder)
        minutesUntilStart <= 0L -> context.getString(R.string.reminder_body_now)
        minutesUntilStart < 60L -> context.getString(R.string.reminder_body_in_minutes, minutesUntilStart)
        minutesUntilStart < 24 * 60L ->
            context.getString(R.string.reminder_body_in_hours, (minutesUntilStart + 30L) / 60L)
        minutesUntilStart < 48 * 60L -> context.getString(R.string.reminder_body_tomorrow)
        else -> {
            val days = (minutesUntilStart + 12 * 60L) / (24 * 60L)
            context.resources.getQuantityString(
                R.plurals.reminder_body_in_days,
                days.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                days,
            )
        }
    }
}

internal fun canPostSystemNotification(sdkInt: Int, permissionGranted: Boolean): Boolean =
    sdkInt < Build.VERSION_CODES.TIRAMISU || permissionGranted
