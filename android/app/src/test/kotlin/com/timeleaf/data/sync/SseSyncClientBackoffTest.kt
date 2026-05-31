package com.timeleaf.data.sync

import org.junit.Assert.assertEquals
import org.junit.Test

class SseSyncClientBackoffTest {
    @Test
    fun `attempt 0 yields no delay`() {
        assertEquals(0L, computeBackoffMs(0))
    }

    @Test
    fun `default sequence doubles up to the 30s cap`() {
        // base 1 s, cap 30 s.
        val sequence = (1..8).map { computeBackoffMs(it) }
        assertEquals(
            listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L, 30_000L),
            sequence,
        )
    }

    @Test
    fun `respects custom base and cap`() {
        val sequence = (1..6).map { computeBackoffMs(it, baseMs = 500L, capMs = 5_000L) }
        assertEquals(listOf(500L, 1_000L, 2_000L, 4_000L, 5_000L, 5_000L), sequence)
    }

    @Test
    fun `extreme attempt counts saturate at cap without overflow`() {
        assertEquals(30_000L, computeBackoffMs(100))
        assertEquals(30_000L, computeBackoffMs(Int.MAX_VALUE))
    }
}
