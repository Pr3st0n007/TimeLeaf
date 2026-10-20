package com.timeleaf.util

import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskStatus
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Expand cached masters without storing virtual rows under their shared Room primary key. */
fun taskOccurrenceDates(task: Task, from: LocalDate, to: LocalDate): List<LocalDate> {
    val due = task.dueDate ?: return emptyList()
    val rule = RecurrenceRule.parseOrNull(task.recurrenceRule)
        ?: return listOf(due).filter { it >= from && it <= to }
    val originalStart = task.recurrenceRule?.lineSequence()?.firstOrNull { it.startsWith("DTSTART:") }
        ?.substringAfter(":")?.let { value -> runCatching {
            LocalDateTime.parse(value, DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")).toLocalDate()
        }.getOrNull() } ?: due
    val end = task.recurrenceUntil?.atOffset(ZoneOffset.UTC)?.toLocalDate()?.let { minOf(it, to) } ?: to
    val start = maxOf(due, from)
    if (end < start) return emptyList()
    val exceptions = task.recurrenceExceptions.mapNotNull { parseApiLocalDate(it) }.toSet()
    return rule.expand(originalStart.atStartOfDay().toInstant(ZoneOffset.UTC),
        start.atStartOfDay().toInstant(ZoneOffset.UTC), end.atStartOfDay().toInstant(ZoneOffset.UTC), ZoneOffset.UTC)
        .map { it.atOffset(ZoneOffset.UTC).toLocalDate() }.filter { it !in exceptions }
}

/** Eligibility is calculated before any calendar/person/status/view filtering. */
fun withTaskCompletion(tasks: List<Task>): List<Task> {
    val first = tasks.filter { it.status != TaskStatus.DONE && it.status != TaskStatus.CANCELLED }
        .mapNotNull { task ->
            val due = task.dueDate ?: return@mapNotNull null
            val series = task.recurrenceSeriesId ?: task.parentTaskId ?: task.id
            val date = if (task.recurrenceRule != null) {
                val interval = RecurrenceRule.parseOrNull(task.recurrenceRule)?.interval ?: 1
                val lastException = task.recurrenceExceptions.mapNotNull { parseApiLocalDate(it) }.maxOrNull() ?: due
                taskOccurrenceDates(task, due, maxOf(due, lastException).plusYears(interval.toLong() + 1)).firstOrNull()
            } else parseApiLocalDate(task.occurrenceDueDate) ?: due
            date?.let { Triple(series, task.id, it) }
        }.groupBy { it.first }.mapValues { (_, values) -> values.minWith(compareBy({ it.third }, { it.second })) }
    return tasks.map { task ->
        val series = task.recurrenceSeriesId ?: task.parentTaskId ?: task.id
        val candidate = first[series]
        val position = parseApiLocalDate(task.occurrenceDueDate) ?: task.dueDate
        task.copy(canComplete = candidate?.second == task.id &&
            (task.recurrenceRule != null || candidate.third == position))
    }
}

fun expandTaskOccurrences(tasks: List<Task>, from: LocalDate, to: LocalDate): List<Task> {
    val eligible = withTaskCompletion(tasks)
    return eligible.flatMap { task ->
        if (task.recurrenceRule == null) listOf(task).filter { it.dueDate?.let { d -> d in from..to } == true }
        else {
            val due = task.dueDate ?: return@flatMap emptyList()
            val interval = RecurrenceRule.parseOrNull(task.recurrenceRule)?.interval ?: 1
            val lastException = task.recurrenceExceptions.mapNotNull { parseApiLocalDate(it) }.maxOrNull() ?: due
            val first = taskOccurrenceDates(task, due, maxOf(due, lastException).plusYears(interval.toLong() + 1)).firstOrNull()
            taskOccurrenceDates(task, from, to).map { date ->
                task.copy(dueDate = date, occurrenceDueDate = date.toString(), canComplete = task.canComplete && date == first)
            }
        }
    }
}
