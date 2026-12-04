package com.timeleaf.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.timeleaf.data.auth.SessionStore
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Receives the AlarmManager broadcast for a single event or task reminder
 * and hands it to [SystemNotifier], which posts it on the "reminders" channel.
 *
 * The receiver intentionally does no I/O beyond reading the extras the
 * scheduler attached, so it stays well within the 10-second broadcast
 * budget even when the device is in Doze.
 */
@AndroidEntryPoint
class ReminderReceiver : BroadcastReceiver() {

    @Inject lateinit var notifier: SystemNotifier

    override fun onReceive(context: Context, intent: Intent) {
        val isTask = intent.getBooleanExtra(ReminderScheduler.EXTRA_IS_TASK, false)
        val targetId = intent.getStringExtra(
            if (isTask) ReminderScheduler.EXTRA_TASK_ID else ReminderScheduler.EXTRA_EVENT_ID,
        ) ?: return
        val currentUserId = SessionStore.userId(context)
        if (!belongsToCurrentAccount(currentUserId, intent.getStringExtra(ReminderScheduler.EXTRA_OWNER))) {
            return
        }
        notifier.postLocalReminder(
            targetType = if (isTask) SystemNotifier.TARGET_TASK else SystemNotifier.TARGET_EVENT,
            targetId = targetId,
            title = intent.getStringExtra(ReminderScheduler.EXTRA_TITLE),
            startsAtMs = intent.getLongExtra(ReminderScheduler.EXTRA_STARTS_AT, 0L).takeIf { it > 0L },
            triggerAtMs = intent.getLongExtra(ReminderScheduler.EXTRA_TRIGGER_AT, System.currentTimeMillis()),
            occurrenceStart = intent.getStringExtra(ReminderScheduler.EXTRA_OCCURRENCE_START),
            ownerUserId = currentUserId,
        )
    }
}

/**
 * A reminder may only surface for the account that scheduled it. Alarms
 * armed before the owner was recorded are accepted for any signed-in user.
 */
internal fun belongsToCurrentAccount(currentUserId: String?, alarmOwnerId: String?): Boolean =
    currentUserId != null && (alarmOwnerId == null || alarmOwnerId == currentUserId)
