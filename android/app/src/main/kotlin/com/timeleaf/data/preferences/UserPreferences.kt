package com.timeleaf.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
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
) {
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
        val DISPLAY_NAME = stringPreferencesKey("display_name")
    }

    open val prefsFlow: Flow<UserFormatPrefs>
        get() = context.dataStore.data.map { p ->
            UserFormatPrefs(
                dateFormat = p[Keys.DATE_FORMAT] ?: "auto",
                timeFormat = p[Keys.TIME_FORMAT] ?: "auto",
                weekStart = p[Keys.WEEK_START] ?: 1,
                avatarUrl = p[Keys.AVATAR_URL],
                displayName = p[Keys.DISPLAY_NAME],
            )
        }

    open suspend fun setDateFormat(value: String) {
        context.dataStore.edit { it[Keys.DATE_FORMAT] = value }
    }

    open suspend fun setTimeFormat(value: String) {
        context.dataStore.edit { it[Keys.TIME_FORMAT] = value }
    }

    open suspend fun setWeekStart(value: Int) {
        context.dataStore.edit { it[Keys.WEEK_START] = value }
    }

    open suspend fun setAvatarUrl(value: String?) {
        context.dataStore.edit { prefs ->
            if (value == null) prefs.remove(Keys.AVATAR_URL) else prefs[Keys.AVATAR_URL] = value
        }
    }

    open suspend fun setDisplayName(value: String?) {
        context.dataStore.edit { prefs ->
            if (value == null) prefs.remove(Keys.DISPLAY_NAME) else prefs[Keys.DISPLAY_NAME] = value
        }
    }

    open suspend fun applyFromServer(
        dateFormat: String,
        timeFormat: String,
        weekStart: Int,
        avatarUrl: String?,
        displayName: String?,
    ) {
        context.dataStore.edit { p ->
            p[Keys.DATE_FORMAT] = dateFormat
            p[Keys.TIME_FORMAT] = timeFormat
            p[Keys.WEEK_START] = weekStart
            if (avatarUrl == null) p.remove(Keys.AVATAR_URL) else p[Keys.AVATAR_URL] = avatarUrl
            if (displayName == null) p.remove(Keys.DISPLAY_NAME) else p[Keys.DISPLAY_NAME] = displayName
        }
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
