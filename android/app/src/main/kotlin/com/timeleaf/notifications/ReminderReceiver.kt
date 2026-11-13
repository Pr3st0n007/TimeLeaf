package com.timeleaf.notifications

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.timeleaf.R
import com.timeleaf.util.AppLanguage
import com.timeleaf.ui.MainActivity
import dagger.hilt.android.AndroidEntryPoint
import java.time.Duration
import java.time.Instant
import javax.inject.Inject

/**
 * Receives the AlarmManager broadcast for a single reminder occurrence and
 * posts the system notification on the "reminders" channel.
 *
 * The receiver intentionally does no I/O beyond reading the extras the
 * scheduler attached, so it stays well within the 10-second broadcast
 * budget even when the device is in Doze.
 */
@AndroidEntryPoint
class ReminderReceiver : BroadcastReceiver() {

    @Inject lateinit var scheduler: ReminderScheduler

    override fun onReceive(rawContext: Context, intent: Intent) {
        val context = AppLanguage.wrap(rawContext)
        val eventId = intent.getStringExtra(ReminderScheduler.EXTRA_EVENT_ID) ?: return
        val offset = intent.getIntExtra(ReminderScheduler.EXTRA_OFFSET, 0)
        val title = intent.getStringExtra(ReminderScheduler.EXTRA_TITLE)
            ?: context.getString(R.string.reminder_default_title)
        val startsAt = intent.getLongExtra(ReminderScheduler.EXTRA_STARTS_AT, 0L)

        scheduler.ensureChannel()

        // On Android 13+ POST_NOTIFICATIONS is a runtime permission. If the
        // user hasn't granted it there's nothing to surface, so we exit
        // silently instead of crashing the receiver.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val body = buildBody(context, offset, startsAt)
        val notification = NotificationCompat.Builder(context, ReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(context, R.color.timetree_green))
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(deepLinkIntent(context, eventId))
            .build()

        scheduler.notificationManagerCompat()
            .notify(ReminderScheduler.requestCode(eventId, offset), notification)
    }

    private fun deepLinkIntent(context: Context, eventId: String): PendingIntent {
        val launch = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(ReminderScheduler.EXTRA_EVENT_ID, eventId)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)
        // Each event gets its own request code so tapping different
        // reminders opens the correct event.
        return PendingIntent.getActivity(context, eventId.hashCode(), launch, flags)
    }

    private fun buildBody(context: Context, offset: Int, startsAtMs: Long): String {
        if (offset <= 0) return context.getString(R.string.reminder_body_now)
        val now = Instant.now()
        val startsAt = Instant.ofEpochMilli(startsAtMs)
        val minutesUntilStart = Duration.between(now, startsAt).toMinutes()
        return when {
            minutesUntilStart <= 0L -> context.getString(R.string.reminder_body_now)
            minutesUntilStart < 60L -> context.getString(
                R.string.reminder_body_in_minutes,
                minutesUntilStart,
            )
            minutesUntilStart < 24 * 60L -> {
                val hours = (minutesUntilStart + 30L) / 60L
                context.getString(R.string.reminder_body_in_hours, hours)
            }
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
}
