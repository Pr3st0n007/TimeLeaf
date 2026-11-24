package com.timeleaf.data.auth

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import io.mockk.every
import io.mockk.mockk
import javax.crypto.KeyGenerator
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SessionPreferencesTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val prefs get() = context.getSharedPreferences("session_preferences_test", Context.MODE_PRIVATE)

    @Before
    fun clear() {
        prefs.edit(commit = true) { clear() }
        context.deleteSharedPreferences("timeleaf_session")
        context.deleteSharedPreferences("timeleaf_session_secure")
    }

    @Test
    fun `migration preserves both old stores and encrypts values before removing them`() {
        val plain = context.getSharedPreferences("timeleaf_session", Context.MODE_PRIVATE)
        val secure = context.getSharedPreferences("timeleaf_session_secure", Context.MODE_PRIVATE)
        plain.edit(commit = true) {
            putString("server_base_url", "https://example.test/")
            putString("access_token", "older-token")
        }
        secure.edit(commit = true) {
            putString("access_token", "private-token")
            putBoolean("user_is_admin", true)
        }
        val store = SessionPreferences.migrate(context, prefs, key) { secure }
        assertEquals("private-token", store.getString("access_token", null))
        assertEquals("https://example.test/", store.getString("server_base_url", null))
        assertEquals(true, store.getBoolean("user_is_admin", false))
        assertFalse(prefs.all.toString().contains("private-token"))
        assertFalse(context.getSharedPreferences("timeleaf_session", Context.MODE_PRIVATE).contains("server_base_url"))
        assertFalse(context.getSharedPreferences("timeleaf_session_secure", Context.MODE_PRIVATE).contains("access_token"))

        store.edit {
            putString("refresh_token", "rotated")
            remove("access_token")
        }
        val reopened = SessionPreferences.open(prefs, key) { error("must not repeat migration") }
        assertEquals(null, reopened.getString("access_token", null))
        assertEquals("rotated", reopened.getString("refresh_token", null))
        assertEquals(true, reopened.getBoolean("user_is_admin", false))
    }

    @Test
    fun `migration failure retains old preferences and can be retried`() {
        val old = context.getSharedPreferences("timeleaf_session_secure", Context.MODE_PRIVATE)
        old.edit(commit = true) { putString("access_token", "original") }
        assertThrows(IllegalStateException::class.java) {
            SessionPreferences.migrate(context, prefs, key) { error("legacy store unavailable") }
        }
        assertFalse(prefs.contains("encrypted_data"))
        assertEquals("original", old.getString("access_token", null))
        val reopened = SessionPreferences.migrate(context, prefs, key) { old }
        assertEquals("original", reopened.getString("access_token", null))
    }

    @Test
    fun `invalid ciphertext never falls back to legacy values`() {
        SessionPreferences.open(prefs, key) { JSONObject().put("access_token", "original") }
        val wrongKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        assertThrows(Exception::class.java) {
            SessionPreferences.open(prefs, wrongKey) { error("must not read legacy data") }
        }
        val reopened = SessionPreferences.open(prefs, key) { error("must not read legacy data") }
        assertEquals("original", reopened.getString("access_token", null))
    }

    @Test
    fun `failed migration write leaves old preferences intact`() {
        val old = context.getSharedPreferences("timeleaf_session_secure", Context.MODE_PRIVATE)
        old.edit(commit = true) { putString("access_token", "original") }
        val target = mockk<SharedPreferences>()
        val editor = mockk<SharedPreferences.Editor>()
        every { target.getString("encrypted_data", null) } returns null
        every { target.edit() } returns editor
        every { editor.putString("encrypted_data", any()) } returns editor
        every { editor.commit() } returns false

        assertThrows(SessionStorageException::class.java) {
            SessionPreferences.migrate(context, target, key) { old }
        }
        assertEquals("original", old.getString("access_token", null))
        assertEquals("original", context.getSharedPreferences("timeleaf_session_secure", Context.MODE_PRIVATE)
            .getString("access_token", null))
    }
}
