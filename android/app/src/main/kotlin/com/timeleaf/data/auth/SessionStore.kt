package com.timeleaf.data.auth

import android.content.Context
import com.timeleaf.data.attachments.EventAttachmentStore
import com.timeleaf.data.sync.ConflictSessionBoundary

private const val KEY_ACCESS_TOKEN = "access_token"
private const val KEY_REFRESH_TOKEN = "refresh_token"
private const val KEY_USER_DISPLAY_NAME = "user_display_name"
private const val KEY_USER_EMAIL = "user_email"
private const val KEY_USER_ID = "user_id"
private const val KEY_SERVER_BASE_URL = "server_base_url"
private const val KEY_THEME_MODE = "theme_mode"
private const val KEY_IS_ADMIN = "user_is_admin"
private const val KEY_DEFAULT_EVENT_CALENDAR_ID = "default_event_calendar_id"
private const val KEY_DEFAULT_TASK_CALENDAR_ID = "default_task_calendar_id"

/** App theme override; SYSTEM follows OS setting. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

object SessionStore {
    @Volatile
    private var cachedPrefs: SessionPreferences? = null

    private fun prefs(context: Context): SessionPreferences {
        cachedPrefs?.let { return it }
        synchronized(this) {
            cachedPrefs?.let { return it }
            val resolved = SessionPreferences.open(context.applicationContext)
            cachedPrefs = resolved
            return resolved
        }
    }

    @Synchronized
    fun saveSession(
        context: Context,
        accessToken: String,
        displayName: String,
        email: String,
        userId: String? = null,
        refreshToken: String? = null,
    ) {
        ConflictSessionBoundary.invalidate()
        val accountChanged = userId(context) != userId
        prefs(context).edit {
            putString(KEY_ACCESS_TOKEN, accessToken)
            putString(KEY_USER_DISPLAY_NAME, displayName)
            putString(KEY_USER_EMAIL, email)
            if (userId != null) putString(KEY_USER_ID, userId)
            if (refreshToken != null) putString(KEY_REFRESH_TOKEN, refreshToken)
        }
        if (accountChanged) EventAttachmentStore.clearAll(context)
        ConflictSessionBoundary.activate()
    }

    /** Persists a rotated token pair after a successful refresh. */
    fun updateTokens(context: Context, accessToken: String, refreshToken: String?) {
        prefs(context).edit {
            putString(KEY_ACCESS_TOKEN, accessToken)
            if (refreshToken != null) putString(KEY_REFRESH_TOKEN, refreshToken)
        }
    }

    fun updateProfile(context: Context, displayName: String, email: String) {
        prefs(context).edit {
            putString(KEY_USER_DISPLAY_NAME, displayName)
            putString(KEY_USER_EMAIL, email)
        }
    }

    /** Cached server-side admin flag; refreshed whenever `/users/me` is loaded. */
    fun isAdmin(context: Context): Boolean = prefs(context).getBoolean(KEY_IS_ADMIN, false)

    fun setIsAdmin(context: Context, isAdmin: Boolean) {
        prefs(context).edit { putBoolean(KEY_IS_ADMIN, isAdmin) }
    }

    /** Default calendars from `/users/me`, cached so the editors can preselect them offline. */
    fun defaultEventCalendarId(context: Context): String? =
        prefs(context).getString(KEY_DEFAULT_EVENT_CALENDAR_ID, null)

    fun defaultTaskCalendarId(context: Context): String? =
        prefs(context).getString(KEY_DEFAULT_TASK_CALENDAR_ID, null)

    fun setDefaultCalendarIds(context: Context, eventCalendarId: String?, taskCalendarId: String?) {
        prefs(context).edit {
            putString(KEY_DEFAULT_EVENT_CALENDAR_ID, eventCalendarId)
            putString(KEY_DEFAULT_TASK_CALENDAR_ID, taskCalendarId)
        }
    }

    fun accessToken(context: Context): String? =
        prefs(context).getString(KEY_ACCESS_TOKEN, null)

    fun refreshToken(context: Context): String? =
        prefs(context).getString(KEY_REFRESH_TOKEN, null)

    fun displayName(context: Context): String =
        prefs(context).getString(KEY_USER_DISPLAY_NAME, null).orEmpty()

    fun email(context: Context): String =
        prefs(context).getString(KEY_USER_EMAIL, null).orEmpty()

    fun userId(context: Context): String? =
        prefs(context).getString(KEY_USER_ID, null)

    fun serverBaseUrl(context: Context, defaultBaseUrl: String): String =
        prefs(context).getString(KEY_SERVER_BASE_URL, null) ?: defaultBaseUrl

    @Synchronized
    fun setServerBaseUrl(context: Context, baseUrl: String) {
        val serverChanged = serverBaseUrl(context, com.timeleaf.BuildConfig.API_BASE_URL) != baseUrl
        if (serverChanged) {
            ConflictSessionBoundary.invalidate()
            com.timeleaf.ui.widgets.MonthCalendarWidget.clearSession(context)
        }
        prefs(context).edit { putString(KEY_SERVER_BASE_URL, baseUrl) }
        if (serverChanged) EventAttachmentStore.clearAll(context)
    }

    fun themeMode(context: Context): ThemeMode {
        val name = prefs(context).getString(KEY_THEME_MODE, null) ?: return ThemeMode.SYSTEM
        return try {
            ThemeMode.valueOf(name)
        } catch (_: IllegalArgumentException) {
            ThemeMode.SYSTEM
        }
    }

    fun setThemeMode(context: Context, mode: ThemeMode) {
        prefs(context).edit { putString(KEY_THEME_MODE, mode.name) }
    }

    fun hasSession(context: Context): Boolean = !accessToken(context).isNullOrBlank()

    /** Drops only the token pair (e.g. after a definitive 401 on refresh). */
    @Synchronized
    fun clearTokens(context: Context) {
        ConflictSessionBoundary.invalidate()
        prefs(context).edit {
            remove(KEY_ACCESS_TOKEN)
            remove(KEY_REFRESH_TOKEN)
        }
        EventAttachmentStore.clearAll(context)
        com.timeleaf.ui.widgets.MonthCalendarWidget.clearSession(context)
    }

    @Synchronized
    fun clear(context: Context) {
        ConflictSessionBoundary.invalidate()
        prefs(context).edit {
            remove(KEY_ACCESS_TOKEN)
            remove(KEY_REFRESH_TOKEN)
            remove(KEY_USER_DISPLAY_NAME)
            remove(KEY_USER_EMAIL)
            remove(KEY_USER_ID)
            remove(KEY_IS_ADMIN)
            remove(KEY_DEFAULT_EVENT_CALENDAR_ID)
            remove(KEY_DEFAULT_TASK_CALENDAR_ID)
        }
        EventAttachmentStore.clearAll(context)
        com.timeleaf.ui.widgets.MonthCalendarWidget.clearSession(context)
    }
}
