package com.timeleaf.util

import com.timeleaf.util.RecurrenceRule.Frequency
import com.timeleaf.util.RecurrenceRule.Weekday
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class RecurrenceRuleTest {

    @Test
    fun `daily rule serializes without optional parts`() {
        val rule = RecurrenceRule(Frequency.DAILY)
        assertEquals("FREQ=DAILY", rule.toRRuleString())
    }

    @Test
    fun `daily with interval emits INTERVAL`() {
        val rule = RecurrenceRule(Frequency.DAILY, interval = 3)
        assertEquals("FREQ=DAILY;INTERVAL=3", rule.toRRuleString())
    }

    @Test
    fun `weekly with byday preserves token order`() {
        val rule = RecurrenceRule(
            Frequency.WEEKLY,
            byDay = listOf(Weekday.MO, Weekday.WE, Weekday.FR),
        )
        assertEquals("FREQ=WEEKLY;BYDAY=MO,WE,FR", rule.toRRuleString())
    }

    @Test
    fun `weekly bi-weekly mon-wed for 8 occurrences`() {
        val rule = RecurrenceRule(
            Frequency.WEEKLY,
            interval = 2,
            byDay = listOf(Weekday.MO, Weekday.WE),
            count = 8,
        )
        assertEquals("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE;COUNT=8", rule.toRRuleString())
    }

    @Test
    fun `monthly on the 15th`() {
        val rule = RecurrenceRule(Frequency.MONTHLY, byMonthDay = 15)
        assertEquals("FREQ=MONTHLY;BYMONTHDAY=15", rule.toRRuleString())
    }

    @Test
    fun `yearly with until in UTC basic format`() {
        val until = Instant.parse("2027-05-14T10:00:00Z")
        val rule = RecurrenceRule(Frequency.YEARLY, until = until)
        assertEquals("FREQ=YEARLY;UNTIL=20270514T100000Z", rule.toRRuleString())
    }

    @Test
    fun `count and until together is rejected`() {
        try {
            RecurrenceRule(
                Frequency.DAILY,
                count = 5,
                until = Instant.parse("2027-01-01T00:00:00Z"),
            )
            error("expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun `interval below one is rejected`() {
        try {
            RecurrenceRule(Frequency.DAILY, interval = 0)
            error("expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun `parseOrNull round-trips daily count`() {
        val parsed = RecurrenceRule.parseOrNull("FREQ=DAILY;COUNT=10")
        assertNotNull(parsed)
        assertEquals(Frequency.DAILY, parsed!!.frequency)
        assertEquals(10, parsed.count)
        assertEquals("FREQ=DAILY;COUNT=10", parsed.toRRuleString())
    }

    @Test
    fun `parseOrNull handles weekly with byday and interval`() {
        val parsed = RecurrenceRule.parseOrNull("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,TH")
        assertNotNull(parsed)
        assertEquals(Frequency.WEEKLY, parsed!!.frequency)
        assertEquals(2, parsed.interval)
        assertEquals(listOf(Weekday.MO, Weekday.TH), parsed.byDay)
    }

    @Test
    fun `parseOrNull handles RRULE prefix and case`() {
        val parsed = RecurrenceRule.parseOrNull("RRULE:freq=monthly;bymonthday=1")
        assertNotNull(parsed)
        assertEquals(Frequency.MONTHLY, parsed!!.frequency)
        assertEquals(1, parsed.byMonthDay)
    }

    @Test
    fun `parseOrNull returns null for unsupported FREQ`() {
        assertNull(RecurrenceRule.parseOrNull("FREQ=SECONDLY"))
    }

    @Test
    fun `parseOrNull returns null when both count and until present`() {
        assertNull(RecurrenceRule.parseOrNull("FREQ=DAILY;COUNT=5;UNTIL=20270101T000000Z"))
    }

    @Test
    fun `parseOrNull returns null when bymonthday used with weekly`() {
        assertNull(RecurrenceRule.parseOrNull("FREQ=WEEKLY;BYMONTHDAY=15"))
    }

    @Test
    fun `parseOrNull returns null for blank input`() {
        assertNull(RecurrenceRule.parseOrNull(""))
        assertNull(RecurrenceRule.parseOrNull(null))
    }

    @Test
    fun `parseOrNull round-trips until`() {
        val s = "FREQ=YEARLY;UNTIL=20300101T120000Z"
        val parsed = RecurrenceRule.parseOrNull(s)
        assertNotNull(parsed)
        assertEquals(Instant.parse("2030-01-01T12:00:00Z"), parsed!!.until)
        assertEquals(s, parsed.toRRuleString())
    }

    @Test
    fun `weekday fromToken is case insensitive and rejects garbage`() {
        assertEquals(Weekday.WE, Weekday.fromToken("we"))
        assertNull(Weekday.fromToken("XX"))
    }

    @Test
    fun `interval of one is omitted from output`() {
        val rule = RecurrenceRule(Frequency.WEEKLY, interval = 1, byDay = listOf(Weekday.SU))
        assertTrue("INTERVAL token should be omitted", !rule.toRRuleString().contains("INTERVAL"))
    }
}
