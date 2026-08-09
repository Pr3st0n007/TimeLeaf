package com.timeleaf.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class TimeUtilsTest {
    private val utc: ZoneId = ZoneId.of("UTC")

    @Test
    fun `between hours rounds up to next full hour`() {
        val now = Instant.parse("2026-05-29T10:23:47.500Z")
        assertEquals(Instant.parse("2026-05-29T11:00:00Z"), computeNextFullHour(now, utc))
    }

    @Test
    fun `exactly on hour boundary returns next full hour`() {
        val now = Instant.parse("2026-05-29T10:00:00Z")
        assertEquals(Instant.parse("2026-05-29T11:00:00Z"), computeNextFullHour(now, utc))
    }

    @Test
    fun `seconds and nanos are stripped`() {
        val now = Instant.parse("2026-05-29T10:00:30.250Z")
        assertEquals(Instant.parse("2026-05-29T11:00:00Z"), computeNextFullHour(now, utc))
    }

    @Test
    fun `wraps to next day around midnight`() {
        val now = Instant.parse("2026-05-29T23:42:00Z")
        assertEquals(Instant.parse("2026-05-30T00:00:00Z"), computeNextFullHour(now, utc))
    }

    @Test
    fun `respects zone for boundary calculation`() {
        // 2026-05-29T22:15:00Z is 2026-05-30T00:15 in Europe/Berlin (DST: +02:00).
        // Next full hour in Berlin = 01:00 local = 23:00 UTC.
        val berlin = ZoneId.of("Europe/Berlin")
        val now = Instant.parse("2026-05-29T22:15:00Z")
        assertEquals(Instant.parse("2026-05-29T23:00:00Z"), computeNextFullHour(now, berlin))
    }

    @Test
    fun `API local date accepts date-only value`() {
        assertEquals("2026-08-16", normalizeApiLocalDate("2026-08-16"))
    }

    @Test
    fun `API local date accepts timestamp value`() {
        assertEquals("2026-08-16", normalizeApiLocalDate("2026-08-16T00:00:00.000Z"))
    }

    @Test
    fun `API local date rejects malformed value`() {
        assertNull(normalizeApiLocalDate("not-a-date"))
    }
}
