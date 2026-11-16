package com.timeleaf.data.auth

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.timeleaf.data.attachments.EventAttachmentStore
import com.timeleaf.data.sync.ConflictSessionBoundary

private const val TAG = "SessionStore"
private const val LEGACY_PREFS_NAME = "timeleaf_session"
private const val SECURE_PREFS_NAME = "timeleaf_session_secure"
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
    private var cachedPrefs: SharedPreferences? = null

    private fun prefs(context: Context): SharedPreferences {
        cachedPrefs?.let { return it }
        synchronized(this) {
            cachedPrefs?.let { return it }
            val appContext = context.applicationContext
            val secure = createEncryptedPrefs(appContext)
            val resolved = if (secure != null) {
                migrateLegacyPrefs(appContext, secure)
                secure
            } else {
                // Keystore unavailable/corrupt: keep the app functional on plain prefs.
                appContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
            }
            cachedPrefs = resolved
            return resolved
        }
    }

    private fun createEncryptedPrefs(context: Context): SharedPreferences? {
        repeat(2) { attempt ->
            try {
                val masterKey = MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                return EncryptedSharedPreferences.create(
                    context,
                    SECURE_PREFS_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
                )
            } catch (e: Exception) {
                Log.w(TAG, "Encrypted prefs unavailable (attempt ${attempt + 1})", e)
                // A corrupt keyset makes the file permanently unreadable; reset and retry once.
                context.deleteSharedPreferences(SECURE_PREFS_NAME)
            }
        }
        return null
    }

    private fun migrateLegacyPrefs(context: Context, secure: SharedPreferences) {
        val legacy = context.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
        val entries = legacy.all
        if (entries.isEmpty()) return
        secure.edit {
            for ((key, value) in entries) {
                if (value is String && !secure.contains(key)) putString(key, value)
            }
        }
        legacy.edit { clear() }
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

    fun themeMode(context: Context): ThemeMode =
        runCatching {
            ThemeMode.valueOf(prefs(context).getString(KEY_THEME_MODE, null) ?: ThemeMode.SYSTEM.name)
        }.getOrDefault(ThemeMode.SYSTEM)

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
