package com.timeleaf.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.timeleaf.data.auth.AvatarSession
import com.timeleaf.data.auth.AvatarSessionSnapshot
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.network.UpdateUserRequest
import com.timeleaf.data.network.germanStatesForProfile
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
import kotlinx.coroutines.CancellationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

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
    private val avatarSession: AvatarSession,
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
    private var lastPickedAvatar: Uri? = null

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

    fun currentAvatarScope(): String? = avatarSession.current()?.scope

    fun avatarImageUrl(path: String): String? {
        val session = avatarSession.current() ?: return null
        val route = path.substringBefore('?')
        if (!route.startsWith("/api/v1/users/") || !route.endsWith("/avatar")) return null
        return "${session.serverBaseUrl.trimEnd('/')}$path"
    }

    fun onAvatarPicked(uri: Uri) {
        lastPickedAvatar = uri
        viewModelScope.launch {
            _avatarStatus.value = AvatarStatus.Uploading
            val session = avatarSession.current()
            if (session == null) {
                _avatarStatus.value = AvatarStatus.Failed("No active account")
                return@launch
            }
            try {
                val image = avatarStore.prepareJpeg(uri)
                if (image == null) {
                    _avatarStatus.value = AvatarStatus.Failed("Bild konnte nicht gelesen werden")
                    return@launch
                }
                if (!isCurrent(session)) {
                    _avatarStatus.value = AvatarStatus.Idle
                    return@launch
                }

                val user = api.getUsersMe().data
                if (user?.id != session.userId || !isCurrent(session)) {
                    _avatarStatus.value = AvatarStatus.Idle
                    return@launch
                }
                val uploadSession = avatarSession.current()?.takeIf { it.scope == session.scope }
                if (uploadSession == null) {
                    _avatarStatus.value = AvatarStatus.Idle
                    return@launch
                }

                val requestBody = image.toRequestBody("image/jpeg".toMediaType())
                val file = MultipartBody.Part.createFormData("file", "avatar.jpg", requestBody)
                val response = api.uploadUserAvatar(
                    url = session.uploadUrl,
                    authorization = listOf("Bearer", uploadSession.accessToken).joinToString(" "),
                    sessionTag = session.uploadTag,
                    file = file,
                )
                if (!isCurrent(session)) {
                    _avatarStatus.value = AvatarStatus.Idle
                    return@launch
                }
                val avatarUrl = response.data?.avatarUrl
                    ?: throw IllegalStateException("Avatar upload did not return a server URL")
                prefs.setAvatarUrl(avatarUrl, session.scope)
                runCatching { avatarStore.clearLegacyCache() }
                lastPickedAvatar = null
                _avatarStatus.value = AvatarStatus.Idle
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                _avatarStatus.value = if (isCurrent(session)) {
                    AvatarStatus.Failed(t.message ?: "Upload failed")
                } else {
                    AvatarStatus.Idle
                }
            }
        }
    }

    fun retryAvatarUpload() {
        if (_avatarStatus.value is AvatarStatus.Failed) {
            lastPickedAvatar?.let(::onAvatarPicked)
        }
    }

    private fun isCurrent(session: AvatarSessionSnapshot): Boolean =
        avatarSession.current()?.scope == session.scope

    fun refreshFromServer() {
        viewModelScope.launch {
            val session = avatarSession.current() ?: return@launch
            try {
                val res = api.getUsersMe()
                val user = res.data ?: return@launch
                if (user.id != session.userId || !isCurrent(session)) return@launch
                prefs.setTimezone(user.timezone, user.useBrowserTimezone)
                prefs.applyFromServer(
                    dateFormat = user.dateFormat,
                    timeFormat = user.timeFormat,
                    weekStart = user.weekStart,
                    avatarUrl = user.avatarUrl,
                    avatarScope = session.scope,
                    displayName = user.displayName,
                    germanStates = user.germanStatesForProfile(),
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
