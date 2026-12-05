package com.timeleaf.data.auth

import android.annotation.SuppressLint
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import javax.crypto.KeyGenerator
import org.json.JSONObject
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement

/**
 * Installs a fresh, encrypted JVM-backed session for a Robolectric test.
 * AndroidKeyStore is unavailable on the host; production storage is unchanged.
 */
@SuppressLint("UseKtx") // Check the result of synchronous preference clearing.
class SessionStoreTestRule : TestRule {
    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val preferences = context.getSharedPreferences("test_session_v2", Context.MODE_PRIVATE)
            val cachedPrefs = SessionStore::class.java.getDeclaredField("cachedPrefs").apply { isAccessible = true }
            val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            check(preferences.edit().clear().commit())
            cachedPrefs.set(null, SessionPreferences.open(preferences, key) { JSONObject() })
            try {
                base.evaluate()
            } finally {
                cachedPrefs.set(null, null)
                check(preferences.edit().clear().commit())
            }
        }
    }
}
