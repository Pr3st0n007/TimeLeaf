package com.timeleaf.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatPrefsTest {

    @Test
    fun `is24Hour returns true for h24 and false for h12`() {
        assertTrue(FormatPrefs.is24Hour("h24"))
        assertFalse(FormatPrefs.is24Hour("h12"))
    }

    @Test
    fun `is24Hour falls back to default for auto`() {
        assertTrue(FormatPrefs.is24Hour("auto", fallback = true))
        assertFalse(FormatPrefs.is24Hour("auto", fallback = false))
    }

    @Test
    fun `weekdaysInOrder starts on Monday by default`() {
        // ISO: 1=Mon … 7=Sun.
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7), FormatPrefs.weekdaysInOrder(1))
    }

    @Test
    fun `weekdaysInOrder starts on Sunday when weekStart=0`() {
        assertEquals(listOf(7, 1, 2, 3, 4, 5, 6), FormatPrefs.weekdaysInOrder(0))
    }

    @Test
    fun `weekdaysInOrder starts on Saturday when weekStart=6`() {
        assertEquals(listOf(6, 7, 1, 2, 3, 4, 5), FormatPrefs.weekdaysInOrder(6))
    }

    @Test
    fun `columnForDayOfWeek maps the first day to column zero`() {
        assertEquals(0, FormatPrefs.columnForDayOfWeek(isoDayOfWeek = 1, weekStart = 1)) // Mon
        assertEquals(0, FormatPrefs.columnForDayOfWeek(isoDayOfWeek = 7, weekStart = 0)) // Sun
        assertEquals(0, FormatPrefs.columnForDayOfWeek(isoDayOfWeek = 6, weekStart = 6)) // Sat
    }

    @Test
    fun `columnForDayOfWeek wraps around the week`() {
        // Week starts Saturday; Friday is the 7th column (index 6).
        assertEquals(6, FormatPrefs.columnForDayOfWeek(isoDayOfWeek = 5, weekStart = 6))
        // Week starts Monday; Sunday is the 7th column (index 6).
        assertEquals(6, FormatPrefs.columnForDayOfWeek(isoDayOfWeek = 7, weekStart = 1))
    }
}
