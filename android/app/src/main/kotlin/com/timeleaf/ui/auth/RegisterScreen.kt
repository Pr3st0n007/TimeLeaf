package com.timeleaf.ui.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.timeleaf.R
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import com.timeleaf.data.sync.SseService
import com.timeleaf.ui.uiDeps

// TimeTree-inspired palette: dark background with green accents and rounded
// fields. Kept private to this screen to avoid leaking ad-hoc colors.
private val BackgroundColor = Color(0xFF101417)
private val SurfaceColor = Color(0xFF1B2024)
private val PrimaryGreen = Color(0xFF2EBD6B)
private val PrimaryGreenPressed = Color(0xFF26A45D)
private val TextPrimary = Color(0xFFEDEFF1)
private val TextSecondary = Color(0xFF9AA3AB)
private val ErrorColor = Color(0xFFFF6B6B)
private val FieldShape = RoundedCornerShape(14.dp)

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
            SseService.start(context)
            runCatching { syncRepository.pullAll(force = false) }

            navController.navigate("calendar") {
                popUpTo("login") { inclusive = true }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BackgroundColor)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Spacer(Modifier.height(24.dp))
        Text(
            text = stringResource(R.string.register_title),
            color = TextPrimary,
            fontSize = 28.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.register_subtitle),
            color = TextSecondary,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(32.dp))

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
                color = ErrorColor,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(Modifier.height(24.dp))
        Button(
            onClick = { viewModel.register(username, email, password, displayName) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp),
            enabled = !isLoading,
            shape = FieldShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = PrimaryGreen,
                contentColor = Color.White,
                disabledContainerColor = PrimaryGreenPressed.copy(alpha = 0.5f),
                disabledContentColor = Color.White.copy(alpha = 0.7f),
            ),
            contentPadding = PaddingValues(vertical = 14.dp),
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    color = Color.White,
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
                    navController.popBackStack("login", inclusive = false)
                }
            },
            enabled = !isLoading,
        ) {
            Text(
                text = stringResource(R.string.register_have_account),
                color = TextSecondary,
                fontSize = 14.sp,
            )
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
    Column(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            label = { Text(label) },
            singleLine = true,
            enabled = enabled,
            isError = error != null,
            shape = FieldShape,
            visualTransformation = if (isPassword) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = keyboardOptions,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = PrimaryGreen,
                unfocusedBorderColor = TextSecondary.copy(alpha = 0.4f),
                focusedLabelColor = PrimaryGreen,
                unfocusedLabelColor = TextSecondary,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                disabledTextColor = TextPrimary.copy(alpha = 0.6f),
                disabledBorderColor = TextSecondary.copy(alpha = 0.2f),
                disabledLabelColor = TextSecondary.copy(alpha = 0.6f),
                cursorColor = PrimaryGreen,
                errorBorderColor = ErrorColor,
                errorLabelColor = ErrorColor,
                focusedContainerColor = SurfaceColor,
                unfocusedContainerColor = SurfaceColor,
                disabledContainerColor = SurfaceColor,
                errorContainerColor = SurfaceColor,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        if (error != null) {
            Text(
                text = error,
                color = ErrorColor,
                fontSize = 12.sp,
                modifier = Modifier
                    .fillMaxWidth()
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
    else -> stringResource(R.string.register_error_generic)
}
