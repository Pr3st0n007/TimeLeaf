package com.timeleaf.data.auth

import android.content.Context

private const val PREFS_NAME = "timeleaf_session"
private const val KEY_ACCESS_TOKEN = "access_token"
private const val KEY_USER_DISPLAY_NAME = "user_display_name"
private const val KEY_USER_EMAIL = "user_email"
private const val KEY_USER_ID = "user_id"
private const val KEY_SERVER_BASE_URL = "server_base_url"
private const val KEY_THEME_MODE = "theme_mode"

/** App theme override; SYSTEM follows OS setting. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

object SessionStore {
    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveSession(
        context: Context,
        accessToken: String,
        displayName: String,
        email: String,
        userId: String? = null,
    ) {
        prefs(context).edit()
            .putString(KEY_ACCESS_TOKEN, accessToken)
            .putString(KEY_USER_DISPLAY_NAME, displayName)
            .putString(KEY_USER_EMAIL, email)
            .apply {
                if (userId != null) putString(KEY_USER_ID, userId)
            }
            .apply()
    }

    fun updateProfile(context: Context, displayName: String, email: String) {
        prefs(context).edit()
            .putString(KEY_USER_DISPLAY_NAME, displayName)
            .putString(KEY_USER_EMAIL, email)
            .apply()
    }

    fun accessToken(context: Context): String? =
        prefs(context).getString(KEY_ACCESS_TOKEN, null)

    fun displayName(context: Context): String =
        prefs(context).getString(KEY_USER_DISPLAY_NAME, null).orEmpty()

    fun email(context: Context): String =
        prefs(context).getString(KEY_USER_EMAIL, null).orEmpty()

    fun userId(context: Context): String? =
        prefs(context).getString(KEY_USER_ID, null)

    fun serverBaseUrl(context: Context, defaultBaseUrl: String): String =
        prefs(context).getString(KEY_SERVER_BASE_URL, null) ?: defaultBaseUrl

    fun setServerBaseUrl(context: Context, baseUrl: String) {
        prefs(context).edit()
            .putString(KEY_SERVER_BASE_URL, baseUrl)
            .apply()
    }

    fun themeMode(context: Context): ThemeMode =
        runCatching {
            ThemeMode.valueOf(prefs(context).getString(KEY_THEME_MODE, null) ?: ThemeMode.SYSTEM.name)
        }.getOrDefault(ThemeMode.SYSTEM)

    fun setThemeMode(context: Context, mode: ThemeMode) {
        prefs(context).edit().putString(KEY_THEME_MODE, mode.name).apply()
    }

    fun hasSession(context: Context): Boolean = !accessToken(context).isNullOrBlank()

    fun clear(context: Context) {
        prefs(context).edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_USER_DISPLAY_NAME)
            .remove(KEY_USER_EMAIL)
            .remove(KEY_USER_ID)
            .apply()
    }
}
