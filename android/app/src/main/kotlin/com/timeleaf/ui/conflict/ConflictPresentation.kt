package com.timeleaf.ui.conflict

import android.content.Context
import com.timeleaf.R
import com.timeleaf.data.preferences.UserFormatPrefs
import com.timeleaf.ui.shared.DateTimeFormats
import com.timeleaf.util.RecurrenceRule
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

enum class ConflictEntityType {
    EVENT,
    TASK,
}

data class ConflictFieldPresentation(
    val label: String,
    val yourValue: String,
    val serverValue: String,
)

data class ConflictPresentation(
    val explanation: String?,
    val fields: List<ConflictFieldPresentation>,
)

internal fun buildConflictPresentation(
    context: Context,
    entityType: ConflictEntityType,
    yourChanges: Map<String, Any?>,
    serverState: Map<String, Any?>,
    calendarNames: Map<String, String>,
    preferences: UserFormatPrefs,
    locale: Locale,
    zone: ZoneId = preferences.displayZone(),
): ConflictPresentation {
    val localDeleted = isDeleted(yourChanges)
    val serverDeleted = isDeleted(serverState)
    val deletionExplanation = when {
        localDeleted && !serverDeleted -> context.getString(
            if (entityType == ConflictEntityType.EVENT) {
                R.string.conflict_event_deleted_locally
            } else {
                R.string.conflict_task_deleted_locally
            },
        )
        serverDeleted && !localDeleted -> context.getString(
            if (entityType == ConflictEntityType.EVENT) {
                R.string.conflict_event_deleted
            } else {
                R.string.conflict_task_deleted
            },
        )
        else -> null
    }
    if (deletionExplanation != null) {
        return ConflictPresentation(deletionExplanation, emptyList())
    }

    val fields = mutableListOf<ConflictFieldPresentation>()
    for (spec in specsFor(entityType)) {
        if (spec.key !in yourChanges || spec.key !in serverState) continue
        val local = yourChanges[spec.key]
        val server = serverState[spec.key]
        if (equivalent(local, server)) continue
        fields += ConflictFieldPresentation(
            label = context.getString(spec.label),
            yourValue = formatValue(context, entityType, spec.key, local, calendarNames, preferences, locale, zone),
            serverValue = formatValue(context, entityType, spec.key, server, calendarNames, preferences, locale, zone),
        )
    }
    return ConflictPresentation(null, fields)
}

private data class FieldSpec(
    val key: String,
    val label: Int,
)

private fun specsFor(entityType: ConflictEntityType): List<FieldSpec> {
    val title = if (entityType == ConflictEntityType.EVENT) R.string.event_title else R.string.tasks_field_title
    val description = if (entityType == ConflictEntityType.EVENT) R.string.event_description else R.string.tasks_field_description
    val calendar = if (entityType == ConflictEntityType.EVENT) R.string.event_calendar else R.string.tasks_field_calendar
    val repeat = R.string.tasks_field_repeat
    val common = listOf(
        FieldSpec("title", title),
        FieldSpec("description", description),
        FieldSpec("calendar_id", calendar),
    )
    val specific = when (entityType) {
        ConflictEntityType.EVENT -> listOf(
            FieldSpec("start_at", R.string.event_start),
            FieldSpec("end_at", R.string.event_end),
            FieldSpec("all_day", R.string.event_all_day),
            FieldSpec("location", R.string.event_location),
            FieldSpec("url", R.string.event_url),
            FieldSpec("status", R.string.tasks_field_status),
            FieldSpec("recurrence_rule", repeat),
            FieldSpec("recurrence_until", R.string.conflict_field_repeat_until),
            FieldSpec("reminder_offsets", R.string.event_reminders),
        )
        ConflictEntityType.TASK -> listOf(
            FieldSpec("due_date", R.string.tasks_field_due_date),
            FieldSpec("priority", R.string.tasks_field_priority),
            FieldSpec("status", R.string.tasks_field_status),
            FieldSpec("recurrence_rule", repeat),
            FieldSpec("recurrence_until", R.string.conflict_field_repeat_until),
            FieldSpec("reminder_offsets", R.string.event_reminders),
        )
    }
    return common + specific
}

private fun isDeleted(state: Map<String, Any?>): Boolean {
    if (state["delete"] == true || state["deleted"] == true || state["is_deleted"] == true) return true
    return state["deleted_at"] != null
}

private fun equivalent(left: Any?, right: Any?): Boolean {
    if (left == null || right == null) return left == right
    if (left is Number && right is Number) return left.toDouble() == right.toDouble()
    if (left is List<*> && right is List<*>) return left == right
    val leftInstant = (left as? Instant) ?: parseInstant(left.toString())
    val rightInstant = (right as? Instant) ?: parseInstant(right.toString())
    if (leftInstant != null && rightInstant != null) return leftInstant == rightInstant
    return left.toString() == right.toString()
}

private fun formatValue(
    context: Context,
    entityType: ConflictEntityType,
    key: String,
    value: Any?,
    calendarNames: Map<String, String>,
    preferences: UserFormatPrefs,
    locale: Locale,
    zone: ZoneId,
): String {
    if (value == null || value is String && value.isBlank()) {
        return context.getString(R.string.conflict_value_not_set)
    }
    return when (key) {
        "calendar_id" -> calendarNames[value.toString()]
            ?: context.getString(R.string.conflict_value_calendar_unavailable)
        "start_at", "end_at", "recurrence_until" -> formatInstant(
            value,
            preferences,
            locale,
            zone,
            context.getString(R.string.conflict_value_unavailable),
        )
        "due_date" -> formatDate(
            value,
            preferences,
            locale,
            zone,
            context.getString(R.string.conflict_value_unavailable),
        )
        "all_day" -> context.getString(
            if (value == true) R.string.conflict_value_yes else R.string.conflict_value_no,
        )
        "priority" -> context.getString(
            when (value.toString()) {
                "low" -> R.string.tasks_priority_low
                "medium" -> R.string.tasks_priority_medium
                "high" -> R.string.tasks_priority_high
                "urgent" -> R.string.tasks_priority_urgent
                else -> R.string.conflict_value_unavailable
            },
        )
        "status" -> formatStatus(context, entityType, value.toString())
        "recurrence_rule" -> formatRecurrence(context, value.toString(), locale)
        "reminder_offsets" -> formatReminders(context, value)
        else -> value.toString()
    }
}

private fun formatInstant(
    value: Any?,
    preferences: UserFormatPrefs,
    locale: Locale,
    zone: ZoneId,
    fallback: String,
): String {
    val instant = value as? Instant ?: parseInstant(value.toString()) ?: return fallback
    val zoned = instant.atZone(zone)
    val date = zoned.toLocalDate().format(DateTimeFormats.date(preferences, locale))
    val time = zoned.toLocalTime().format(DateTimeFormats.time(preferences, locale))
    return "$date, $time"
}

private fun formatDate(
    value: Any?,
    preferences: UserFormatPrefs,
    locale: Locale,
    zone: ZoneId,
    fallback: String,
): String {
    val text = value.toString()
    val date = runCatching { LocalDate.parse(text) }.getOrNull()
        ?: parseInstant(text)?.atZone(zone)?.toLocalDate()
        ?: return fallback
    return date.format(DateTimeFormats.date(preferences, locale))
}

private fun formatStatus(
    context: Context,
    entityType: ConflictEntityType,
    status: String,
): String = context.getString(
    when (status) {
        "open" -> R.string.conflict_value_status_open
        "in_progress" -> R.string.tasks_filter_in_progress
        "done" -> R.string.tasks_filter_done
        "cancelled" -> R.string.tasks_filter_cancelled
        "confirmed" -> if (entityType == ConflictEntityType.EVENT) {
            R.string.reminder_confirmed
        } else {
            R.string.conflict_value_unavailable
        }
        "tentative" -> if (entityType == ConflictEntityType.EVENT) {
            R.string.event_status_tentative
        } else {
            R.string.conflict_value_unavailable
        }
        else -> R.string.conflict_value_unavailable
    },
)

private fun formatRecurrence(context: Context, value: String, locale: Locale): String {
    val rule = RecurrenceRule.parseOrNull(value) ?: return context.getString(R.string.conflict_value_repeats_custom)
    val resource = when (rule.frequency) {
        RecurrenceRule.Frequency.DAILY -> R.string.event_recurrence_daily
        RecurrenceRule.Frequency.WEEKLY -> R.string.event_recurrence_weekly
        RecurrenceRule.Frequency.MONTHLY -> R.string.event_recurrence_monthly
        RecurrenceRule.Frequency.YEARLY -> R.string.event_recurrence_yearly
    }
    val base = context.getString(resource)
    return if (rule.interval == 1) {
        base
    } else {
        context.getString(R.string.conflict_value_repeats_every, rule.interval, base.lowercase(locale))
    }
}

private fun formatReminders(context: Context, value: Any?): String {
    val offsets = (value as? List<*>)
        ?.mapNotNull { (it as? Number)?.toInt() }
        .orEmpty()
    if (offsets.isEmpty()) return context.getString(R.string.reminder_off)
    return offsets.joinToString { offset ->
        when {
            offset == 0 -> context.getString(R.string.event_reminder_at_start)
            offset % (7 * 24 * 60) == 0 -> {
                val count = offset / (7 * 24 * 60)
                context.resources.getQuantityString(R.plurals.event_reminder_weeks_before, count, count)
            }
            offset % (24 * 60) == 0 -> {
                val count = offset / (24 * 60)
                context.resources.getQuantityString(R.plurals.event_reminder_days_before_plural, count, count)
            }
            offset % 60 == 0 -> {
                val count = offset / 60
                context.resources.getQuantityString(R.plurals.event_reminder_hours_before_plural, count, count)
            }
            else -> context.getString(R.string.event_reminder_minutes_before, offset)
        }
    }
}

private fun parseInstant(value: String): Instant? =
    runCatching { Instant.parse(value) }.getOrNull()
