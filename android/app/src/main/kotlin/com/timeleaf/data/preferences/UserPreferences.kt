package com.timeleaf.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.ZoneId

/** Local presentation preference shared by the app and every month widget. */
enum class MonthDensity(val label: String) {
    STANDARD("Standard"), COMPACT("Compact");
}

/**
 * App-wide format preferences. Backend canonical values:
 *  - dateFormat: "auto" | "iso" | "eu_dot" | "eu_slash" | "us_slash" | "long"
 *  - timeFormat: "auto" | "h24" | "h12"
 *  - weekStart : 0 (Sunday) | 1 (Monday) | 6 (Saturday)
 *
 * `auto` falls back to the device locale at render time.
 */
data class UserFormatPrefs(
    val dateFormat: String,
    val timeFormat: String,
    val weekStart: Int,
    val avatarUrl: String?,
    val displayName: String?,
    val timezone: String = "UTC",
    val useDeviceTimezone: Boolean = false,
    val monthDensity: MonthDensity = MonthDensity.STANDARD,
    val germanState: String? = null,
    val publicHolidaysEnabled: Boolean = true,
    val avatarScope: String? = null,
) {
    fun displayZone(deviceZone: ZoneId = ZoneId.systemDefault()): ZoneId =
        if (useDeviceTimezone) deviceZone
        else runCatching { ZoneId.of(timezone) }.getOrDefault(deviceZone)

    companion object {
        val DEFAULT = UserFormatPrefs(
            dateFormat = "auto",
            timeFormat = "auto",
            weekStart = 1,
            avatarUrl = null,
            displayName = null,
        )
    }
}

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "user_prefs")

@Singleton
open class UserPreferencesRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val DATE_FORMAT = stringPreferencesKey("date_format")
        val TIME_FORMAT = stringPreferencesKey("time_format")
        val WEEK_START = intPreferencesKey("week_start")
        val AVATAR_URL = stringPreferencesKey("avatar_url")
        val AVATAR_SCOPE = stringPreferencesKey("avatar_scope")
        val DISPLAY_NAME = stringPreferencesKey("display_name")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val TIMEZONE = stringPreferencesKey("timezone")
        val USE_DEVICE_TIMEZONE = booleanPreferencesKey("use_device_timezone")
        val MONTH_DENSITY = stringPreferencesKey("month_density")
        val GERMAN_STATE = stringPreferencesKey("german_state")
        val PUBLIC_HOLIDAYS_ENABLED = booleanPreferencesKey("public_holidays_enabled")
    }

    open val prefsFlow: Flow<UserFormatPrefs>
        get() = context.dataStore.data.map { p ->
            UserFormatPrefs(
                dateFormat = p[Keys.DATE_FORMAT] ?: "auto",
                timeFormat = p[Keys.TIME_FORMAT] ?: "auto",
                weekStart = p[Keys.WEEK_START] ?: 1,
                avatarUrl = p[Keys.AVATAR_URL],
                avatarScope = p[Keys.AVATAR_SCOPE],
                displayName = p[Keys.DISPLAY_NAME],
                timezone = p[Keys.TIMEZONE] ?: "UTC",
                useDeviceTimezone = p[Keys.USE_DEVICE_TIMEZONE] ?: false,
                monthDensity = MonthDensity.entries.firstOrNull { it.name == p[Keys.MONTH_DENSITY] }
                    ?: MonthDensity.STANDARD,
                germanState = p[Keys.GERMAN_STATE],
                publicHolidaysEnabled = p[Keys.PUBLIC_HOLIDAYS_ENABLED] ?: true,
            )
        }

    open suspend fun setDateFormat(value: String) {
        context.dataStore.edit { it[Keys.DATE_FORMAT] = value }
    }

    open suspend fun setMonthDensity(value: MonthDensity) {
        context.dataStore.edit { it[Keys.MONTH_DENSITY] = value.name }
    }

    open suspend fun setTimeFormat(value: String) {
        context.dataStore.edit { it[Keys.TIME_FORMAT] = value }
    }

    open suspend fun setWeekStart(value: Int) {
        context.dataStore.edit { it[Keys.WEEK_START] = value }
    }

    open suspend fun setPublicHolidayPreferences(germanState: String?, enabled: Boolean) {
        context.dataStore.edit { prefs ->
            if (germanState == null) prefs.remove(Keys.GERMAN_STATE) else prefs[Keys.GERMAN_STATE] = germanState
            prefs[Keys.PUBLIC_HOLIDAYS_ENABLED] = enabled
        }
        GermanPublicHolidayPreferences.syncProfile(context, germanState, enabled)
    }

    open suspend fun setTimezone(timezone: String, useDeviceTimezone: Boolean) {
        context.dataStore.edit {
            it[Keys.TIMEZONE] = timezone
            it[Keys.USE_DEVICE_TIMEZONE] = useDeviceTimezone
        }
    }

    open suspend fun setAvatarUrl(value: String?, scope: String) {
        context.dataStore.edit { prefs ->
            if (value == null) prefs.remove(Keys.AVATAR_URL) else prefs[Keys.AVATAR_URL] = value
            prefs[Keys.AVATAR_SCOPE] = scope
        }
    }

    open suspend fun setDisplayName(value: String?) {
        context.dataStore.edit { prefs ->
            if (value == null) prefs.remove(Keys.DISPLAY_NAME) else prefs[Keys.DISPLAY_NAME] = value
        }
    }

    /**
     * Biometric / device-credential app lock (T-C6). Stored as a plain
     * boolean — the actual unlock is performed by `BiometricPrompt`, no
     * secret material is persisted.
     */
    open val biometricEnabledFlow: Flow<Boolean>
        get() = context.dataStore.data.map { it[Keys.BIOMETRIC_ENABLED] ?: false }

    open suspend fun setBiometricEnabled(value: Boolean) {
        context.dataStore.edit { it[Keys.BIOMETRIC_ENABLED] = value }
    }

    open suspend fun applyFromServer(
        dateFormat: String,
        timeFormat: String,
        weekStart: Int,
        avatarUrl: String?,
        avatarScope: String,
        displayName: String?,
        germanState: String?,
        publicHolidaysEnabled: Boolean,
    ) {
        context.dataStore.edit { p ->
            p[Keys.DATE_FORMAT] = dateFormat
            p[Keys.TIME_FORMAT] = timeFormat
            p[Keys.WEEK_START] = weekStart
            if (germanState == null) p.remove(Keys.GERMAN_STATE) else p[Keys.GERMAN_STATE] = germanState
            p[Keys.PUBLIC_HOLIDAYS_ENABLED] = publicHolidaysEnabled
            if (avatarUrl == null) p.remove(Keys.AVATAR_URL) else p[Keys.AVATAR_URL] = avatarUrl
            p[Keys.AVATAR_SCOPE] = avatarScope
            if (displayName == null) p.remove(Keys.DISPLAY_NAME) else p[Keys.DISPLAY_NAME] = displayName
        }
        GermanPublicHolidayPreferences.syncProfile(context, germanState, publicHolidaysEnabled)
    }
}

@Module
@InstallIn(SingletonComponent::class)
object PreferencesModule {
    @Provides
    @Singleton
    fun provideUserPreferencesRepository(@ApplicationContext context: Context): UserPreferencesRepository =
        UserPreferencesRepository(context)
}
