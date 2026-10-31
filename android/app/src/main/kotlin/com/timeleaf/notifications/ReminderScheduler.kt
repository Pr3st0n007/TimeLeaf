package com.timeleaf.notifications

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import com.timeleaf.R
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.db.entity.TaskEntity
import com.timeleaf.util.AppLanguage
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Schedules and cancels exact alarms for per-event reminders.
 *
 * The scheduler is the single source of truth for which `AlarmManager`
 * intents are currently registered:
 *  - [schedule] cancels any previous alarms for the event (across all known
 *    offsets) and re-creates one [PendingIntent] per future offset.
 *  - [cancel] removes the alarms for an event when it is deleted or its
 *    reminders are cleared.
 *  - [rescheduleNext7Days] is invoked from sync and boot to re-arm the
 *    upcoming window after a process restart.
 *
 * Public helpers [computeReminderTimes] and [requestCode] are kept pure so
 * they can be unit-tested without an `AlarmManager` instance.
 */
@Singleton
class ReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val eventDao: EventDao,
    private val taskDao: TaskDao,
) {
    private val alarmManager: AlarmManager =
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private val notificationManager: NotificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    @Volatile private var channelCreated: Boolean = false

    /**
     * Ensures the "reminders" channel exists. Lazy so we only touch the
     * system service on the path that actually surfaces a notification.
     */
    fun ensureChannel() {
        if (channelCreated) return
        val localized = AppLanguage.wrap(context)
        val channel = NotificationChannel(
            CHANNEL_ID,
            localized.getString(R.string.reminder_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = localized.getString(R.string.reminder_channel_description)
            enableVibration(true)
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                null,
            )
            setShowBadge(true)
        }
        notificationManager.createNotificationChannel(channel)
        channelCreated = true
    }

    /**
     * Re-arms all reminders for [event]. Existing alarms for any of the
     * configured offsets (and for the eight legacy presets) are cancelled
     * first to keep state consistent across edits.
     */
    fun schedule(event: EventEntity, now: Instant = Instant.now()) {
        cancelAllKnownOffsets(event.id, event.reminderOffsets + DEFAULT_PRESETS)
        if (event.isDeleted || event.status == "cancelled") return
        val targets = computeReminderTimes(event.startAt, event.reminderOffsets, now)
        for ((offset, triggerAt) in targets) {
            armAlarm(event, offset, triggerAt)
        }
    }

    /** Cancels every alarm registered for the given event id. */
    fun cancel(eventId: String, knownOffsets: List<Int> = DEFAULT_PRESETS) {
        cancelAllKnownOffsets(eventId, knownOffsets)
    }

    /**
     * Re-plans reminders for all non-deleted events whose start time falls
     * inside the next 7 days. Invoked from the boot receiver and after each
     * sync pull so a fresh dataset always has its alarms registered.
     */
    suspend fun rescheduleNext7Days(now: Instant = Instant.now()) {
        ensureChannel()
        val horizon = now.plus(Duration.ofDays(7))
        val upcoming = eventDao.getEventsBetween(now.minus(Duration.ofHours(1)), horizon)
        for (event in upcoming) {
            schedule(event, now)
        }
    }

    /**
     * Schedule reminders for a list of tasks.
     * For each task with due_date and reminder_offsets, schedules AlarmManager alarms.
     */
    fun scheduleTaskReminders(tasks: List<TaskEntity>, now: Instant = Instant.now()) {
        ensureChannel()
        tasks.forEach { task ->
            if (task.reminderOffsets.isNotEmpty() && task.dueDate != null) {
                scheduleTaskRemindersForEntity(task, now)
            }
        }
    }

    /**
     * Re-schedules all task reminders for the next 7 days from now.
     * Called after sync to ensure upcoming task reminders are registered.
     */
    suspend fun rescheduleTaskRemindersNext7Days(now: Instant = Instant.now()) {
        ensureChannel()
        val horizon = now.plus(Duration.ofDays(7))
        val nowZone = now.atZone(ZoneId.of("UTC"))
        val horizonZone = horizon.atZone(ZoneId.of("UTC"))
        val upcomingTasks = taskDao.getTasksByDueDateRange(
            startDate = nowZone.toLocalDate().toString(),
            endDate = horizonZone.toLocalDate().toString()
        )
        for (task in upcomingTasks) {
            scheduleTaskRemindersForEntity(task, now)
        }
    }

    private fun scheduleTaskRemindersForEntity(task: TaskEntity, now: Instant) {
        if (task.isDeleted) return
        
        // Cancel any previously scheduled reminders for this task
        cancelTaskReminders(task.id, task.reminderOffsets)
        
        // Schedule new reminders
        val targets = computeTaskReminderTimes(task.dueDate, task.reminderOffsets, now)
        for ((offset, triggerAt) in targets) {
            armTaskAlarm(task, offset, triggerAt)
        }
    }

    private fun armTaskAlarm(task: TaskEntity, offset: Int, triggerAt: Instant) {
        val pendingIntent = buildTaskPendingIntent(task, offset, triggerAt) ?: return
        val triggerMs = triggerAt.toEpochMilli()
        if (canScheduleExactAlarms()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pendingIntent)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pendingIntent)
        }
    }

    private fun buildTaskPendingIntent(task: TaskEntity, offset: Int, triggerAt: Instant): PendingIntent? {
        val intent = baseTaskIntent(task.id, offset).apply {
            putExtra(EXTRA_TITLE, task.title)
            putExtra(EXTRA_DUE_DATE, task.dueDate)
            putExtra(EXTRA_TRIGGER_AT, triggerAt.toEpochMilli())
        }
        return PendingIntent.getBroadcast(
            context,
            taskRequestCode(task.id, offset),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or pendingIntentImmutableFlag(),
        )
    }

    private fun baseTaskIntent(taskId: String, offset: Int): Intent {
        return Intent(context, ReminderReceiver::class.java).apply {
            data = android.net.Uri.parse("timeleaf://task-reminder/$taskId/$offset")
            putExtra(EXTRA_TASK_ID, taskId)
            putExtra(EXTRA_OFFSET, offset)
            putExtra(EXTRA_IS_TASK, true)
        }
    }

    fun cancelTaskReminders(taskId: String, offsets: List<Int>) {
        val distinct = offsets.toSet()
        for (offset in distinct) {
            val intent = baseTaskIntent(taskId, offset)
            val pi = PendingIntent.getBroadcast(
                context,
                taskRequestCode(taskId, offset),
                intent,
                PendingIntent.FLAG_NO_CREATE or pendingIntentImmutableFlag(),
            )
            if (pi != null) {
                alarmManager.cancel(pi)
                pi.cancel()
            }
        }
    }

    /**
     * Returns whether the OS will allow exact alarms. On Android 12+ users
     * can revoke `SCHEDULE_EXACT_ALARM`; in that case the caller should
     * surface a Settings deep-link from the profile screen.
     */
    fun canScheduleExactAlarms(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else {
            true
        }
    }

    private fun armAlarm(event: EventEntity, offset: Int, triggerAt: Instant) {
        val pendingIntent = buildPendingIntent(event, offset, triggerAt) ?: return
        val triggerMs = triggerAt.toEpochMilli()
        if (canScheduleExactAlarms()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pendingIntent)
        } else {
            // Falls back to an inexact-but-doze-friendly alarm so the user
            // still gets *some* notification when exact alarms are denied.
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pendingIntent)
        }
    }

    private fun cancelAllKnownOffsets(eventId: String, offsets: List<Int>) {
        val distinct = offsets.toSet()
        for (offset in distinct) {
            val intent = baseIntent(eventId, offset)
            val pi = PendingIntent.getBroadcast(
                context,
                requestCode(eventId, offset),
                intent,
                PendingIntent.FLAG_NO_CREATE or pendingIntentImmutableFlag(),
            )
            if (pi != null) {
                alarmManager.cancel(pi)
                pi.cancel()
            }
        }
    }

    private fun buildPendingIntent(
        event: EventEntity,
        offset: Int,
        triggerAt: Instant,
    ): PendingIntent? {
        val intent = baseIntent(event.id, offset).apply {
            putExtra(EXTRA_TITLE, event.title)
            putExtra(EXTRA_STARTS_AT, event.startAt.toEpochMilli())
            putExtra(EXTRA_TRIGGER_AT, triggerAt.toEpochMilli())
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode(event.id, offset),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or pendingIntentImmutableFlag(),
        )
    }

    private fun baseIntent(eventId: String, offset: Int): Intent {
        return Intent(context, ReminderReceiver::class.java).apply {
            // The data URI gives the system a stable identity per
            // (event, offset) so `filterEquals` lines up with the existing
            // PendingIntent for cancellation.
            data = android.net.Uri.parse("timeleaf://reminder/$eventId/$offset")
            putExtra(EXTRA_EVENT_ID, eventId)
            putExtra(EXTRA_OFFSET, offset)
        }
    }

    private fun pendingIntentImmutableFlag(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0

    /** [NotificationManagerCompat] view, exposed for the receiver. */
    internal fun notificationManagerCompat(): NotificationManagerCompat =
        NotificationManagerCompat.from(context)

    companion object {
        const val CHANNEL_ID = "reminders"

        const val EXTRA_EVENT_ID = "event_id"
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_OFFSET = "offset"
        const val EXTRA_TITLE = "title"
        const val EXTRA_STARTS_AT = "starts_at"
        const val EXTRA_DUE_DATE = "due_date"
        const val EXTRA_TRIGGER_AT = "trigger_at"
        const val EXTRA_IS_TASK = "is_task"

        /** Default offsets we always cancel for, to clean up legacy alarms. */
        val DEFAULT_PRESETS: List<Int> = listOf(0, 5, 15, 30, 60, 120, 1440)

        /**
         * Pure helper: returns the future reminder targets for the given
         * offsets relative to [startsAt]. Past targets are dropped. Result
         * is sorted ascending by trigger time so callers can rely on order.
         */
        fun computeReminderTimes(
            startsAt: Instant,
            offsets: List<Int>,
            now: Instant,
        ): List<Pair<Int, Instant>> {
            return offsets
                .asSequence()
                .filter { it >= 0 }
                .distinct()
                .map { offset -> offset to startsAt.minus(Duration.ofMinutes(offset.toLong())) }
                .filter { (_, triggerAt) -> triggerAt.isAfter(now) }
                .sortedBy { it.second }
                .toList()
        }

        /**
         * Compute reminder times for a task based on due date and offsets.
         */
        fun computeTaskReminderTimes(
            dueDateStr: String?,
            offsets: List<Int>,
            now: Instant,
        ): List<Pair<Int, Instant>> {
            if (dueDateStr == null) return emptyList()
            val dueDate = LocalDate.parse(dueDateStr)
                .atStartOfDay(ZoneId.of("UTC"))
                .toInstant()
            return offsets
                .asSequence()
                .filter { it >= 0 }
                .distinct()
                .map { offset -> offset to dueDate.minus(Duration.ofMinutes(offset.toLong())) }
                .filter { (_, triggerAt) -> triggerAt.isAfter(now) }
                .sortedBy { it.second }
                .toList()
        }

        /**
         * Deterministic, stable request code for the (eventId, offset) pair.
         */
        fun requestCode(eventId: String, offset: Int): Int =
            "$eventId|$offset".hashCode()

        /**
         * Deterministic request code for task reminders.
         */
        fun taskRequestCode(taskId: String, offset: Int): Int =
            "task:$taskId|$offset".hashCode()
    }
}
