package com.timeleaf.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.net.toUri
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.db.entity.TaskEntity
import com.timeleaf.domain.model.EffectiveEventReminder
import com.timeleaf.util.RecurrenceRule
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Schedules and cancels exact alarms for per-event and per-task reminders.
 *
 * The scheduler is the single source of truth for which `AlarmManager`
 * intents are currently registered:
 *  - [schedule] cancels any previous alarms for the event (across all known
 *    offsets) and re-creates one [PendingIntent] per future offset.
 *  - [cancel] removes the alarms for an event when it is deleted or its
 *    reminders are cleared.
 *  - [rescheduleNext7Days] and [rescheduleTaskRemindersNext7Days] are invoked
 *    from sync and boot to re-arm the upcoming window after a process restart.
 *  - [cancelAll] removes everything when the account's local data is cleared.
 *
 * Public helpers in the companion are kept pure so they can be unit-tested
 * without an `AlarmManager` instance.
 */
@Singleton
class ReminderScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val eventDao: EventDao,
    private val taskDao: TaskDao,
    private val notifier: SystemNotifier,
) {
    private val alarmManager: AlarmManager =
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    /**
     * Re-arms all reminders for [event]. Existing alarms for any of the
     * configured offsets (and for the legacy presets) are canceled first to
     * keep state consistent across edits. For a recurring series each offset
     * is armed for the next occurrence whose reminder is still ahead.
     *
     * When [armUntil] is set, reminders that trigger later are left for a
     * future re-plan so bulk scheduling stays within the alarm quota.
     */
    fun schedule(event: EventEntity, now: Instant = Instant.now(), armUntil: Instant? = null) {
        val effectiveOffsets = schedulableReminderOffsets(event.effectiveReminder)
        val reminderTime = event.effectiveReminder?.timeOfDay ?: "09:00"
        val zoneId = event.effectiveReminder?.timezone?.let(ZoneId::of) ?: ZoneId.systemDefault()
        cancelAllKnownOffsets(event.id, event.reminderOffsets + effectiveOffsets + DEFAULT_PRESETS)
        if (event.isDeleted || event.status == "cancelled" || event.visibility != "full") return
        val targets = computeEventReminderTargets(
            startsAt = event.startAt,
            recurrenceRule = event.recurrenceRule,
            recurrenceExceptions = event.recurrenceExceptions,
            offsets = effectiveOffsets,
            now = now,
            zoneId = zoneId,
            allDay = event.allDay,
            timeOfDay = reminderTime,
        )
        val owner = SessionStore.userId(context)
        for (target in targets) {
            if (armUntil != null && target.triggerAt.isAfter(armUntil)) continue
            val intent = baseIntent(event.id, target.offset).apply {
                putExtra(EXTRA_TITLE, event.title)
                putExtra(EXTRA_STARTS_AT, target.occurrenceStart.toEpochMilli())
                putExtra(EXTRA_TRIGGER_AT, target.triggerAt.toEpochMilli())
                if (event.recurrenceRule != null) {
                    putExtra(EXTRA_OCCURRENCE_START, target.occurrenceStart.toString())
                }
                owner?.let { putExtra(EXTRA_OWNER, it) }
            }
            arm(requestCode(event.id, target.offset), intent, target.triggerAt)
        }
    }

    /** Cancels every alarm registered for the given event id. */
    fun cancel(eventId: String, knownOffsets: List<Int> = DEFAULT_PRESETS) {
        cancelAllKnownOffsets(eventId, knownOffsets + DEFAULT_PRESETS)
    }

    /**
     * Re-plans event reminders that trigger within the next 7 days. Invoked
     * from the boot receiver and after each sync pull so a fresh dataset
     * always has its alarms registered. Events further ahead are included in
     * the query because long offsets (e.g. one week before) trigger early.
     */
    suspend fun rescheduleNext7Days(now: Instant = Instant.now()) {
        val upcoming = eventDao.getEventsBetween(
            now.minus(Duration.ofHours(1)),
            now.plus(LOOKAHEAD),
            BULK_LIMIT,
        )
        val armUntil = now.plus(ARM_WINDOW)
        for (event in upcoming) {
            schedule(event, now, armUntil)
        }
    }

    /** Schedules reminders for a list of tasks, e.g. after they were pulled. */
    fun scheduleTaskReminders(tasks: List<TaskEntity>, now: Instant = Instant.now()) {
        tasks.forEach { task -> scheduleTask(task, now, armUntil = null) }
    }

    /**
     * Re-plans task reminders that trigger within the next 7 days.
     * Called after sync and boot to ensure upcoming task reminders are registered.
     */
    suspend fun rescheduleTaskRemindersNext7Days(now: Instant = Instant.now()) {
        val utc = ZoneId.of("UTC")
        val upcomingTasks = taskDao.getTasksByDueDateRange(
            startDate = now.atZone(utc).toLocalDate().toString(),
            endDate = now.plus(LOOKAHEAD).atZone(utc).toLocalDate().toString(),
        )
        val armUntil = now.plus(ARM_WINDOW)
        for (task in upcomingTasks) {
            scheduleTask(task, now, armUntil)
        }
    }

    private fun scheduleTask(task: TaskEntity, now: Instant, armUntil: Instant?) {
        cancelTaskReminders(task.id, task.reminderOffsets + DEFAULT_PRESETS)
        if (task.isDeleted || task.status == "done" || task.dueDate == null) return
        val owner = SessionStore.userId(context)
        for ((offset, triggerAt) in computeTaskReminderTimes(task.dueDate, task.reminderOffsets, now)) {
            if (armUntil != null && triggerAt.isAfter(armUntil)) continue
            val intent = baseTaskIntent(task.id, offset).apply {
                putExtra(EXTRA_TITLE, task.title)
                putExtra(EXTRA_DUE_DATE, task.dueDate)
                putExtra(EXTRA_TRIGGER_AT, triggerAt.toEpochMilli())
                owner?.let { putExtra(EXTRA_OWNER, it) }
            }
            arm(taskRequestCode(task.id, offset), intent, triggerAt)
        }
    }

    fun cancelTaskReminders(taskId: String, offsets: List<Int>) {
        for (offset in offsets.toSet()) {
            cancelAlarm(taskRequestCode(taskId, offset), baseTaskIntent(taskId, offset))
        }
    }

    /**
     * Cancels every alarm and removes every posted notification. Must run
     * before the local database is cleared on logout or account switch, so no
     * reminder of the previous account can fire afterwards.
     */
    suspend fun cancelAll() {
        for (event in eventDao.getEventsBetween(Instant.EPOCH, FAR_FUTURE)) {
            cancel(event.id, event.reminderOffsets)
        }
        for (task in taskDao.getActiveTasks()) {
            cancelTaskReminders(task.id, task.reminderOffsets + DEFAULT_PRESETS)
        }
        notifier.reset()
    }

    /**
     * Returns whether the OS will allow exact alarms. On Android 12 users can
     * revoke `SCHEDULE_EXACT_ALARM`; the notification settings screen then
     * offers a Settings deep-link.
     */
    fun canScheduleExactAlarms(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
    }

    private fun arm(requestCode: Int, intent: Intent, triggerAt: Instant) {
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val triggerMs = triggerAt.toEpochMilli()
        if (canScheduleExactAlarms()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pendingIntent)
        } else {
            // Falls back to an inexact-but-doze-friendly alarm so the user
            // still gets *some* notification when exact alarms are denied.
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerMs, pendingIntent)
        }
    }

    private fun cancelAlarm(requestCode: Int, intent: Intent) {
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }

    private fun cancelAllKnownOffsets(eventId: String, offsets: List<Int>) {
        for (offset in offsets.toSet()) {
            cancelAlarm(requestCode(eventId, offset), baseIntent(eventId, offset))
        }
    }

    private fun baseIntent(eventId: String, offset: Int): Intent {
        return Intent(context, ReminderReceiver::class.java).apply {
            // The data URI gives the system a stable identity per
            // (event, offset) so `filterEquals` lines up with the existing
            // PendingIntent for cancellation.
            data = "timeleaf://reminder/$eventId/$offset".toUri()
            putExtra(EXTRA_EVENT_ID, eventId)
            putExtra(EXTRA_OFFSET, offset)
        }
    }

    private fun baseTaskIntent(taskId: String, offset: Int): Intent {
        return Intent(context, ReminderReceiver::class.java).apply {
            data = "timeleaf://task-reminder/$taskId/$offset".toUri()
            putExtra(EXTRA_TASK_ID, taskId)
            putExtra(EXTRA_OFFSET, offset)
            putExtra(EXTRA_IS_TASK, true)
        }
    }

    /** One reminder to arm: [triggerAt] is [offset] minutes before [occurrenceStart]. */
    data class ReminderTarget(val offset: Int, val occurrenceStart: Instant, val triggerAt: Instant)

    companion object {
        const val EXTRA_EVENT_ID = "event_id"
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_OFFSET = "offset"
        const val EXTRA_TITLE = "title"
        const val EXTRA_STARTS_AT = "starts_at"
        const val EXTRA_DUE_DATE = "due_date"
        const val EXTRA_TRIGGER_AT = "trigger_at"
        const val EXTRA_IS_TASK = "is_task"
        const val EXTRA_OWNER = "owner_user_id"
        const val EXTRA_OCCURRENCE_START = "occurrence_start"

        /** Default offsets we always cancel for, to clean up legacy alarms. */
        val DEFAULT_PRESETS: List<Int> = listOf(0, 5, 15, 30, 60, 120, 1440, 10080)

        private val ARM_WINDOW: Duration = Duration.ofDays(7)
        private val LOOKAHEAD: Duration = Duration.ofDays(35)
        private val FAR_FUTURE: Instant = Instant.parse("9999-01-01T00:00:00Z")
        private const val BULK_LIMIT = 500

        /**
         * Pure helper: returns the future reminder targets for the given
         * offsets relative to [startsAt]. Past targets are dropped. Result
         * is sorted ascending by trigger time so callers can rely on order.
         */
        fun computeReminderTimes(
            startsAt: Instant,
            offsets: List<Int>,
            now: Instant,
            zoneId: ZoneId = ZoneId.systemDefault(),
            allDay: Boolean = false,
            timeOfDay: String = "09:00",
        ): List<Pair<Int, Instant>> {
            return offsets
                .asSequence()
                .filter { it >= 0 }
                .distinct()
                .map { offset -> offset to reminderTriggerAt(startsAt, offset, zoneId, allDay, timeOfDay) }
                .filter { (_, triggerAt) -> triggerAt.isAfter(now) }
                .sortedBy { it.second }
                .toList()
        }

        /**
         * Pure helper: like [computeReminderTimes], but for a recurring series
         * (whose [startsAt] is the series DTSTART) every offset targets the
         * next occurrence whose reminder has not passed yet.
         */
        fun computeEventReminderTargets(
            startsAt: Instant,
            recurrenceRule: String?,
            recurrenceExceptions: List<String>,
            offsets: List<Int>,
            now: Instant,
            zoneId: ZoneId = ZoneId.systemDefault(),
            allDay: Boolean = false,
            timeOfDay: String = "09:00",
        ): List<ReminderTarget> {
            val rule = RecurrenceRule.parseOrNull(recurrenceRule)
                ?: return computeReminderTimes(startsAt, offsets, now, zoneId, allDay, timeOfDay)
                    .map { (offset, triggerAt) -> ReminderTarget(offset, startsAt, triggerAt) }
            val exceptions = recurrenceExceptions
                .mapNotNull { value -> runCatching { Instant.parse(value) }.getOrNull() }
                .toSet()
            val occurrences = runCatching { rule.expand(startsAt, now, now.plus(LOOKAHEAD), zoneId) }
                .getOrDefault(emptyList())
                .filterNot { it in exceptions }
                .sorted()
            return offsets
                .asSequence()
                .filter { it >= 0 }
                .distinct()
                .mapNotNull { offset ->
                    occurrences.firstNotNullOfOrNull { occurrence ->
                        val triggerAt = reminderTriggerAt(occurrence, offset, zoneId, allDay, timeOfDay)
                        if (triggerAt.isAfter(now)) ReminderTarget(offset, occurrence, triggerAt) else null
                    }
                }
                .sortedBy { it.triggerAt }
                .toList()
        }

        /**
         * Compute reminder times for a task based on due date and offsets.
         * Matches the backend, which treats a due date as midnight UTC.
         */
        fun computeTaskReminderTimes(
            dueDateStr: String?,
            offsets: List<Int>,
            now: Instant,
        ): List<Pair<Int, Instant>> {
            if (dueDateStr == null) return emptyList()
            val dueDate = runCatching { LocalDate.parse(dueDateStr) }.getOrNull()
                ?.atStartOfDay(ZoneId.of("UTC"))
                ?.toInstant()
                ?: return emptyList()
            return computeReminderTimes(dueDate, offsets, now)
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

        private fun reminderTriggerAt(
            startsAt: Instant,
            offset: Int,
            zoneId: ZoneId,
            allDay: Boolean,
            timeOfDay: String,
        ): Instant {
            if (allDay && offset >= 1440) {
                val daysBefore = offset / 1440
                val date = startsAt.atZone(ZoneOffset.UTC).toLocalDate().minusDays(daysBefore.toLong())
                val time = runCatching { java.time.LocalTime.parse(timeOfDay) }.getOrDefault(java.time.LocalTime.of(9, 0))
                return date.atTime(time).atZone(zoneId).toInstant()
            }
            val start = startsAt.atZone(zoneId)
            return if (offset >= 1440) {
                start.minusDays((offset / 1440).toLong()).toInstant()
            } else {
                startsAt.minus(Duration.ofMinutes(offset.toLong()))
            }
        }
    }
}

internal fun schedulableReminderOffsets(reminder: EffectiveEventReminder?): List<Int> =
    reminder?.takeIf { it.subscriptionEnabled && it.mode == "custom" }?.reminderOffsets.orEmpty()
