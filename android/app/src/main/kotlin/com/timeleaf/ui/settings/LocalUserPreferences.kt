package com.timeleaf.ui.settings

import androidx.compose.runtime.compositionLocalOf
import com.timeleaf.data.preferences.UserFormatPrefs

/**
 * Composition-wide access to the current user's format preferences. Provided
 * once at the top of the nav graph; consumed by event editors, calendar
 * weekday headers, and date/time formatters.
 */
val LocalUserPreferences = compositionLocalOf { UserFormatPrefs.DEFAULT }

/**
 * Helpers consumed by Composables and pure unit tests alike.
 */
object FormatPrefs {
    fun is24Hour(timeFormat: String, fallback: Boolean = true): Boolean = when (timeFormat) {
        "h24" -> true
        "h12" -> false
        else -> fallback
    }

    /**
     * Returns the column index (0-based) for the first weekday column given a
     * concrete day-of-week (1=Mon … 7=Sun, ISO) and a week-start preference.
     * 0=Sunday, 1=Monday, 6=Saturday.
     */
    fun columnForDayOfWeek(isoDayOfWeek: Int, weekStart: Int): Int {
        val firstIso = when (weekStart) {
            0 -> 7        // Sunday
            6 -> 6        // Saturday
            else -> 1     // Monday
        }
        return ((isoDayOfWeek - firstIso) + 7) % 7
    }

    /**
     * Ordered list of ISO day-of-week numbers (1=Mon … 7=Sun) starting at the
     * preferred week start.
     */
    fun weekdaysInOrder(weekStart: Int): List<Int> {
        val first = when (weekStart) {
            0 -> 7
            6 -> 6
            else -> 1
        }
        return (0 until 7).map { offset -> ((first - 1 + offset) % 7) + 1 }
    }
}
