package com.timeleaf.data.auth

import android.content.Context
import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

class SessionStoreMigrationTest {

    private fun contextWithLegacy(legacy: SharedPreferences): Context {
        val ctx = mock(Context::class.java)
        `when`(ctx.getSharedPreferences(eq(SessionStore.LEGACY_PREFS_NAME), anyInt()))
            .thenReturn(legacy)
        `when`(ctx.deleteSharedPreferences(SessionStore.LEGACY_PREFS_NAME)).thenReturn(true)
        return ctx
    }

    @Test
    fun `migration copies plaintext tokens into encrypted store and wipes legacy file`() {
        val legacy = FakeSharedPreferences().apply {
            edit()
                .putString(SessionStore.LEGACY_KEY_ACCESS_TOKEN, "legacy-access")
                .putString(SessionStore.LEGACY_KEY_REFRESH_TOKEN, "legacy-refresh")
                .apply()
        }
        val encrypted = FakeSharedPreferences()
        val context = contextWithLegacy(legacy)

        migrateLegacyPlaintextTokens(context, encrypted)

        assertEquals("legacy-access", encrypted.getString(SessionStore.KEY_ACCESS_TOKEN, null))
        assertEquals("legacy-refresh", encrypted.getString(SessionStore.KEY_REFRESH_TOKEN, null))
        assertFalse(legacy.contains(SessionStore.LEGACY_KEY_ACCESS_TOKEN))
        assertFalse(legacy.contains(SessionStore.LEGACY_KEY_REFRESH_TOKEN))
        verify(context).deleteSharedPreferences(SessionStore.LEGACY_PREFS_NAME)
    }

    @Test
    fun `second migration call is a no-op after legacy file is cleared`() {
        val legacy = FakeSharedPreferences().apply {
            edit().putString(SessionStore.LEGACY_KEY_ACCESS_TOKEN, "legacy-access").apply()
        }
        val encrypted = FakeSharedPreferences()
        val context = contextWithLegacy(legacy)

        migrateLegacyPlaintextTokens(context, encrypted)
        migrateLegacyPlaintextTokens(context, encrypted)

        assertEquals("legacy-access", encrypted.getString(SessionStore.KEY_ACCESS_TOKEN, null))
        // Legacy file is wiped after first call, so delete only fires once.
        verify(context, times(1)).deleteSharedPreferences(SessionStore.LEGACY_PREFS_NAME)
    }

    @Test
    fun `migration with no legacy data is a no-op`() {
        val legacy = FakeSharedPreferences()
        val encrypted = FakeSharedPreferences()
        val context = contextWithLegacy(legacy)

        migrateLegacyPlaintextTokens(context, encrypted)

        assertNull(encrypted.getString(SessionStore.KEY_ACCESS_TOKEN, null))
        assertNull(encrypted.getString(SessionStore.KEY_REFRESH_TOKEN, null))
        verify(context, never()).deleteSharedPreferences(SessionStore.LEGACY_PREFS_NAME)
    }

    @Test
    fun `migration does not overwrite existing encrypted values`() {
        val legacy = FakeSharedPreferences().apply {
            edit()
                .putString(SessionStore.LEGACY_KEY_ACCESS_TOKEN, "legacy-access")
                .putString(SessionStore.LEGACY_KEY_REFRESH_TOKEN, "legacy-refresh")
                .apply()
        }
        val encrypted = FakeSharedPreferences().apply {
            edit().putString(SessionStore.KEY_ACCESS_TOKEN, "fresh-access").apply()
        }
        val context = contextWithLegacy(legacy)

        migrateLegacyPlaintextTokens(context, encrypted)

        // Existing encrypted access token preserved; refresh token migrated.
        assertEquals("fresh-access", encrypted.getString(SessionStore.KEY_ACCESS_TOKEN, null))
        assertEquals("legacy-refresh", encrypted.getString(SessionStore.KEY_REFRESH_TOKEN, null))
    }
}
