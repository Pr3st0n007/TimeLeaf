package com.timeleaf.ui.calendar

import com.timeleaf.data.preferences.MonthDensity
import org.junit.Assert.assertEquals
import org.junit.Test

class MonthCellLayoutTest {
    @Test
    fun `four events fit below the date in an 84dp week row`() {
        val metrics = MonthDensity.STANDARD.chipMetrics()
        assertEquals(4, monthVisibleCount(4, 54f, metrics.height(1f), metrics.gap, 14f))
    }

    @Test
    fun `single items do not force an unnecessary overflow row`() {
        val spans = listOf(span(0), span(1), span(2))
        val counts = listOf(1, 0, 0, 0, 0, 0, 0)
        assertEquals(3, monthVisibleSpanRows(spans, counts, 51f, 13f, 12f, 14f))
        assertEquals(2, monthVisibleSpanRows(spans, counts, 50f, 13f, 12f, 14f))
    }

    @Test
    fun `events on another day do not reduce spanning capacity`() {
        val spans = listOf(span(0, 3, 7), span(1, 3, 7))
        val counts = listOf(2, 0, 0, 0, 0, 0, 0)
        assertEquals(2, monthVisibleSpanRows(spans, counts, 26f, 13f, 12f, 14f))
        assertEquals(0, monthSpanRowsForDay(spans, 2, 0))
        assertEquals(2, monthSpanRowsForDay(spans, 2, 3))
    }

    @Test
    fun `crowded days reserve overflow without clipping spans`() {
        val spans = (0..3).map { span(it) }
        val counts = listOf(2, 0, 0, 0, 0, 0, 0)
        assertEquals(2, monthVisibleSpanRows(spans, counts, 51f, 13f, 12f, 14f))
        assertEquals(0, monthVisibleSpanRows(spans, counts, 0f, 13f, 12f, 14f))
    }

    private fun span(lane: Int, start: Int = 0, end: Int = 7) =
        CalendarEventSpan(
            item = "event-$lane",
            startDay = start,
            endDayExclusive = end,
            lane = lane,
            continuesBefore = false,
            continuesAfter = false,
        )
}
