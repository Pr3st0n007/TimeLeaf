package com.timeleaf.util

import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskStatus
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Expand cached masters without storing virtual rows under their shared Room primary key. */
fun taskOccurrenceDates(task: Task, from: LocalDate, to: LocalDate, limit: Int = Int.MAX_VALUE): List<LocalDate> {
    val due = task.dueDate ?: return emptyList()
    if (task.recurrenceRule == null) return listOf(due).filter { it in from..to }
    val rule = runCatching { RecurrenceRule.parseOrNull(task.recurrenceRule) }.getOrNull() ?: return emptyList()
    val originalStart = task.recurrenceRule.lineSequence().firstOrNull { it.startsWith("DTSTART:") }
        ?.substringAfter(":")?.let { value -> runCatching {
            LocalDateTime.parse(value, DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")).toLocalDate()
        }.getOrNull() } ?: due
    val end = listOfNotNull(to, task.recurrenceUntil?.atOffset(ZoneOffset.UTC)?.toLocalDate(),
        rule.until?.atOffset(ZoneOffset.UTC)?.toLocalDate()).minOrNull() ?: to
    val start = maxOf(due, from, originalStart)
    if (end < start) return emptyList()
    val exceptions = task.recurrenceExceptions.mapNotNull { parseApiLocalDate(it) }.toSet()
    val result = mutableListOf<LocalDate>()
    var date = if (rule.count == null) start else originalStart
    var count = 0
    val originalWeek = originalStart.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
    fun monthDayMatches(value: LocalDate): Boolean {
        if (rule.bySetPos != null && rule.byDay.isNotEmpty()) {
            return value == value.withDayOfMonth(1).with(java.time.temporal.TemporalAdjusters.dayOfWeekInMonth(
                rule.bySetPos, rule.byDay.first().javaDay))
        }
        return value.dayOfMonth == (rule.byMonthDay ?: originalStart.dayOfMonth)
    }
    // Date-only task rules are evaluated in UTC; never use today's date or the
    // device timezone as the series anchor. COUNT counts excluded slots too.
    while (date <= end) {
        val matches = when (rule.frequency) {
            RecurrenceRule.Frequency.DAILY ->
                java.time.temporal.ChronoUnit.DAYS.between(originalStart, date) % rule.interval == 0L &&
                    (rule.byDay.isEmpty() || rule.byDay.any { it.javaDay == date.dayOfWeek })
            RecurrenceRule.Frequency.WEEKLY -> {
                val week = date.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
                java.time.temporal.ChronoUnit.WEEKS.between(originalWeek, week) % rule.interval == 0L &&
                    if (rule.byDay.isEmpty()) date.dayOfWeek == originalStart.dayOfWeek
                    else rule.byDay.any { it.javaDay == date.dayOfWeek }
            }
            RecurrenceRule.Frequency.MONTHLY -> java.time.temporal.ChronoUnit.MONTHS.between(
                java.time.YearMonth.from(originalStart), java.time.YearMonth.from(date)) % rule.interval == 0L && monthDayMatches(date)
            RecurrenceRule.Frequency.YEARLY -> (date.year - originalStart.year) % rule.interval == 0 &&
                date.monthValue == (rule.byMonth ?: originalStart.monthValue) && monthDayMatches(date)
        }
        if (matches) {
            count++
            if (rule.count != null && count > rule.count) break
            if (date >= start && date !in exceptions) {
                result.add(date)
                if (result.size >= limit) break
            }
        }
        date = date.plusDays(1)
    }
    return result
}

private fun firstTaskOccurrenceDate(task: Task): LocalDate? {
    val due = task.dueDate ?: return null
    val rule = runCatching { RecurrenceRule.parseOrNull(task.recurrenceRule) }.getOrNull() ?: return null
    val interval = rule.interval.toLong()
    val lastException = task.recurrenceExceptions.mapNotNull { parseApiLocalDate(it) }.maxOrNull() ?: due
    val anchor = maxOf(due, lastException)
    // Gregorian weekday/leap-day patterns repeat every 400 years. A short
    // interval+1 horizon misses February 29, including non-leap centuries.
    // Stop at the first match instead of expanding that whole search window.
    val years = minOf(400L * interval, LocalDate.MAX.year.toLong() - anchor.year)
    return taskOccurrenceDates(task, due, anchor.plusYears(years), limit = 1).firstOrNull()
}

/** Eligibility is calculated before any calendar/person/status/view filtering. */
fun withTaskCompletion(tasks: List<Task>): List<Task> {
    fun orderDate(task: Task, date: LocalDate): LocalDate {
        val anchor = if (task.recurrenceRule != null) task else tasks.firstOrNull { it.id == task.parentTaskId }
        val original = parseApiLocalDate(anchor?.seriesOrderDate)
        return if (original != null && anchor?.dueDate != null)
            date.plusDays(java.time.temporal.ChronoUnit.DAYS.between(anchor.dueDate, original)) else date
    }
    val datesByTask = mutableMapOf<String, LocalDate>()
    val first = tasks.filter { it.status != TaskStatus.DONE && it.status != TaskStatus.CANCELLED }
        .mapNotNull { task ->
            val due = task.dueDate ?: parseApiLocalDate(task.occurrenceDueDate) ?: return@mapNotNull null
            val series = task.recurrenceSeriesId ?: task.parentTaskId ?: task.id
            val date = if (task.recurrenceRule != null) {
                firstTaskOccurrenceDate(task)
            } else parseApiLocalDate(task.occurrenceDueDate) ?: due
            date?.let { datesByTask[task.id] = it; Triple(series, task.id, it) }
        }.groupBy { it.first }.mapValues { (_, values) -> values.minWith(compareBy({ value -> orderDate(tasks.first { it.id == value.second }, value.third) }, { it.second })) }
    val pendingSeries = tasks.filter { it.hasPendingScopedMutation || (it.status == TaskStatus.DONE && it.recurrenceRule != null) ||
        (it.parentTaskId != null && it.recurrenceRule == null && it.occurrenceDueDate == null &&
            it.status != TaskStatus.DONE && it.status != TaskStatus.CANCELLED) }
        .map { it.recurrenceSeriesId ?: it.parentTaskId ?: it.id }.toSet()
    return tasks.map { task ->
        val series = task.recurrenceSeriesId ?: task.parentTaskId ?: task.id
        val candidate = first[series]
        val position = parseApiLocalDate(task.occurrenceDueDate) ?: task.dueDate
        val standalone = task.recurrenceRule == null && task.parentTaskId == null && task.recurrenceSeriesId == null
        val ownFirst = if (task.recurrenceRule != null) datesByTask[task.id] else null
        val shifted = ownFirst != null && task.dueDate != null && ownFirst != task.dueDate
        val anchoredRule = if (shifted && task.recurrenceRule?.contains("DTSTART:") == false)
            "DTSTART:${task.dueDate.format(DateTimeFormatter.BASIC_ISO_DATE)}T000000Z\n" +
                (if (task.recurrenceRule.startsWith("RRULE:")) task.recurrenceRule else "RRULE:${task.recurrenceRule}")
            else task.recurrenceRule
        task.copy(dueDate = ownFirst ?: task.dueDate, recurrenceRule = anchoredRule,
            seriesOrderDate = if (shifted && task.seriesOrderDate != null)
                parseApiLocalDate(task.seriesOrderDate)?.plusDays(java.time.temporal.ChronoUnit.DAYS.between(task.dueDate, ownFirst))?.toString()
                else task.seriesOrderDate,
            canComplete = series !in pendingSeries && (
                if (standalone) task.status != TaskStatus.CANCELLED
                else candidate?.second == task.id && (task.recurrenceRule != null || candidate.third == position)
            ),
            occurrenceDueDate = ownFirst?.toString() ?: task.occurrenceDueDate)
    }
}

/** Same-day tasks are shown oldest-created first; the id keeps equal timestamps stable. */
val taskCreationOrder: Comparator<Task> =
    compareBy<Task> { it.dueDate?.toEpochDay() ?: Long.MIN_VALUE }.thenBy { it.createdAt }.thenBy { it.id }

fun expandTaskOccurrences(tasks: List<Task>, from: LocalDate, to: LocalDate): List<Task> {
    val eligible = withTaskCompletion(tasks)
    return eligible.flatMap { task ->
        if (task.recurrenceRule == null) listOf(task).filter { it.dueDate?.let { d -> d in from..to } == true }
        else {
            if (task.dueDate == null) return@flatMap emptyList()
            val first = firstTaskOccurrenceDate(task)
            taskOccurrenceDates(task, from, to)
                .filter { task.status != TaskStatus.DONE || (first != null && it > first) }
                .map { date ->
                    // A queued completion is not a new persisted master. Keep its
                    // future previews visible offline, but wait for sync before
                    // permitting another completion under the same row/version.
                    task.copy(dueDate = date, occurrenceDueDate = date.toString(),
                        status = if (task.status == TaskStatus.DONE) TaskStatus.OPEN else task.status,
                        canComplete = task.canComplete && date == first)
                }
        }
    }.sortedWith(taskCreationOrder)
}
