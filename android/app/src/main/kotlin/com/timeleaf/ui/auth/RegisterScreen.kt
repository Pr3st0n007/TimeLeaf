package com.timeleaf.ui.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.timeleaf.R
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.timeleaf.ui.Screen
import com.timeleaf.ui.shared.PasswordOutlinedTextField
import com.timeleaf.ui.uiDeps

@Composable
fun RegisterScreen(
    navController: NavController,
    viewModel: RegisterViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()

    var email by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }

    val fieldErrors = (state as? RegisterUiState.FieldErrors)?.errors
    val genericError = (state as? RegisterUiState.Error)?.message
    val isLoading = state is RegisterUiState.Loading

    LaunchedEffect(state) {
        if (state is RegisterUiState.Success) {
            val syncRepository = context.uiDeps().syncRepository()
            syncRepository.schedulePeriodicSync()
            context.uiDeps().foregroundSync().sessionChanged()

            navController.navigate(Screen.Calendar.route) {
                popUpTo(Screen.Login.route) { inclusive = true }
            }
        }
    }

    Box(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding().imePadding(),
        contentAlignment = Alignment.TopCenter,
    ) {
    Column(
        modifier = Modifier
            .widthIn(max = 440.dp)
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.Center,
    ) {
        AuthBrand()
        Spacer(Modifier.height(32.dp))
        Text(
            text = stringResource(R.string.register_title),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(24.dp))

        AuthOutlinedTextField(
            value = displayName,
            onValueChange = {
                displayName = it
                viewModel.resetIfError()
            },
            label = stringResource(R.string.register_label_display_name),
            error = fieldErrors?.displayName?.let { errorText(it) },
            enabled = !isLoading,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                keyboardType = KeyboardType.Text,
            ),
        )
        Spacer(Modifier.height(12.dp))
        AuthOutlinedTextField(
            value = username,
            onValueChange = {
                username = it
                viewModel.resetIfError()
            },
            label = stringResource(R.string.register_label_username),
            error = fieldErrors?.username?.let { errorText(it) },
            enabled = !isLoading,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Text,
            ),
        )
        Spacer(Modifier.height(12.dp))
        AuthOutlinedTextField(
            value = email,
            onValueChange = {
                email = it
                viewModel.resetIfError()
            },
            label = stringResource(R.string.register_label_email_optional),
            error = fieldErrors?.email?.let { errorText(it) },
            enabled = !isLoading,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Email,
            ),
        )
        Spacer(Modifier.height(12.dp))
        AuthOutlinedTextField(
            value = password,
            onValueChange = {
                password = it
                viewModel.resetIfError()
            },
            label = stringResource(R.string.register_label_password),
            error = fieldErrors?.password?.let { errorText(it) },
            enabled = !isLoading,
            isPassword = true,
        )

        if (genericError != null) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = errorText(genericError),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
            )
        }

        Spacer(Modifier.height(24.dp))
        Button(
            onClick = { viewModel.register(username, email, password, displayName) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp),
            enabled = !isLoading,
            shape = MaterialTheme.shapes.small,
            contentPadding = PaddingValues(vertical = 14.dp),
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.onPrimary,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(22.dp),
                )
            } else {
                Text(
                    text = stringResource(R.string.register_button),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        TextButton(
            onClick = {
                if (!isLoading) {
                    navController.popBackStack(Screen.Login.route, inclusive = false)
                }
            },
            enabled = !isLoading,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = stringResource(R.string.register_have_account),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
    }
}

@Composable
private fun AuthOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    error: String?,
    enabled: Boolean,
    isPassword: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
) {
    var passwordVisible by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        if (isPassword) {
            PasswordOutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                label = label,
                enabled = enabled,
                isError = error != null,
                shape = MaterialTheme.shapes.small,
                visible = passwordVisible,
                trailingIcon = {
                    IconButton(onClick = { passwordVisible = !passwordVisible }, enabled = enabled) {
                        Icon(
                            if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (passwordVisible) "Passwort verbergen" else "Passwort anzeigen",
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                label = { Text(label) },
                singleLine = true,
                enabled = enabled,
                isError = error != null,
                shape = MaterialTheme.shapes.small,
                keyboardOptions = keyboardOptions,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (error != null) {
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .padding(start = 4.dp, top = 4.dp),
            )
        }
    }
}

@Composable
private fun errorText(code: String): String = when (code) {
    RegisterViewModel.ERROR_USERNAME_REQUIRED -> stringResource(R.string.register_error_username_required)
    RegisterViewModel.ERROR_USERNAME_INVALID -> stringResource(R.string.register_error_username_invalid)
    RegisterViewModel.ERROR_USERNAME_TAKEN -> stringResource(R.string.register_error_username_taken)
    RegisterViewModel.ERROR_EMAIL_INVALID -> stringResource(R.string.register_error_email_invalid)
    RegisterViewModel.ERROR_PASSWORD_REQUIRED -> stringResource(R.string.register_error_password_required)
    RegisterViewModel.ERROR_PASSWORD_TOO_SHORT -> stringResource(R.string.register_error_password_too_short)
    RegisterViewModel.ERROR_PASSWORD_INVALID -> stringResource(R.string.register_error_password_invalid)
    RegisterViewModel.ERROR_DISPLAY_NAME_REQUIRED -> stringResource(R.string.register_error_display_name_required)
    RegisterViewModel.ERROR_DISPLAY_NAME_INVALID -> stringResource(R.string.register_error_display_name_invalid)
    RegisterViewModel.ERROR_VALIDATION_GENERIC -> stringResource(R.string.register_error_validation_generic)
    RegisterViewModel.ERROR_NETWORK -> stringResource(R.string.register_error_network)
    RegisterViewModel.ERROR_SERVER -> stringResource(R.string.register_error_server)
    RegisterViewModel.ERROR_REGISTRATION_DISABLED -> stringResource(R.string.register_error_disabled)
    else -> stringResource(R.string.register_error_generic)
}
