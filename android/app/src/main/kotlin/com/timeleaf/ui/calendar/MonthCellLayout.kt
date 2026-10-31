package com.timeleaf.ui.calendar

import com.timeleaf.data.preferences.MonthDensity

/** All dimensions are dp/sp; callers supply their current font scale. */
internal data class MonthChipMetrics(
    val fontSize: Float,
    val lineHeight: Float,
    val verticalPadding: Float,
    val gap: Float,
) {
    fun height(fontScale: Float) = lineHeight * fontScale + verticalPadding * 2
    fun pitch(fontScale: Float) = height(fontScale) + gap
}

internal fun MonthDensity.chipMetrics() = when (this) {
    MonthDensity.STANDARD -> MonthChipMetrics(11f, 12f, 0f, 1f)
    MonthDensity.COMPACT -> MonthChipMetrics(10f, 11f, 0f, 0.5f)
}

internal fun MonthDensity.widgetSpanMetrics() = when (this) {
    MonthDensity.STANDARD -> MonthChipMetrics(8.5f, 10f, 0.5f, 1f)
    MonthDensity.COMPACT -> MonthChipMetrics(8f, 9f, 0.25f, 0.5f)
}

/** Reserve overflow only when needed; the last chip can use that space if everything fits. */
internal fun monthVisibleCount(
    itemCount: Int,
    availableHeight: Float,
    chipHeight: Float,
    gap: Float,
    overflowHeight: Float,
    hiddenSpans: Int = 0,
): Int = (minOf(itemCount, (availableHeight.coerceAtLeast(0f) / chipHeight).toInt()) downTo 0)
    .firstOrNull { count ->
        val hidden = itemCount - count + hiddenSpans
        count * chipHeight + (count - 1).coerceAtLeast(0) * gap +
            (if (hidden > 0) overflowHeight + if (count > 0) gap else 0f else 0f) <= availableHeight
    } ?: 0

internal fun <Value> monthSpanRowsForDay(
    spans: List<CalendarEventSpan<Value>>,
    visibleRows: Int,
    day: Int,
): Int = spans.filter { it.lane < visibleRows && day in it.startDay until it.endDayExclusive }
    .maxOfOrNull { it.lane + 1 } ?: 0

internal fun <Value> monthVisibleSpanRows(
    spans: List<CalendarEventSpan<Value>>,
    dayItemCounts: List<Int>,
    availableHeight: Float,
    rowHeight: Float,
    chipHeight: Float,
    overflowHeight: Float,
): Int = (minOf(spans.maxOfOrNull { it.lane + 1 } ?: 0,
    (availableHeight.coerceAtLeast(0f) / rowHeight).toInt()) downTo 0)
    .firstOrNull { count ->
        dayItemCounts.indices.all { day ->
            val hiddenSpans = spans.any { it.lane >= count && day in it.startDay until it.endDayExclusive }
            val remainingHeight = availableHeight - monthSpanRowsForDay(spans, count, day) * rowHeight
            val requiredHeight = when {
                hiddenSpans || dayItemCounts[day] > 1 -> overflowHeight
                dayItemCounts[day] == 1 -> chipHeight
                else -> 0f
            }
            remainingHeight >= requiredHeight
        }
    } ?: 0
