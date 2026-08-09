package com.timeleaf.ui.auth

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import android.util.Log

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var serverBaseUrl by remember {
        mutableStateOf(SessionStore.serverBaseUrl(context, BuildConfig.API_BASE_URL))
    }
    val api = remember(serverBaseUrl) {
        createApiClient(serverBaseUrl) { SessionStore.accessToken(context) }
    }
    val serverHost = remember(serverBaseUrl) { extractHost(serverBaseUrl) }

    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    var showServerDialog by remember { mutableStateOf(false) }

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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { },
                actions = {
                    TextButton(
                        onClick = {
                            scope.launch {
                                try {
                                    val result = runCatching {
                                        api.getMe()
                                    }.getOrNull()
                                    Log.d("LoginScreen", "Connection test successful")
                                } catch (e: Exception) {
                                    Log.e("LoginScreen", "Connection test failed: ${e.message}")
                                }
                            }
                        }
                    ) {
                        Text("Test")
                    }
                    TextButton(
                        onClick = { showServerDialog = true }
                    ) {
                        Icon(
                            imageVector = Icons.Default.SwapHoriz,
                            contentDescription = "Server wechseln"
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Server")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "🌿 TimeLeaf",
                style = MaterialTheme.typography.displayMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "Anmeldung bei $serverHost",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(48.dp))

            Spacer(modifier = Modifier.height(8.dp))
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
                    if (username.isBlank() || password.isBlank()) {
                        error = "Bitte Benutzername oder E-Mail und Passwort eingeben."
                        return@Button
                    }

                    scope.launch {
                        loading = true
                        error = null
                        try {
                            val response = api.login(LoginRequest(username.trim(), password))
                            Log.d("LoginScreen", "Login response: $response")
                            val auth = response.data
                            if (auth != null) {
                                SessionStore.saveSession(
                                    context = context,
                                    accessToken = auth.access_token,
                                    displayName = auth.user.display_name,
                                    email = auth.user.email.orEmpty(),
                                )
                                val syncRepository = context.uiDeps().syncRepository()
                                syncRepository.schedulePeriodicSync()

                                // Login can happen without an Activity restart.
                                // Start/reconfigure real-time sync immediately so
                                // an already-open calendar view updates live.
                                SseService.start(context)
                                runCatching { syncRepository.pullAll(force = false) }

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
                            error = loginHttpErrorMessage(httpError.code(), retryAfterSeconds, serverBaseUrl)
                        } catch (_: IOException) {
                            error = "Backend nicht erreichbar: $serverBaseUrl"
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
                onClick = { navController.navigate(Screen.Register.route) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Don't have an account? Create one")
            }
        }
    }

    if (showServerDialog) {
        var serverInput by remember(serverBaseUrl) { mutableStateOf(serverBaseUrl) }
        var inputError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showServerDialog = false },
            title = { Text("Server wechseln") },
            text = {
                Column {
                    OutlinedTextField(
                        value = serverInput,
                        onValueChange = {
                            serverInput = it
                            inputError = null
                        },
                        label = { Text("Server URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        supportingText = {
                            Text("Beispiel: http://10.0.0.27:3000 (Geraet) oder http://10.0.2.2:3000 (Emulator)")
                        },
                    )
                    if (inputError != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(inputError!!, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val normalized = normalizeBaseUrl(serverInput)
                        if (normalized == null) {
                            inputError = "Ungueltige URL"
                            return@TextButton
                        }
                        SessionStore.setServerBaseUrl(context, normalized)
                        serverBaseUrl = normalized
                        error = null
                        showServerDialog = false
                    }
                ) {
                    Text("Speichern")
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            val defaultUrl = BuildConfig.API_BASE_URL
                            SessionStore.setServerBaseUrl(context, defaultUrl)
                            serverBaseUrl = defaultUrl
                            error = null
                            showServerDialog = false
                        }
                    ) {
                        Text("Standard")
                    }
                    TextButton(onClick = { showServerDialog = false }) {
                        Text("Abbrechen")
                    }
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

private fun normalizeBaseUrl(raw: String): String? {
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

private fun extractHost(baseUrl: String): String =
    runCatching { URI(baseUrl).host ?: baseUrl }
        .getOrDefault(baseUrl)
        .ifBlank { baseUrl }
