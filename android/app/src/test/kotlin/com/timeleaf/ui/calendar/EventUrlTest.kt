package com.timeleaf.ui.calendar

import org.junit.Assert.assertEquals
import org.junit.Test

class EventUrlTest {
    @Test
    fun blankUrlIsAbsent() {
        for (input in listOf("", "  ", "\n\t")) assertEquals(null, normalizeEventUrl(input))
    }

    @Test
    fun websitesAreStoredExactlyAsEntered() {
        for (input in listOf("example.com", "www.example.com/visit?q=one#map", "example.com:8443/path")) {
            assertEquals("  $input  ", normalizeEventUrl("  $input  "))
        }
        assertEquals("例え.jp/", normalizeEventUrl("例え.jp/"))
    }

    @Test
    fun explicitSupportedSchemesArePreserved() {
        for (input in listOf("https://example.com/path", "http://localhost:3000/", "HTTPS://example.com",
            "ftp://example.com/file", "ftps://example.com/file", "mailto:family@example.com", "tel:+491234567", "geo:52.5,13.4")) {
            assertEquals("  $input  ", normalizeEventUrl("  $input  "))
        }
    }

    @Test
    fun arbitraryTextIsStoredWithoutValidation() {
        for (input in listOf("not a url", "example", "https://", "https:example.com", "https:/example.com",
            "https:///example.com", "htps://example.com", "://example.com", "//example.com", "https://exa mple.com",
            "https://example.com:99999", "https://example.com/%zz", "******example.com",
            "https://example.com\n/path", "https://example.com\\path", "javascript:alert(1)", "data:text/html,hello",
            "file:///tmp/file", "content://calendar/1", "intent://example.com", "mailto:", "tel:")) {
            assertEquals(input, normalizeEventUrl(input))
        }
    }
}
