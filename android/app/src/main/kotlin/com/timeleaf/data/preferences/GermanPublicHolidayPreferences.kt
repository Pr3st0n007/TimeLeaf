package com.timeleaf.data.preferences

import android.content.Context
import androidx.core.content.edit
import com.timeleaf.BuildConfig
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.domain.model.GermanFederalStates
import java.security.MessageDigest

data class GermanPublicHolidayAccountPreferences(
    val selectedStates: Set<String>,
    val calendarVisible: Boolean,
    val profileEnabled: Boolean,
)

data class GermanPublicHolidayWidgetPreferences(
    val selectedStates: Set<String>,
    val visible: Boolean,
)

object GermanPublicHolidayPreferences {
    private const val PREFERENCES_NAME = "german_public_holiday_preferences"
    private const val CALENDAR_STATES = "calendar_states"
    private const val CALENDAR_VISIBLE = "calendar_visible"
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
            calendarVisible = preferences.getBoolean(accountKeyKey(accountKey, CALENDAR_VISIBLE), true),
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

    fun setCalendarVisible(
        context: Context,
        visible: Boolean,
        accountKey: String? = activeAccountKey(context),
    ) {
        if (accountKey == null) return
        preferences(context).edit { putBoolean(accountKeyKey(accountKey, CALENDAR_VISIBLE), visible) }
    }

    fun syncProfile(
        context: Context,
        legacyGermanState: String?,
        enabled: Boolean,
        accountKey: String? = activeAccountKey(context),
    ) {
        if (accountKey == null) return
        val preferences = preferences(context)
        val statesKey = accountKeyKey(accountKey, CALENDAR_STATES)
        synchronized(lock) {
            preferences.edit {
                if (!preferences.contains(statesKey)) {
                    putStringSet(statesKey, legacyGermanState?.let(::setOf)?.let(::validStates) ?: emptySet())
                }
                putBoolean(accountKeyKey(accountKey, PROFILE_ENABLED), enabled)
            }
        }
    }

    fun widgetPreferences(
        context: Context,
        widgetId: Int,
        accountKey: String?,
        defaultStates: Set<String>,
    ): GermanPublicHolidayWidgetPreferences {
        if (accountKey == null) return GermanPublicHolidayWidgetPreferences(validStates(defaultStates), true)
        val preferences = preferences(context)
        val statesKey = widgetKey(widgetId, accountKey, CALENDAR_STATES)
        val visibleKey = widgetKey(widgetId, accountKey, "visible")
        return GermanPublicHolidayWidgetPreferences(
            selectedStates = readStates(preferences.getStringSet(statesKey, null) ?: validStates(defaultStates)),
            visible = preferences.getBoolean(visibleKey, true),
        )
    }

    fun setWidgetPreferences(
        context: Context,
        widgetId: Int,
        selectedStates: Set<String>,
        visible: Boolean,
        accountKey: String? = activeAccountKey(context),
    ) {
        if (accountKey == null) return
        preferences(context).edit {
            putStringSet(widgetKey(widgetId, accountKey, CALENDAR_STATES), validStates(selectedStates))
            putBoolean(widgetKey(widgetId, accountKey, "visible"), visible)
        }
    }

    fun clearWidget(context: Context, widgetId: Int) {
        val preferences = preferences(context)
        val prefix = "$WIDGET_PREFIX${widgetId}_"
        preferences.edit {
            preferences.all.keys.filter { it.startsWith(prefix) }.forEach(::remove)
        }
    }

    internal fun clearAll(context: Context) {
        preferences(context).edit { clear() }
    }

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    private fun accountKeyKey(accountKey: String, field: String) = "account_${accountToken(accountKey)}_$field"

    private fun widgetKey(widgetId: Int, accountKey: String, field: String) =
        "${WIDGET_PREFIX}${widgetId}_${accountToken(accountKey)}_$field"

    private fun accountToken(accountKey: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(accountKey.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }

    private fun readStates(states: Set<String>?): Set<String> =
        states.orEmpty().filterTo(linkedSetOf()) { it in GermanFederalStates.codes }

    private fun validStates(states: Set<String>): Set<String> =
        states.filterTo(linkedSetOf()) { it in GermanFederalStates.codes }
}
