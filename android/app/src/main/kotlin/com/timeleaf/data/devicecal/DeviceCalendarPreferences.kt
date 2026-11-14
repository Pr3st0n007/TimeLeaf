package com.timeleaf.data.devicecal

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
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
 * Persistence for the device-calendar overlay preferences:
 *  * `enabledFlow`: master toggle for the overlay.
 *  * `selectedIdsFlow`: subset of system calendars the user opted in.
 *
 * Kept in a dedicated DataStore so the device calendar feature stays
 * orthogonal to user profile prefs and cannot accidentally be persisted via
 * the backend profile-sync path.
 */
private val Context.deviceCalendarStore: DataStore<Preferences> by preferencesDataStore(
    name = "device_calendar_prefs",
)

@Singleton
open class DeviceCalendarPreferences @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val ENABLED = booleanPreferencesKey("overlay_enabled")
        val SELECTED_IDS = stringSetPreferencesKey("selected_calendar_ids")
    }

    open val enabledFlow: Flow<Boolean> =
        context.deviceCalendarStore.data.map { it[Keys.ENABLED] ?: false }

    open val selectedIdsFlow: Flow<Set<String>> =
        context.deviceCalendarStore.data.map { it[Keys.SELECTED_IDS] ?: emptySet() }

    open suspend fun setEnabled(value: Boolean) {
        context.deviceCalendarStore.edit { it[Keys.ENABLED] = value }
    }

    open suspend fun setCalendarSelected(id: String, selected: Boolean) {
        context.deviceCalendarStore.edit { prefs ->
            val current = prefs[Keys.SELECTED_IDS] ?: emptySet()
            prefs[Keys.SELECTED_IDS] =
                if (selected) current + id else current - id
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DeviceCalendarPreferencesModule {
    @Provides
    @Singleton
    fun provideDeviceCalendarPreferences(@ApplicationContext context: Context): DeviceCalendarPreferences =
        DeviceCalendarPreferences(context)
}
