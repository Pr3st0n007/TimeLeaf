package com.timeleaf.data.auth

import android.content.Context

private const val PREFS_NAME = "timeleaf_session"
private const val KEY_ACCESS_TOKEN = "access_token"
private const val KEY_USER_DISPLAY_NAME = "user_display_name"
private const val KEY_USER_EMAIL = "user_email"
private const val KEY_SERVER_BASE_URL = "server_base_url"

object SessionStore {
    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveSession(context: Context, accessToken: String, displayName: String, email: String) {
        prefs(context).edit()
            .putString(KEY_ACCESS_TOKEN, accessToken)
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

    fun serverBaseUrl(context: Context, defaultBaseUrl: String): String =
        prefs(context).getString(KEY_SERVER_BASE_URL, null) ?: defaultBaseUrl

    fun setServerBaseUrl(context: Context, baseUrl: String) {
        prefs(context).edit()
            .putString(KEY_SERVER_BASE_URL, baseUrl)
            .apply()
    }

    fun hasSession(context: Context): Boolean = !accessToken(context).isNullOrBlank()

    fun clear(context: Context) {
        prefs(context).edit()
            .remove(KEY_ACCESS_TOKEN)
            .remove(KEY_USER_DISPLAY_NAME)
            .remove(KEY_USER_EMAIL)
            .apply()
    }
}
