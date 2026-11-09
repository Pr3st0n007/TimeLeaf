package com.timeleaf.ui.calendar

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class ColorParsingTest {
    @Test
    fun `eight digit colors use trailing alpha`() {
        val halfRed = parseHexColor("#FF000080", Color.Transparent)
        assertEquals(1f, halfRed.red, 0.001f)
        assertEquals(0f, halfRed.green, 0.001f)
        assertEquals(0f, halfRed.blue, 0.001f)
        assertEquals(128f / 255f, halfRed.alpha, 0.001f)

        val transparentGreen = parseHexColor("#00FF0000", Color.Black)
        assertEquals(0f, transparentGreen.red, 0.001f)
        assertEquals(1f, transparentGreen.green, 0.001f)
        assertEquals(0f, transparentGreen.blue, 0.001f)
        assertEquals(0f, transparentGreen.alpha, 0.001f)
    }

    @Test
    fun `six digit colors remain opaque and malformed values use fallback`() {
        val fallback = Color.Magenta
        val opaqueRed = parseHexColor("#FF0000", fallback)
        assertEquals(1f, opaqueRed.red, 0.001f)
        assertEquals(1f, opaqueRed.alpha, 0.001f)
        assertEquals(fallback, parseHexColor("#12", fallback))
    }

    @Test
    fun `event color wins then calendar color then fallback`() {
        val fallback = Color.Magenta
        assertEquals(Color.Red, resolveEventColor("#FF0000", "#00FF00", fallback))
        assertEquals(Color.Green, resolveEventColor(null, "#00FF00", fallback))
        assertEquals(fallback, resolveEventColor(null, null, fallback))
    }
}