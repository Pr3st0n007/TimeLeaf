package com.timeleaf.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.timeleaf.data.devicecal.DeviceCalendarImporter
import com.timeleaf.data.devicecal.DeviceCalendarPreferences
import com.timeleaf.data.devicecal.DeviceSystemCalendar
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Backing state for the device-calendar section of [ProfileScreen]. Owns the
 * available system calendars (re-read whenever permission state changes),
 * the master toggle, and the per-calendar selection set.
 */
data class DeviceCalendarSettingsUiState(
    val enabled: Boolean = false,
    val permissionGranted: Boolean = false,
    val calendars: List<DeviceSystemCalendar> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
)

@HiltViewModel
class DeviceCalendarSettingsViewModel @Inject constructor(
    private val importer: DeviceCalendarImporter,
    private val preferences: DeviceCalendarPreferences,
) : ViewModel() {

    private val calendars = MutableStateFlow<List<DeviceSystemCalendar>>(emptyList())
    private val permissionGranted = MutableStateFlow(importer.hasPermission())

    val state: StateFlow<DeviceCalendarSettingsUiState> = combine(
        preferences.enabledFlow,
        preferences.selectedIdsFlow,
        calendars,
        permissionGranted,
    ) { enabled, ids, cals, granted ->
        DeviceCalendarSettingsUiState(
            enabled = enabled,
            permissionGranted = granted,
            calendars = cals,
            selectedIds = ids,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DeviceCalendarSettingsUiState())

    init {
        refreshCalendars()
    }

    fun onPermissionResult(granted: Boolean) {
        permissionGranted.value = granted
        if (granted) refreshCalendars()
    }

    fun refreshCalendars() {
        viewModelScope.launch {
            val granted = importer.hasPermission()
            permissionGranted.value = granted
            if (!granted) {
                calendars.value = emptyList()
                return@launch
            }
            calendars.value = withContext(Dispatchers.IO) { importer.loadCalendars() }
        }
    }

    fun setEnabled(value: Boolean) {
        viewModelScope.launch {
            preferences.setEnabled(value)
            importer.invalidate()
        }
    }

    fun toggleCalendar(id: String, selected: Boolean) {
        viewModelScope.launch {
            preferences.setCalendarSelected(id, selected)
            importer.invalidate()
        }
    }
}
