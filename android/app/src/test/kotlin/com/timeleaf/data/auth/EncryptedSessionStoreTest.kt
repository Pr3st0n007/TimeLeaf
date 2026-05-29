package com.timeleaf.data.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EncryptedSessionStoreTest {

    @Test
    fun `save and read access token round-trip`() {
        val prefs = FakeSharedPreferences()
        val store = SessionStore(prefs)

        store.saveTokens(accessToken = "access-1")

        assertEquals("access-1", store.getAccessToken())
        assertEquals("access-1", prefs.getString(SessionStore.KEY_ACCESS_TOKEN, null))
        assertNull(store.getRefreshToken())
    }

    @Test
    fun `save and read refresh token round-trip`() {
        val prefs = FakeSharedPreferences()
        val store = SessionStore(prefs)

        store.saveTokens(accessToken = "access-1", refreshToken = "refresh-1")

        assertEquals("access-1", store.getAccessToken())
        assertEquals("refresh-1", store.getRefreshToken())
        assertEquals("refresh-1", prefs.getString(SessionStore.KEY_REFRESH_TOKEN, null))
    }

    @Test
    fun `refresh keeps existing refresh token when only access is rotated`() {
        val prefs = FakeSharedPreferences()
        val store = SessionStore(prefs)
        store.saveTokens(accessToken = "access-1", refreshToken = "refresh-1")

        // Simulates the /auth/refresh response which only returns a new access token.
        store.saveTokens(accessToken = "access-2")

        assertEquals("access-2", store.getAccessToken())
        assertEquals("refresh-1", store.getRefreshToken())
    }

    @Test
    fun `refresh token rotation writes new value to encrypted store`() {
        val prefs = FakeSharedPreferences()
        val store = SessionStore(prefs)
        store.saveTokens(accessToken = "access-1", refreshToken = "refresh-1")

        store.saveTokens(accessToken = "access-2", refreshToken = "refresh-2")

        assertEquals("access-2", store.getAccessToken())
        assertEquals("refresh-2", store.getRefreshToken())
        assertEquals("refresh-2", prefs.getString(SessionStore.KEY_REFRESH_TOKEN, null))
    }

    @Test
    fun `clear wipes cache and persisted prefs`() {
        val prefs = FakeSharedPreferences()
        val store = SessionStore(prefs)
        store.saveTokens(accessToken = "access-1", refreshToken = "refresh-1")

        store.clear()

        assertNull(store.getAccessToken())
        assertNull(store.getRefreshToken())
        assertFalse(prefs.contains(SessionStore.KEY_ACCESS_TOKEN))
        assertFalse(prefs.contains(SessionStore.KEY_REFRESH_TOKEN))
    }

    @Test
    fun `cache hydrates from persisted prefs on construction`() {
        val prefs = FakeSharedPreferences()
        prefs.edit()
            .putString(SessionStore.KEY_ACCESS_TOKEN, "persisted-access")
            .putString(SessionStore.KEY_REFRESH_TOKEN, "persisted-refresh")
            .apply()

        val store = SessionStore(prefs)

        assertEquals("persisted-access", store.getAccessToken())
        assertEquals("persisted-refresh", store.getRefreshToken())
    }

    @Test
    fun `passing null access token removes it from prefs`() {
        val prefs = FakeSharedPreferences()
        val store = SessionStore(prefs)
        store.saveTokens(accessToken = "access-1", refreshToken = "refresh-1")

        store.saveTokens(accessToken = null, refreshToken = "refresh-1")

        assertNull(store.getAccessToken())
        assertFalse(prefs.contains(SessionStore.KEY_ACCESS_TOKEN))
        assertTrue(prefs.contains(SessionStore.KEY_REFRESH_TOKEN))
    }
}
