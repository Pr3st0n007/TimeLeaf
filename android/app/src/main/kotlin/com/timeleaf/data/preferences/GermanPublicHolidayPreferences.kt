package com.timeleaf.data.preferences

import android.content.Context
import androidx.core.content.edit
import com.timeleaf.BuildConfig
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.domain.model.GermanFederalStates
import java.security.MessageDigest

data class GermanPublicHolidayAccountPreferences(
    val selectedStates: Set<String>,
    val profileEnabled: Boolean,
)

object GermanPublicHolidayPreferences {
    private const val PREFERENCES_NAME = "german_public_holiday_preferences"
    private const val CALENDAR_STATES = "calendar_states"
    private const val MIGRATION_V1_DONE = "migration_v1_done"
    private const val PROFILE_ENABLED = "profile_enabled"
    private const val WIDGET_PREFIX = "widget_"
    private val lock = Any()

    fun activeAccountKey(context: Context): String? {
        val userId = SessionStore.userId(context) ?: return null
        val server = SessionStore.serverBaseUrl(context, BuildConfig.API_BASE_URL).trimEnd('/')
        return "$server|$userId"
    }

    fun accountPreferences(
        context: Context,
        accountKey: String? = activeAccountKey(context),
    ): GermanPublicHolidayAccountPreferences {
        if (accountKey == null) return GermanPublicHolidayAccountPreferences(emptySet(), true, true)
        val preferences = preferences(context)
        return GermanPublicHolidayAccountPreferences(
            selectedStates = readStates(preferences.getStringSet(accountKeyKey(accountKey, CALENDAR_STATES), null)),
            profileEnabled = preferences.getBoolean(accountKeyKey(accountKey, PROFILE_ENABLED), true),
        )
    }

    fun setCalendarStates(
        context: Context,
        selectedStates: Set<String>,
        accountKey: String? = activeAccountKey(context),
    ) {
        if (accountKey == null) return
        preferences(context).edit {
            putStringSet(accountKeyKey(accountKey, CALENDAR_STATES), validStates(selectedStates))
        }
    }

    fun syncProfile(
        context: Context,
        germanStates: Set<String>,
        enabled: Boolean,
        accountKey: String? = activeAccountKey(context),
    ) {
        if (accountKey == null) return
        val preferences = preferences(context)
        val statesKey = accountKeyKey(accountKey, CALENDAR_STATES)
        val migrationKey = accountKeyKey(accountKey, MIGRATION_V1_DONE)
        val validServerStates = validStates(germanStates)
        synchronized(lock) {
            preferences.edit {
                val existingStates = readStates(preferences.getStringSet(statesKey, null))
                val migrationDone = preferences.getBoolean(migrationKey, false)
                val shouldKeepLegacyLocalStates =
                    !migrationDone &&
                        preferences.contains(statesKey) &&
                        existingStates.isNotEmpty() &&
                        validServerStates.size <= 1
                if (!shouldKeepLegacyLocalStates) {
                    putStringSet(statesKey, validServerStates)
                }
                putBoolean(accountKeyKey(accountKey, PROFILE_ENABLED), enabled)
                putBoolean(migrationKey, true)
            }
        }
    }

    internal fun clearAll(context: Context) {
        preferences(context).edit { clear() }
    }

    fun clearWidget(context: Context, widgetId: Int) {
        val preferences = preferences(context)
        val prefix = "$WIDGET_PREFIX${widgetId}_"
        preferences.edit {
            preferences.all.keys.filter { it.startsWith(prefix) }.forEach(::remove)
        }
    }

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    private fun accountKeyKey(accountKey: String, field: String) = "account_${accountToken(accountKey)}_$field"

    private fun accountToken(accountKey: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(accountKey.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }

    private fun readStates(states: Set<String>?): Set<String> =
        states.orEmpty().filterTo(linkedSetOf()) { it in GermanFederalStates.codes }

    private fun validStates(states: Set<String>): Set<String> =
        states.filterTo(linkedSetOf()) { it in GermanFederalStates.codes }
}
