package com.timeleaf.ui.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.timeleaf.BuildConfig
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.BootstrapRequest
import com.timeleaf.data.network.createApiClient
import com.timeleaf.data.repository.toApiError
import com.timeleaf.ui.Screen
import com.timeleaf.ui.uiDeps
import com.timeleaf.util.AppLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.IOException
import java.time.ZoneId

internal val SETUP_CALENDAR_COLORS = listOf(
    "#2E6F40", "#1D4ED8", "#7C3AED", "#DB2777", "#DC2626", "#EA580C", "#CA8A04", "#0891B2",
)

private val USERNAME_PATTERN = Regex("^[a-zA-Z0-9._-]{3,40}$")

/**
 * First-run bootstrap: creates the initial administrator account on a fresh server.
 * Mirrors the web `/setup` page. Only reachable while `GET /setup/status` reports `needs_setup`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val serverUrl = remember { SessionStore.serverBaseUrl(context, BuildConfig.API_BASE_URL) }

    var displayName by rememberSaveable { mutableStateOf("") }
    var username by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var calendarColor by rememberSaveable { mutableStateOf(SETUP_CALENDAR_COLORS.first()) }
    var allowSelfRegistration by rememberSaveable { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val usernameValid = USERNAME_PATTERN.matches(username.trim())
    val passwordValid = password.length in 8..128
    val confirmValid = confirm == password
    val emailValid = email.isBlank() || android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    val canSubmit = !loading && displayName.isNotBlank() && usernameValid && passwordValid && confirmValid && emailValid

    fun submit() {
        if (!canSubmit) return
        loading = true
        error = null
        scope.launch {
            try {
                val api = createApiClient(serverUrl) { null }
                val response = withContext(Dispatchers.IO) {
                    api.bootstrap(
                        BootstrapRequest(
                            username = username.trim(),
                            email = email.trim().ifBlank { null },
                            password = password,
                            display_name = displayName.trim(),
                            timezone = ZoneId.systemDefault().id,
                            language = AppLanguage.current(context).takeIf { it != AppLanguage.SYSTEM },
                            calendar_color = calendarColor,
                            allow_self_registration = allowSelfRegistration,
                        )
                    )
                }
                val auth = response.data
                if (auth == null) {
                    error = response.error?.message ?: context.getString(R.string.setup_failed)
                    return@launch
                }
                val deps = context.uiDeps()
                deps.foregroundSync().stop()
                deps.syncRepository().cancelSync()
                deps.syncRepository().resetLocalStateForEnvironmentSwitch()
                SessionStore.saveSession(
                    context = context,
                    accessToken = auth.access_token,
                    displayName = auth.user.display_name,
                    email = auth.user.email.orEmpty(),
                    userId = auth.user.id,
                    refreshToken = auth.refresh_token,
                )
                SessionStore.setIsAdmin(context, true)
                deps.syncRepository().schedulePeriodicSync()
                deps.foregroundSync().sessionChanged()
                navController.navigate(Screen.Calendar.route) {
                    popUpTo(Screen.Login.route) { inclusive = true }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (http: HttpException) {
                error = when (http.code()) {
                    409 -> context.getString(R.string.setup_already_done)
                    else -> http.toApiError().message
                }
            } catch (io: IOException) {
                error = context.getString(R.string.splash_backend_unreachable)
            } catch (failure: Exception) {
                error = failure.message ?: context.getString(R.string.setup_failed)
            } finally {
                loading = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.setup_title)) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(stringResource(R.string.setup_headline), style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(R.string.setup_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.setup_server, serverUrl),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }

            SetupSection(stringResource(R.string.setup_section_admin))
            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it.take(120) },
                label = { Text(stringResource(R.string.register_label_display_name)) },
                singleLine = true,
                enabled = !loading,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = username,
                onValueChange = { username = it.take(40) },
                label = { Text(stringResource(R.string.register_label_username)) },
                supportingText = { Text(stringResource(R.string.setup_username_rules)) },
                isError = username.isNotEmpty() && !usernameValid,
                singleLine = true,
                enabled = !loading,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text(stringResource(R.string.register_label_email_optional)) },
                isError = !emailValid,
                singleLine = true,
                enabled = !loading,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            val toggleLabel = stringResource(if (showPassword) R.string.login_hide_password else R.string.login_show_password)
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text(stringResource(R.string.login_password)) },
                supportingText = { Text(stringResource(R.string.setup_password_rules)) },
                isError = password.isNotEmpty() && !passwordValid,
                singleLine = true,
                enabled = !loading,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility, contentDescription = toggleLabel)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = confirm,
                onValueChange = { confirm = it },
                label = { Text(stringResource(R.string.register_confirm_password)) },
                isError = confirm.isNotEmpty() && !confirmValid,
                supportingText = if (confirm.isNotEmpty() && !confirmValid) {
                    { Text(stringResource(R.string.register_error_password_mismatch)) }
                } else null,
                singleLine = true,
                enabled = !loading,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth(),
            )

            SetupSection(stringResource(R.string.setup_section_calendar))
            Text(stringResource(R.string.setup_calendar_color_hint), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                SETUP_CALENDAR_COLORS.forEach { hex ->
                    val selected = hex.equals(calendarColor, ignoreCase = true)
                    val swatchLabel = stringResource(R.string.event_editor_color_swatch, hex)
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color(android.graphics.Color.parseColor(hex)))
                            .border(
                                width = if (selected) 3.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                                shape = CircleShape,
                            )
                            .selectable(selected = selected, role = Role.RadioButton, enabled = !loading) { calendarColor = hex }
                            .semantics { contentDescription = swatchLabel },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }

            SetupSection(stringResource(R.string.setup_section_access))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .selectable(selected = allowSelfRegistration, role = Role.Switch, enabled = !loading) {
                        allowSelfRegistration = !allowSelfRegistration
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.admin_allow_self_registration))
                    Text(stringResource(R.string.admin_allow_self_registration_hint), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.width(12.dp))
                Switch(checked = allowSelfRegistration, onCheckedChange = null, enabled = !loading)
            }

            Button(
                onClick = { submit() },
                enabled = canSubmit,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Text(stringResource(if (loading) R.string.setup_in_progress else R.string.setup_submit))
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SetupSection(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
}
