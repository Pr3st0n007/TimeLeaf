package com.timeleaf.ui.calendar

import com.timeleaf.domain.model.Event
import java.text.Collator
import java.util.Locale

private fun titleCollator(locale: Locale): Collator =
    Collator.getInstance(locale).apply {
        strength = Collator.SECONDARY
        decomposition = Collator.CANONICAL_DECOMPOSITION
    }

internal fun calendarEventStableId(event: Event): String =
    event.occurrenceStartAt?.let { "${event.id}@$it" } ?: event.id

internal fun calendarEventListComparator(locale: Locale): Comparator<Event> {
    val collator = titleCollator(locale)
    return compareByDescending<Event> { it.pinned }
        .thenBy { it.startAt }
        .thenBy { it.endAt }
        .thenComparator { first, second -> collator.compare(first.title, second.title) }
        .thenBy { calendarEventStableId(it) }
}

internal fun calendarEventTieComparator(locale: Locale): Comparator<Event> {
    val collator = titleCollator(locale)
    return compareByDescending<Event> { it.pinned }
        .thenComparator { first, second -> collator.compare(first.title, second.title) }
        .thenBy { calendarEventStableId(it) }
}

internal fun orderCalendarEvents(events: List<Event>, locale: Locale): List<Event> =
    events.sortedWith(calendarEventListComparator(locale))
