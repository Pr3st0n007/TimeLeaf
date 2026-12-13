package com.timeleaf.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Re-arms reminders after the device finishes booting, the app is
 * upgraded, or the device time or time zone changes. Alarms set via [android.app.AlarmManager] do not survive a
 * reboot, so without this receiver every scheduled reminder would be lost
 * until the user next opens the app.
 *
 * We use [BroadcastReceiver.goAsync] together with a small application-
 * scoped supervisor to re-plan event and task reminders in
 * the background; the system gives broadcast receivers ~10s of wall time,
 * which is comfortable for a bounded DB query plus alarm registration.
 */
@AndroidEntryPoint
class BootRescheduleReceiver : BroadcastReceiver() {

    @Inject lateinit var scheduler: ReminderScheduler

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in HANDLED_ACTIONS) return
        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                scheduler.rescheduleNext7Days()
                scheduler.rescheduleTaskRemindersNext7Days()
            } catch (_: Exception) {
                // Nothing to re-arm, e.g. the database cannot be opened yet.
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private val HANDLED_ACTIONS: Set<String> = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
            // Android 12+: re-arm so reminders switch between exact and inexact alarms.
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
            // All-day and local-time reminders move when the clock or zone changes.
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
        )
    }
}
