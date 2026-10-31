package com.timeleaf.ui.shared

import com.timeleaf.data.preferences.UserFormatPrefs
import com.timeleaf.ui.settings.FormatPrefs
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Central, preference-aware date/time formatters shared by the editors, the
 * calendar surfaces and the detail screens. Backend canonical values:
 *  - dateFormat: "auto" | "iso" | "eu_dot" | "eu_slash" | "us_slash" | "long"
 *  - timeFormat: "auto" | "h24" | "h12"
 */
object DateTimeFormats {
    fun date(preference: String, locale: Locale = Locale.getDefault()): DateTimeFormatter = when (preference) {
        "iso" -> DateTimeFormatter.ofPattern("yyyy-MM-dd", locale)
        "eu_dot" -> DateTimeFormatter.ofPattern("dd.MM.yyyy", locale)
        "eu_slash" -> DateTimeFormatter.ofPattern("dd/MM/yyyy", locale)
        "us_slash" -> DateTimeFormatter.ofPattern("MM/dd/yyyy", locale)
        "long" -> DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)
        else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    }

    /** Like [date] but prefixed with the abbreviated weekday, e.g. "Mo, 03.06.2026". */
    fun dateWithWeekday(preference: String, locale: Locale = Locale.getDefault()): DateTimeFormatter = when (preference) {
        "iso" -> DateTimeFormatter.ofPattern("EEE, yyyy-MM-dd", locale)
        "eu_dot" -> DateTimeFormatter.ofPattern("EEE, dd.MM.yyyy", locale)
        "eu_slash" -> DateTimeFormatter.ofPattern("EEE, dd/MM/yyyy", locale)
        "us_slash" -> DateTimeFormatter.ofPattern("EEE, MM/dd/yyyy", locale)
        "long" -> DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)
        else -> {
            val medium = runCatching {
                java.time.format.DateTimeFormatterBuilder.getLocalizedDateTimePattern(
                    FormatStyle.MEDIUM, null, java.time.chrono.IsoChronology.INSTANCE, locale,
                )
            }.getOrNull() ?: "d MMM yyyy"
            DateTimeFormatter.ofPattern("EEE, $medium", locale)
        }
    }

    fun time(preference: String, locale: Locale = Locale.getDefault()): DateTimeFormatter = when (preference) {
        "h24" -> DateTimeFormatter.ofPattern("HH:mm", locale)
        "h12" -> DateTimeFormatter.ofPattern("h:mm a", locale)
        else -> DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
    }

    /** Whether native time pickers should use a 24-hour clock for the given preference. */
    fun is24Hour(preference: String, locale: Locale = Locale.getDefault()): Boolean =
        FormatPrefs.is24Hour(preference, fallback = localePrefers24Hour(locale))

    fun date(prefs: UserFormatPrefs, locale: Locale = Locale.getDefault()) = date(prefs.dateFormat, locale)
    fun dateWithWeekday(prefs: UserFormatPrefs, locale: Locale = Locale.getDefault()) = dateWithWeekday(prefs.dateFormat, locale)
    fun time(prefs: UserFormatPrefs, locale: Locale = Locale.getDefault()) = time(prefs.timeFormat, locale)
    fun is24Hour(prefs: UserFormatPrefs, locale: Locale = Locale.getDefault()) = is24Hour(prefs.timeFormat, locale)

    private fun localePrefers24Hour(locale: Locale): Boolean {
        val pattern = runCatching {
            java.time.format.DateTimeFormatterBuilder.getLocalizedDateTimePattern(
                null, FormatStyle.SHORT, java.time.chrono.IsoChronology.INSTANCE, locale,
            )
        }.getOrNull() ?: return true
        return !pattern.contains('a') && !pattern.contains('h')
    }
}
