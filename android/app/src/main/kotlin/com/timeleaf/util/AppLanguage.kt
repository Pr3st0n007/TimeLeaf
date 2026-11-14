package com.timeleaf.util

import android.annotation.SuppressLint
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.core.content.edit
import java.util.Locale

/**
 * Per-app language override mirroring the web app's `language` user preference
 * (`en`, `de`, `es`) or `system` to follow the device.
 *
 * The app has no AppCompat dependency, so the override is applied by wrapping the
 * base context of every entry point ([wrap]) and, on Android 13+, by also handing it
 * to [LocaleManager] so system settings and notification surfaces agree with it.
 */
object AppLanguage {
    const val SYSTEM = "system"
    val SUPPORTED = listOf("en", "de", "es")

    private const val PREFS = "timeleaf_app_language"
    private const val KEY_TAG = "language_tag"

    fun current(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TAG, null)
            ?.takeIf { it in SUPPORTED } ?: SYSTEM

    /** Persists the override; returns true when the effective locale actually changed. */
    fun set(context: Context, tag: String): Boolean {
        val normalized = tag.takeIf { it in SUPPORTED } ?: SYSTEM
        val previous = current(context)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString(KEY_TAG, normalized)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val manager = context.getSystemService(LocaleManager::class.java)
            manager?.applicationLocales = if (normalized == SYSTEM) {
                LocaleList.getEmptyLocaleList()
            } else {
                LocaleList.forLanguageTags(normalized)
            }
        }
        return previous != normalized
    }

    /** Maps a server-side language code to a supported tag, or [SYSTEM] when unknown. */
    fun fromServer(language: String?): String = language?.lowercase(Locale.ROOT)?.take(2)?.takeIf { it in SUPPORTED } ?: SYSTEM

    fun locale(context: Context): Locale? = current(context).takeIf { it != SYSTEM }?.let { Locale.forLanguageTag(it) }

    /** Returns a context whose resources resolve in the chosen language (no-op for [SYSTEM]). */
    @SuppressLint("AppBundleLocaleChanges")
    @Suppress("UsePropertyAccessSyntax")
    fun wrap(context: Context): Context {
        val locale = locale(context) ?: return context
        Locale.setDefault(locale)
        val config = Configuration(context.resources.configuration)
        // The built AAB disables LANGUAGE splits; all supported locales are packaged together.
        // Kotlin exposes locales as read-only with the current Android SDK annotations.
        config.setLocales(LocaleList(locale))
        return context.createConfigurationContext(config)
    }
}
