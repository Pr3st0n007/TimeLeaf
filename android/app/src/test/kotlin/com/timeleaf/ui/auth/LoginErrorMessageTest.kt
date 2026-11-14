package com.timeleaf.ui.auth

import com.timeleaf.R
import org.junit.Assert.assertEquals
import org.junit.Test

class LoginErrorMessageTest {
    @Test
    fun `backend host without scheme defaults to http`() {
        assertEquals("http://10.0.0.3:3000/", normalizeBaseUrl("10.0.0.3:3000"))
    }

    @Test
    fun `https backend URL is preserved and normalized`() {
        assertEquals("https://timeleaf.example.com/", normalizeBaseUrl(" https://timeleaf.example.com "))
    }

    @Test
    fun `invalid backend URL is rejected`() {
        assertEquals(null, normalizeBaseUrl("not a server url"))
    }

    @Test
    fun `400 explains invalid request format`() {
        assertEquals(
            LoginErrorMessage(R.string.login_error_bad_request),
            loginHttpErrorMessage(400, null, "http://10.0.0.3:3000/"),
        )
    }

    @Test
    fun `401 explains invalid credentials`() {
        assertEquals(
            LoginErrorMessage(R.string.login_error_invalid_credentials),
            loginHttpErrorMessage(401, null, "http://10.0.0.3:3000/"),
        )
    }

    @Test
    fun `429 reports rounded up retry delay`() {
        assertEquals(
            LoginErrorMessage(
                R.plurals.login_error_rate_limited_minutes,
                args = listOf(12),
                pluralQuantity = 12,
            ),
            loginHttpErrorMessage(429, 701, "http://10.0.0.3:3000/"),
        )
    }
}