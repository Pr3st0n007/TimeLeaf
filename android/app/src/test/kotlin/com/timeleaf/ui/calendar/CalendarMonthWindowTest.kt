package com.timeleaf.ui.calendar

import com.google.common.truth.Truth.assertThat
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
}
