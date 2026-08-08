package com.timeleaf.ui.auth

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
            "Die Anmeldedaten haben ein ungültiges Format.",
            loginHttpErrorMessage(400, null, "http://10.0.0.3:3000/"),
        )
    }

    @Test
    fun `401 explains invalid credentials`() {
        assertEquals(
            "Benutzername oder Passwort ist falsch.",
            loginHttpErrorMessage(401, null, "http://10.0.0.3:3000/"),
        )
    }

    @Test
    fun `429 reports rounded up retry delay`() {
        assertEquals(
            "Zu viele Anmeldeversuche. Bitte in 12 Minute(n) erneut versuchen.",
            loginHttpErrorMessage(429, 701, "http://10.0.0.3:3000/"),
        )
    }
}