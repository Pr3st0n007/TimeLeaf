package com.timeleaf.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.content.Context
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.RegisterRequest
import com.timeleaf.data.network.TimeLeafApi
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.io.IOException
import javax.inject.Inject

const val MIN_PASSWORD_LENGTH = 8

private val EMAIL_REGEX = Regex(
    "^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"
)

/**
 * Field-specific validation errors surfaced from the client or backend (422).
 */
data class RegisterFieldErrors(
    val username: String? = null,
    val email: String? = null,
    val password: String? = null,
    val displayName: String? = null,
)

sealed interface RegisterUiState {
    data object Idle : RegisterUiState
    data object Loading : RegisterUiState
    data class FieldErrors(val errors: RegisterFieldErrors) : RegisterUiState
    data class Error(val message: String) : RegisterUiState
    data object Success : RegisterUiState
}

@HiltViewModel
class RegisterViewModel @Inject constructor(
    private val api: TimeLeafApi,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private val _state = MutableStateFlow<RegisterUiState>(RegisterUiState.Idle)
    val state: StateFlow<RegisterUiState> = _state.asStateFlow()

    fun resetIfError() {
        if (_state.value !is RegisterUiState.Loading) {
            _state.value = RegisterUiState.Idle
        }
    }

    fun register(username: String, email: String, password: String, displayName: String) {
        val trimmedUsername = username.trim().lowercase()
        val trimmedEmail = email.trim()
        val trimmedName = displayName.trim()
        val clientErrors = validate(trimmedUsername, trimmedEmail, password, trimmedName)
        if (clientErrors != null) {
            _state.value = RegisterUiState.FieldErrors(clientErrors)
            return
        }

        _state.value = RegisterUiState.Loading
        viewModelScope.launch {
            _state.value = performRegister(trimmedUsername, trimmedEmail, password, trimmedName)
        }
    }

    internal suspend fun performRegister(
        username: String,
        email: String,
        password: String,
        displayName: String,
    ): RegisterUiState {
        return try {
            val normalizedEmail = email.ifBlank { null }
            val response = api.register(RegisterRequest(username, normalizedEmail, password, displayName))
            val data = response.data
            if (data != null) {
                SessionStore.saveSession(
                    context = context,
                    accessToken = data.access_token,
                    displayName = data.user.display_name,
                    email = data.user.email.orEmpty(),
                    userId = data.user.id,
                    refreshToken = data.refresh_token,
                )
                RegisterUiState.Success
            } else {
                RegisterUiState.Error(
                    when (response.error?.code) {
                        "CONFLICT" -> ERROR_USERNAME_TAKEN
                        "VALIDATION_ERROR" -> ERROR_VALIDATION_GENERIC
                        "FORBIDDEN" -> ERROR_REGISTRATION_DISABLED
                        else -> ERROR_GENERIC
                    },
                )
            }
        } catch (e: HttpException) {
            mapHttpError(e)
        } catch (e: IOException) {
            RegisterUiState.Error(ERROR_NETWORK)
        } catch (e: Exception) {
            RegisterUiState.Error(ERROR_GENERIC)
        }
    }

    private fun mapHttpError(e: HttpException): RegisterUiState = when (e.code()) {
        409 -> RegisterUiState.FieldErrors(
            RegisterFieldErrors(username = ERROR_USERNAME_TAKEN),
        )
        400, 422 -> RegisterUiState.FieldErrors(parseFieldErrors(e))
        403 -> RegisterUiState.Error(ERROR_REGISTRATION_DISABLED)
        in 500..599 -> RegisterUiState.Error(ERROR_SERVER)
        else -> RegisterUiState.Error(ERROR_GENERIC)
    }

    private fun parseFieldErrors(e: HttpException): RegisterFieldErrors {
        val body = runCatching { e.response()?.errorBody()?.string() }.getOrNull().orEmpty()
        return RegisterFieldErrors(
            username = if (body.contains("username", ignoreCase = true)) ERROR_USERNAME_INVALID else null,
            email = if (body.contains("email", ignoreCase = true)) ERROR_EMAIL_INVALID else null,
            password = if (body.contains("password", ignoreCase = true)) ERROR_PASSWORD_INVALID else null,
            displayName = if (body.contains("display", ignoreCase = true)) ERROR_DISPLAY_NAME_INVALID else null,
        ).let { errors ->
            if (errors.username == null && errors.email == null && errors.password == null && errors.displayName == null) {
                RegisterFieldErrors(username = ERROR_VALIDATION_GENERIC)
            } else {
                errors
            }
        }
    }

    private fun validate(
        username: String,
        email: String,
        password: String,
        displayName: String,
    ): RegisterFieldErrors? {
        val usernameRegex = Regex("^[A-Za-z0-9._-]{3,40}$")
        val errors = RegisterFieldErrors(
            username = when {
                username.isEmpty() -> ERROR_USERNAME_REQUIRED
                !usernameRegex.matches(username) -> ERROR_USERNAME_INVALID
                else -> null
            },
            email = when {
                email.isEmpty() -> null
                !EMAIL_REGEX.matches(email) -> ERROR_EMAIL_INVALID
                else -> null
            },
            password = when {
                password.isEmpty() -> ERROR_PASSWORD_REQUIRED
                password.length < MIN_PASSWORD_LENGTH -> ERROR_PASSWORD_TOO_SHORT
                else -> null
            },
            displayName = when {
                displayName.isEmpty() -> ERROR_DISPLAY_NAME_REQUIRED
                else -> null
            },
        )
        return if (errors.username == null && errors.email == null && errors.password == null && errors.displayName == null) {
            null
        } else {
            errors
        }
    }

    companion object {
        // Plain English fallbacks used by the ViewModel; the UI layer
        // is responsible for mapping these to localized strings.
        internal const val ERROR_USERNAME_REQUIRED = "username_required"
        internal const val ERROR_USERNAME_INVALID = "username_invalid"
        internal const val ERROR_USERNAME_TAKEN = "username_taken"
        internal const val ERROR_EMAIL_INVALID = "email_invalid"
        internal const val ERROR_PASSWORD_REQUIRED = "password_required"
        internal const val ERROR_PASSWORD_TOO_SHORT = "password_too_short"
        internal const val ERROR_PASSWORD_INVALID = "password_invalid"
        internal const val ERROR_DISPLAY_NAME_REQUIRED = "display_name_required"
        internal const val ERROR_DISPLAY_NAME_INVALID = "display_name_invalid"
        internal const val ERROR_VALIDATION_GENERIC = "validation_generic"
        internal const val ERROR_NETWORK = "network_error"
        internal const val ERROR_SERVER = "server_error"
        internal const val ERROR_REGISTRATION_DISABLED = "registration_disabled"
        internal const val ERROR_GENERIC = "generic_error"
    }
}
