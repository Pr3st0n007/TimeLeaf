package com.timeleaf.ui.calendar

import com.google.common.truth.Truth.assertThat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Test

class CalendarMonthWindowTest {
    @Test
    fun `prefetch window contains complete grids for adjacent months`() {
        listOf(YearMonth.of(2026, 2), YearMonth.of(2026, 12)).forEach { month ->
            val window = monthPrefetchRange(month)

            listOf(month.minusMonths(1), month, month.plusMonths(1)).forEach { visibleMonth ->
                val grid = monthGridRange(visibleMonth)
                assertThat(window.first).isAtMost(grid.first)
                assertThat(window.second).isAtLeast(grid.second)
            }
        }
    }

    @Test
    fun `swiping to a prepared month only loads its new neighbour and shows no loading state`() {
        var now = 0L
        val tracker = CalendarRefreshTracker { now }
        val may = YearMonth.of(2026, 5)
        val june = may.plusMonths(1)

        assertThat(tracker.isPrepared(may, 0)).isFalse()
        assertThat(tracker.pendingMonths(may, 0))
            .containsExactly(may, may.minusMonths(1), june).inOrder()
        tracker.pendingMonths(may, 0).forEach { tracker.markPrepared(it, 0) }

        assertThat(tracker.isPrepared(june, 0)).isTrue()
        assertThat(tracker.pendingMonths(june, 0)).containsExactly(june.plusMonths(1))
        // Both neighbours of a prepared month are loaded separately, three open months together.
        assertThat(consecutiveMonthRuns(listOf(may.minusMonths(1), june)))
            .containsExactly(listOf(may.minusMonths(1)), listOf(june))
        assertThat(consecutiveMonthRuns(listOf(may, may.minusMonths(1), june)))
            .containsExactly(listOf(may.minusMonths(1), may, june))

        // Old data is reloaded, but the month still counts as prepared while that happens.
        now += 6 * 60 * 1000L
        assertThat(tracker.pendingMonths(june, 0)).hasSize(3)
        assertThat(tracker.isPrepared(june, 0)).isTrue()
    }

    @Test
    fun `a requested refresh reloads every month and the calendar list`() {
        val tracker = CalendarRefreshTracker { 0L }
        val may = YearMonth.of(2026, 5)
        tracker.pendingMonths(may, 0).forEach { tracker.markPrepared(it, 0) }
        assertThat(tracker.needsFullRefresh(0)).isTrue()
        tracker.markFullRefresh(0)
        assertThat(tracker.needsFullRefresh(0)).isFalse()

        assertThat(tracker.needsFullRefresh(1)).isTrue()
        assertThat(tracker.isPrepared(may, 1)).isFalse()
        assertThat(tracker.pendingMonths(may, 1)).hasSize(3)
    }

    @Test
    fun `week prefetch window contains previous current and next weeks`() {
        val monday = LocalDate.of(2026, 10, 19)
        listOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY, DayOfWeek.SATURDAY).forEach { weekStart ->
            val start = monday.with(java.time.temporal.TemporalAdjusters.previousOrSame(weekStart))
            val window = weekPrefetchRange(start)

            assertThat(window.first).isEqualTo(start.minusWeeks(1))
            assertThat(window.second).isEqualTo(start.plusWeeks(2))
        }
    }

    @Test
    fun `swiping to a prepared week only loads its new neighbour`() {
        var now = 0L
        val tracker = CalendarRefreshTracker { now }
        val current = LocalDate.of(2026, 10, 19)
        val next = current.plusWeeks(1)

        assertThat(tracker.isWeekPrepared(current, 0)).isFalse()
        assertThat(tracker.pendingWeeks(current, 0))
            .containsExactly(current, current.minusWeeks(1), next).inOrder()
        tracker.pendingWeeks(current, 0).forEach { tracker.markWeekPrepared(it, 0) }

        assertThat(tracker.isWeekPrepared(next, 0)).isTrue()
        assertThat(tracker.pendingWeeks(next, 0)).containsExactly(next.plusWeeks(1))
        assertThat(consecutiveWeekRuns(listOf(current, current.minusWeeks(1), next)))
            .containsExactly(listOf(current.minusWeeks(1), current, next))

        now += 6 * 60 * 1000L
        assertThat(tracker.pendingWeeks(next, 0)).hasSize(3)
        assertThat(tracker.isWeekPrepared(next, 0)).isTrue()
    }
}
