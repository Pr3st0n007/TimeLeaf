package com.timeleaf.data.auth

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class SessionStoreTestRuleTest {
    @Test
    fun `rule encrypts session data and clears cached and persisted state even on failure`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("test_session_v2", Context.MODE_PRIVATE)
        val failure = IllegalStateException("test failure")
        val statement = object : Statement() {
            override fun evaluate() {
                assertNull(SessionStore.accessToken(context))
                SessionStore.saveSession(context, "secret-token", "User", "test@example.invalid")
                assertEquals("secret-token", SessionStore.accessToken(context))
                val stored = preferences.getString("encrypted_data", null)
                assertTrue(!stored.isNullOrBlank())
                assertFalse(stored!!.contains("secret-token"))
                throw failure
            }
        }

        val thrown = runCatching {
            SessionStoreTestRule().apply(statement, Description.EMPTY).evaluate()
        }.exceptionOrNull()
        assertTrue(thrown === failure)
        assertTrue(preferences.all.isEmpty())
        val cached = SessionStore::class.java.getDeclaredField("cachedPrefs").apply { isAccessible = true }
        assertNull(cached.get(null))
    }
}
