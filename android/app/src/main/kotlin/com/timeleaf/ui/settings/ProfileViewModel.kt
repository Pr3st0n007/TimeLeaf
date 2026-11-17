package com.timeleaf.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.network.UpdateUserRequest
import com.timeleaf.data.preferences.UserFormatPrefs
import com.timeleaf.data.preferences.UserPreferencesRepository
import com.timeleaf.ui.auth.BiometricLockController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface AvatarStatus {
    data object Idle : AvatarStatus
    data object Uploading : AvatarStatus
    data class Failed(val message: String) : AvatarStatus
}

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val prefs: UserPreferencesRepository,
    private val api: TimeLeafApi,
    private val avatarStore: AvatarStore,
    private val biometricLockController: BiometricLockController,
) : ViewModel() {

    val state: StateFlow<UserFormatPrefs> = prefs.prefsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = UserFormatPrefs.DEFAULT,
    )

    val biometricEnabled: StateFlow<Boolean> = prefs.biometricEnabledFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = false,
    )

    private val _avatarStatus = MutableStateFlow<AvatarStatus>(AvatarStatus.Idle)
    val avatarStatus: StateFlow<AvatarStatus> = _avatarStatus.asStateFlow()

    fun setDateFormat(value: String) {
        viewModelScope.launch {
            prefs.setDateFormat(value)
            patch(UpdateUserRequest(dateFormat = value))
        }
    }

    fun setTimeFormat(value: String) {
        viewModelScope.launch {
            prefs.setTimeFormat(value)
            patch(UpdateUserRequest(timeFormat = value))
        }
    }

    fun setWeekStart(value: Int) {
        viewModelScope.launch {
            prefs.setWeekStart(value)
            patch(UpdateUserRequest(weekStart = value))
        }
    }

    /**
     * Photo-picker callback. Compresses to <=512x512 JPEG and caches locally;
     * the cached `file://` URI is stored in DataStore so the image survives
     * app restart. The dedicated server upload endpoint is deferred to T-D7.
     */
    fun onAvatarPicked(uri: Uri) {
        viewModelScope.launch {
            _avatarStatus.value = AvatarStatus.Uploading
            try {
                val fileUri = avatarStore.cacheLocally(uri)
                if (fileUri == null) {
                    _avatarStatus.value = AvatarStatus.Failed("Bild konnte nicht gelesen werden")
                    return@launch
                }
                prefs.setAvatarUrl(fileUri)
                _avatarStatus.value = AvatarStatus.Idle
            } catch (t: Throwable) {
                _avatarStatus.value = AvatarStatus.Failed(t.message ?: "Upload fehlgeschlagen")
            }
        }
    }

    fun refreshFromServer() {
        viewModelScope.launch {
            try {
                val res = api.getUsersMe()
                val user = res.data ?: return@launch
                prefs.setTimezone(user.timezone, user.useBrowserTimezone)
                prefs.applyFromServer(
                    dateFormat = user.dateFormat,
                    timeFormat = user.timeFormat,
                    weekStart = user.weekStart,
                    avatarUrl = user.avatarUrl,
                    displayName = user.displayName,
                    germanState = user.germanState,
                    publicHolidaysEnabled = user.publicHolidaysEnabled,
                )
            } catch (_: Throwable) {
                // Offline / unauthenticated: keep local cache.
            }
        }
    }

    private suspend fun patch(req: UpdateUserRequest) {
        try {
            api.updateMe(req)
        } catch (_: Throwable) {
            // Best-effort. Local DataStore is the source of truth for offline.
        }
    }

    /**
     * Toggles the biometric app-lock setting. Persists to DataStore and
     * informs the [BiometricLockController] so the next foreground / cold
     * start renders the lock screen. The composable that owns the toggle
     * is responsible for verifying availability with
     * [com.timeleaf.ui.auth.BiometricAvailability] before calling this with
     * `true`.
     */
    fun setBiometricEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefs.setBiometricEnabled(enabled)
            if (enabled) biometricLockController.enable() else biometricLockController.disable()
        }
    }
}
