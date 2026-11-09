package com.timeleaf.ui.calendar

import androidx.compose.ui.graphics.Color

/**
 * Parses a hex color string like "#RRGGBB" or "#RRGGBBAA" into a Compose [Color].
 * Falls back to [fallback] when the string is null, blank or malformed so the UI
 * never crashes on bad data from the server.
 */
internal fun parseHexColor(hex: String?, fallback: Color): Color {
    if (hex.isNullOrBlank()) return fallback
    val cleaned = hex.trim().removePrefix("#")
    return try {
        val value = cleaned.toLong(16)
        when (cleaned.length) {
            6 -> Color(0xFF000000 or value)
            8 -> Color(((value and 0xFF) shl 24) or (value shr 8))
            else -> fallback
        }
    } catch (_: NumberFormatException) {
        fallback
    }
}

internal fun resolveEventColor(labelColor: String?, calendarColor: String?, fallback: Color): Color =
    parseHexColor(labelColor ?: calendarColor, fallback)
