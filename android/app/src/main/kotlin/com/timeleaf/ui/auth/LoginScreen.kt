package com.timeleaf.ui.auth

import android.util.Log
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.timeleaf.BuildConfig
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.LoginRequest
import com.timeleaf.data.network.createApiClient
import com.timeleaf.data.sync.SseService
import com.timeleaf.ui.Screen
import com.timeleaf.ui.uiDeps
import kotlinx.coroutines.launch
import retrofit2.HttpException
import java.io.IOException
import java.net.URI

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var serverInput by remember { mutableStateOf(SessionStore.serverBaseUrl(context, BuildConfig.API_BASE_URL)) }
    var serverMenuOpen by remember { mutableStateOf(false) }
    var serverDialogOpen by remember { mutableStateOf(false) }
    var serverDialogInput by remember { mutableStateOf(serverInput) }
    var serverDialogError by remember { mutableStateOf<String?>(null) }

    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    val currentServerLabel = remember(serverInput) { serverDisplayName(serverInput) }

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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.TopEnd,
            ) {
                Box(modifier = Modifier.wrapContentSize(Alignment.TopEnd)) {
                    IconButton(onClick = { serverMenuOpen = true }) {
                        Icon(
                            imageVector = Icons.Default.Menu,
                            contentDescription = "Server wechseln",
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    DropdownMenu(
                        expanded = serverMenuOpen,
                        onDismissRequest = { serverMenuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Server wechseln") },
                            onClick = {
                                serverMenuOpen = false
                                serverDialogInput = serverInput
                                serverDialogError = null
                                serverDialogOpen = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Aktuell: $currentServerLabel") },
                            onClick = { serverMenuOpen = false },
                            enabled = false,
                        )
                    }
                }
            }

            Text(
                "🌿 TimeLeaf",
                style = MaterialTheme.typography.displayMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Anmeldung bei $currentServerLabel",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(32.dp))

            OutlinedTextField(
                value = username,
                onValueChange = { username = it; error = null },
                label = { Text("Benutzername oder E-Mail") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = password,
                onValueChange = { password = it; error = null },
                label = { Text("Password") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            if (error != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(error!!, color = MaterialTheme.colorScheme.error)
            }

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = {
                    val normalizedServerUrl = normalizeBaseUrl(serverInput)
                    if (normalizedServerUrl == null) {
                        error = "Ungültige Backend API URL."
                        return@Button
                    }
                    if (username.isBlank() || password.isBlank()) {
                        error = "Bitte Benutzername oder E-Mail und Passwort eingeben."
                        return@Button
                    }

                    val previousBaseUrl = SessionStore.serverBaseUrl(context, BuildConfig.API_BASE_URL)
                    val backendChanged = previousBaseUrl.trimEnd('/') != normalizedServerUrl.trimEnd('/')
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
                                if (backendChanged) {
                                    // Environment isolation: drop old backend data before hydrating
                                    // from the newly selected server.
                                    SseService.stop(context)
                                    syncRepository.cancelSync()
                                    syncRepository.resetLocalStateForEnvironmentSwitch()
                                }
                                SessionStore.saveSession(
                                    context = context,
                                    accessToken = auth.access_token,
                                    displayName = auth.user.display_name,
                                    email = auth.user.email.orEmpty(),
                                    userId = auth.user.id,
                                    refreshToken = auth.refresh_token,
                                )
                                syncRepository.schedulePeriodicSync()

                                // Login can happen without an Activity restart.
                                // Start/reconfigure real-time sync immediately so
                                // an already-open calendar view updates live.
                                SseService.start(context)
                                runCatching { syncRepository.pullAll(force = backendChanged) }

                                navController.navigate(Screen.Calendar.route) {
                                    popUpTo(Screen.Login.route) { inclusive = true }
                                }
                            } else {
                                Log.e("LoginScreen", "Login error: ${response.error}")
                                error = response.error?.let { 
                                    "${it.message}${it.details?.let { d -> "\nDetails: $d" } ?: ""}"
                                } ?: "Login failed"
                            }
                        } catch (httpError: HttpException) {
                            Log.e("LoginScreen", "HttpException: ${httpError.code()} - ${httpError.message()}")
                            val retryAfterSeconds = httpError.response()
                                ?.headers()
                                ?.get("Retry-After")
                                ?.toLongOrNull()
                            error = loginHttpErrorMessage(httpError.code(), retryAfterSeconds, normalizedServerUrl)
                        } catch (_: IOException) {
                            error = "Backend nicht erreichbar: $normalizedServerUrl"
                        } catch (ex: Exception) {
                            Log.e("LoginScreen", "Unbekannter Fehler", ex)
                            error = "Unerwarteter Fehler beim Login"
                        } finally {
                            loading = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !loading,
            ) {
                Text(if (loading) "Signing in..." else "Sign In")
            }

            Spacer(modifier = Modifier.height(16.dp))

            TextButton(
                onClick = {
                    val normalizedServerUrl = normalizeBaseUrl(serverInput)
                    if (normalizedServerUrl == null) {
                        error = "Ungültige Backend API URL."
                        return@TextButton
                    }
                    SessionStore.setServerBaseUrl(context, normalizedServerUrl)
                    serverInput = normalizedServerUrl
                    navController.navigate(Screen.Register.route)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Don't have an account? Create one")
            }
        }
    }

    if (serverDialogOpen) {
        AlertDialog(
            onDismissRequest = {
                serverDialogOpen = false
                serverDialogError = null
            },
            title = { Text("Server wechseln") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Aktuell: $currentServerLabel",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = serverDialogInput,
                        onValueChange = {
                            serverDialogInput = it
                            serverDialogError = null
                        },
                        label = { Text("Backend API URL") },
                        supportingText = { Text("Beispiel: http://timeleaf.home.local:3000") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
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
                            serverDialogError = "Ungültige Backend API URL."
                            return@Button
                        }

                        val previousBaseUrl = SessionStore.serverBaseUrl(context, BuildConfig.API_BASE_URL)
                        val backendChanged = previousBaseUrl.trimEnd('/') != normalizedServerUrl.trimEnd('/')
                        SessionStore.setServerBaseUrl(context, normalizedServerUrl)
                        serverInput = normalizedServerUrl
                        serverDialogInput = normalizedServerUrl
                        serverDialogOpen = false
                        serverMenuOpen = false
                        serverDialogError = null

                        if (backendChanged) {
                            scope.launch {
                                runCatching { SseService.stop(context) }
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
                    Text("Speichern")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        serverDialogOpen = false
                        serverDialogError = null
                    },
                ) {
                    Text("Abbrechen")
                }
            },
        )
    }
}

internal fun loginHttpErrorMessage(
    statusCode: Int,
    retryAfterSeconds: Long?,
    serverBaseUrl: String,
): String = when (statusCode) {
    400 -> "Die Anmeldedaten haben ein ungültiges Format."
    401 -> "Benutzername oder Passwort ist falsch."
    429 -> {
        val waitMinutes = retryAfterSeconds?.let { (it + 59) / 60 }
        if (waitMinutes != null) {
            "Zu viele Anmeldeversuche. Bitte in $waitMinutes Minute(n) erneut versuchen."
        } else {
            "Zu viele Anmeldeversuche. Bitte später erneut versuchen."
        }
    }
    in 500..599 -> "Serverfehler $statusCode bei $serverBaseUrl"
    else -> "Anmeldung fehlgeschlagen (HTTP $statusCode)."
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

private fun serverDisplayName(baseUrl: String): String {
    val trimmed = baseUrl.trim()
    if (trimmed.isBlank()) return "Nicht konfiguriert"

    return runCatching {
        val uri = URI(trimmed)
        val host = uri.host?.takeIf { it.isNotBlank() } ?: trimmed
        val port = if (uri.port > 0) ":${uri.port}" else ""
        val path = uri.rawPath?.trim('/')?.takeIf { it.isNotBlank() }?.let { "/$it" } ?: ""
        "$host$port$path"
    }.getOrDefault(trimmed)
}
