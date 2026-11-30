package com.timeleaf.ui.auth

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.timeleaf.BuildConfig
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.LoginRequest
import com.timeleaf.data.network.createApiClient
import com.timeleaf.ui.Screen
import com.timeleaf.ui.uiDeps
import com.timeleaf.ui.util.apiErrorMessageResource
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.io.IOException
import android.content.res.Resources
import androidx.compose.ui.res.stringResource
import com.timeleaf.R
import androidx.glance.appwidget.updateAll
import com.timeleaf.ui.widgets.AgendaWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI

@Composable
fun LoginScreen(navController: NavController) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var serverInput by remember { mutableStateOf(SessionStore.serverBaseUrl(context, BuildConfig.API_BASE_URL)) }
    var serverMenuOpen by remember { mutableStateOf(false) }
    var serverDialogOpen by remember { mutableStateOf(false) }
    var serverDialogInput by remember { mutableStateOf(serverInput) }
    var serverDialogError by remember { mutableStateOf<String?>(null) }

    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    // null = unknown (server not asked yet / unreachable). Mirrors web `/setup/status` gating.
    var needsSetup by remember { mutableStateOf<Boolean?>(null) }
    var allowSelfRegistration by remember { mutableStateOf<Boolean?>(null) }

    val notConfiguredLabel = stringResource(R.string.login_server_not_configured)
    val currentServerLabel = remember(serverInput, notConfiguredLabel) { serverDisplayName(serverInput, notConfiguredLabel) }
    val invalidUrlMessage = stringResource(R.string.login_invalid_url)
    val missingCredentialsMessage = stringResource(R.string.login_missing_credentials)
    val loginFailedMessage = stringResource(R.string.login_failed)
    val unexpectedErrorMessage = stringResource(R.string.login_unexpected_error)

    // Ask the server whether it still needs its first admin and whether sign-up is open.
    // Failures are ignored: the regular login form keeps working without this information.
    LaunchedEffect(serverInput) {
        needsSetup = null
        allowSelfRegistration = null
        val normalized = normalizeBaseUrl(serverInput) ?: return@LaunchedEffect
        val status = withContext(Dispatchers.IO) {
            runCatching { createApiClient(normalized) { null }.getSetupStatus().data }.getOrNull()
        }
        if (status != null) {
            needsSetup = status.needsSetup
            allowSelfRegistration = status.allowSelfRegistration
        }
    }

    // Pick up an error message handed over from SplashScreen (e.g. expired session,
    // backend unreachable). Consume it so it does not reappear on recomposition.
    val currentEntry = navController.currentBackStackEntry
    LaunchedEffect(currentEntry) {
        val handle = currentEntry?.savedStateHandle
        val incoming = handle?.get<String>("session_error")
        if (!incoming.isNullOrBlank()) {
            error = incoming
            handle.remove<String>("session_error")
        }
    }

    Scaffold { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 440.dp).fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.Center,
            ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.TopEnd,
            ) {
                Box(modifier = Modifier.wrapContentSize(Alignment.TopEnd)) {
                    TextButton(onClick = { serverMenuOpen = true }) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.login_change_server))
                    }
                    DropdownMenu(
                        expanded = serverMenuOpen,
                        onDismissRequest = { serverMenuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.login_change_server)) },
                            onClick = {
                                serverMenuOpen = false
                                serverDialogInput = serverInput
                                serverDialogError = null
                                serverDialogOpen = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.login_current_server, currentServerLabel)) },
                            onClick = { serverMenuOpen = false },
                            enabled = false,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            AuthBrand()
            Spacer(modifier = Modifier.height(32.dp))
            Text(stringResource(R.string.login_title), style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() })
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = currentServerLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(24.dp))

            if (needsSetup == true) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.login_setup_required_title), style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer)
                        Text(stringResource(R.string.login_setup_required_body), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer)
                        Button(
                            onClick = { navController.navigate(Screen.Setup.route) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.login_setup_required_action)) }
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))
            }

            OutlinedTextField(
                value = username,
                onValueChange = { username = it; error = null },
                label = { Text(stringResource(R.string.login_username)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                shape = MaterialTheme.shapes.small,
            )
            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = password,
                onValueChange = { password = it; error = null },
                label = { Text(stringResource(R.string.login_password)) },
                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(
                            if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = stringResource(if (passwordVisible) R.string.login_hide_password else R.string.login_show_password),
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            if (error != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(error!!, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = {
                    val normalizedServerUrl = normalizeBaseUrl(serverInput)
                    if (normalizedServerUrl == null) {
                        error = invalidUrlMessage
                        return@Button
                    }
                    if (username.isBlank() || password.isBlank()) {
                        error = missingCredentialsMessage
                        return@Button
                    }

                    val previousBaseUrl = SessionStore.serverBaseUrl(context, BuildConfig.API_BASE_URL)
                    val backendChanged = previousBaseUrl.trimEnd('/') != normalizedServerUrl.trimEnd('/')
                    if (backendChanged) context.uiDeps().foregroundSync().stop()
                    SessionStore.setServerBaseUrl(context, normalizedServerUrl)
                    serverInput = normalizedServerUrl
                    scope.launch {
                        loading = true
                        error = null
                        try {
                            val loginApi = createApiClient(normalizedServerUrl) {
                                SessionStore.accessToken(context)
                            }
                            val response = loginApi.login(LoginRequest(username.trim(), password))
                            val auth = response.data
                            if (auth != null) {
                                val syncRepository = context.uiDeps().syncRepository()
                                context.uiDeps().foregroundSync().stop()
                                val accountChanged = SessionStore.userId(context)?.let { it != auth.user.id } == true
                                if (backendChanged || accountChanged) {
                                    // Isolate both backend and account changes before hydration.
                                    syncRepository.cancelSync()
                                    syncRepository.resetLocalStateForEnvironmentSwitch()
                                    // The next sign-in registers this device for the new account.
                                    runCatching { context.uiDeps().pushRegistration().unregister() }
                                    SessionStore.clear(context)
                                    try {
                                        AgendaWidget().updateAll(context)
                                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                        throw cancelled
                                    } catch (_: Exception) {
                                    }
                                }
                                SessionStore.saveSession(
                                    context = context,
                                    accessToken = auth.accessToken,
                                    displayName = auth.user.displayName,
                                    email = auth.user.email.orEmpty(),
                                    userId = auth.user.id,
                                    refreshToken = auth.refreshToken,
                                )
                                syncRepository.schedulePeriodicSync()

                                // Login can happen without an Activity restart.
                                // Start/reconfigure real-time sync immediately so
                                // an already-open calendar view updates live.
                                context.uiDeps().foregroundSync().sessionChanged()

                                navController.navigate(Screen.Calendar.route) {
                                    popUpTo(Screen.Login.route) { inclusive = true }
                                }
                            } else {
                                Log.e("LoginScreen", "Login error: ${response.error}")
                                error = response.error?.let { resources.getString(apiErrorMessageResource(it.code)) }
                                    ?: loginFailedMessage
                            }
                        } catch (httpError: HttpException) {
                            Log.e("LoginScreen", "HttpException: ${httpError.code()} - ${httpError.message()}")
                            val retryAfterSeconds = httpError.response()
                                ?.headers()
                                ?.get("Retry-After")
                                ?.toLongOrNull()
                            error = loginHttpErrorMessage(httpError.code(), retryAfterSeconds, normalizedServerUrl)
                                .resolve(resources)
                        } catch (_: IOException) {
                            error = resources.getString(R.string.login_backend_unreachable, normalizedServerUrl)
                        } catch (ex: Exception) {
                            Log.e("LoginScreen", "Unexpected login failure", ex)
                            error = unexpectedErrorMessage
                        } finally {
                            loading = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                enabled = !loading,
                shape = MaterialTheme.shapes.small,
            ) {
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.width(10.dp))
                }
                Text(stringResource(if (loading) R.string.login_in_progress else R.string.login_title))
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (allowSelfRegistration != false) {
                TextButton(
                    onClick = {
                        val normalizedServerUrl = normalizeBaseUrl(serverInput)
                        if (normalizedServerUrl == null) {
                            error = invalidUrlMessage
                            return@TextButton
                        }
                        SessionStore.setServerBaseUrl(context, normalizedServerUrl)
                        serverInput = normalizedServerUrl
                        navController.navigate(Screen.Register.route)
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.login_create_account))
                }
            } else {
                Text(
                    stringResource(R.string.login_registration_closed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            }
        }
    }

    if (serverDialogOpen) {
        AlertDialog(
            onDismissRequest = {
                serverDialogOpen = false
                serverDialogError = null
            },
            title = { Text(stringResource(R.string.login_change_server)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.login_current_server, currentServerLabel),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = serverDialogInput,
                        onValueChange = {
                            serverDialogInput = it
                            serverDialogError = null
                        },
                        label = { Text(stringResource(R.string.login_server_url)) },
                        supportingText = { Text(stringResource(R.string.login_server_url_example)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                    )
                    if (serverDialogError != null) {
                        Text(
                            text = serverDialogError!!,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val normalizedServerUrl = normalizeBaseUrl(serverDialogInput)
                        if (normalizedServerUrl == null) {
                            serverDialogError = invalidUrlMessage
                            return@Button
                        }

                        val previousBaseUrl = SessionStore.serverBaseUrl(context, BuildConfig.API_BASE_URL)
                        val backendChanged = previousBaseUrl.trimEnd('/') != normalizedServerUrl.trimEnd('/')
                        if (backendChanged) context.uiDeps().foregroundSync().stop()
                        SessionStore.setServerBaseUrl(context, normalizedServerUrl)
                        serverInput = normalizedServerUrl
                        serverDialogInput = normalizedServerUrl
                        serverDialogOpen = false
                        serverMenuOpen = false
                        serverDialogError = null

                        if (backendChanged) {
                            scope.launch {
                                runCatching {
                                    val syncRepository = context.uiDeps().syncRepository()
                                    syncRepository.cancelSync()
                                    syncRepository.resetLocalStateForEnvironmentSwitch()
                                }
                                SessionStore.clearTokens(context)
                            }
                        }
                    },
                ) {
                    Text(stringResource(R.string.event_save))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        serverDialogOpen = false
                        serverDialogError = null
                    },
                ) {
                    Text(stringResource(R.string.event_cancel))
                }
            },
        )
    }
}

@Composable
internal fun AuthBrand() {
    Row(verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            modifier = Modifier.size(44.dp)
                .background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.small),
            contentAlignment = Alignment.Center,
        ) {
            Text("T", style = MaterialTheme.typography.displayLarge.copy(fontSize = 30.sp),
                color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Text("TimeLeaf", modifier = Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.displayLarge.copy(fontSize = 38.sp),
            color = MaterialTheme.colorScheme.onSurface)
    }
}

/** Localizable login error: a string resource plus its format arguments. */
internal data class LoginErrorMessage(
    val resId: Int,
    val args: List<Any> = emptyList(),
    val pluralQuantity: Int? = null,
) {
    fun resolve(resources: Resources): String =
        pluralQuantity?.let { resources.getQuantityString(resId, it, *args.toTypedArray()) }
            ?: resources.getString(resId, *args.toTypedArray())
}

internal fun loginHttpErrorMessage(
    statusCode: Int,
    retryAfterSeconds: Long?,
    serverBaseUrl: String,
): LoginErrorMessage = when (statusCode) {
    400 -> LoginErrorMessage(R.string.login_error_bad_request)
    401 -> LoginErrorMessage(R.string.login_error_invalid_credentials)
    429 -> {
        val waitMinutes = retryAfterSeconds?.let {
            val seconds = it.coerceAtLeast(0)
            (seconds / 60 + if (seconds % 60 == 0L) 0 else 1)
                .coerceAtMost(Int.MAX_VALUE.toLong())
                .toInt()
        }
        if (waitMinutes != null) {
            LoginErrorMessage(
                R.plurals.login_error_rate_limited_minutes,
                args = listOf(waitMinutes),
                pluralQuantity = waitMinutes,
            )
        } else {
            LoginErrorMessage(R.string.login_error_rate_limited)
        }
    }
    in 500..599 -> LoginErrorMessage(R.string.login_error_server, listOf(statusCode, serverBaseUrl))
    else -> LoginErrorMessage(R.string.login_error_http, listOf(statusCode))
}

internal fun normalizeBaseUrl(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null

    val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
        trimmed
    } else {
        "http://$trimmed"
    }

    return runCatching {
        val uri = URI(withScheme)
        if (uri.host.isNullOrBlank()) return null
        val path = if (uri.rawPath.isNullOrBlank()) "/" else uri.rawPath
        URI(
            uri.scheme,
            uri.userInfo,
            uri.host,
            uri.port,
            path,
            null,
            null,
        ).toString().let { if (it.endsWith("/")) it else "$it/" }
    }.getOrNull()
}

private fun serverDisplayName(baseUrl: String, notConfigured: String): String {
    val trimmed = baseUrl.trim()
    if (trimmed.isBlank()) return notConfigured

    return runCatching {
        val uri = URI(trimmed)
        val host = uri.host?.takeIf { it.isNotBlank() } ?: trimmed
        val port = if (uri.port > 0) ":${uri.port}" else ""
        val path = uri.rawPath?.trim('/')?.takeIf { it.isNotBlank() }?.let { "/$it" } ?: ""
        "$host$port$path"
    }.getOrDefault(trimmed)
}
