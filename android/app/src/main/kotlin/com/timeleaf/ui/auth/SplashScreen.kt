package com.timeleaf.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.ui.Screen
import com.timeleaf.ui.uiDeps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.IOException

/**
 * Verifies the cached session by calling `GET /auth/me` before routing to the main app.
 * - On success: navigate to Calendar.
 * - On 401: clear session, navigate to Login with an explanatory message.
 * - On network/timeout error: keep session, navigate to Login with a reachability message
 *   so the user can fix connectivity (e.g. server URL) and try again.
 */
@Composable
fun SplashScreen(navController: NavController) {
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        val sessionError: String? = try {
            val resp = withContext(Dispatchers.IO) { context.uiDeps().api().getMe() }
            if (resp.data != null) {
                null
            } else {
                // Server responded but with an error envelope — treat as auth failure.
                SessionStore.clear(context)
                resp.error?.message ?: "Sitzung abgelaufen. Bitte erneut anmelden."
            }
        } catch (e: HttpException) {
            if (e.code() == 401) {
                SessionStore.clear(context)
                "Sitzung abgelaufen. Bitte erneut anmelden."
            } else {
                "Serverfehler ${e.code()}. Bitte erneut anmelden."
            }
        } catch (_: IOException) {
            "Backend nicht erreichbar. Bitte Server-URL prüfen."
        } catch (e: Exception) {
            "Unerwarteter Fehler: ${e.message ?: e::class.simpleName}"
        }

        if (sessionError == null) {
            navController.navigate(Screen.Calendar.route) {
                popUpTo(Screen.Splash.route) { inclusive = true }
            }
        } else {
            navController.navigate(Screen.Login.route) {
                popUpTo(Screen.Splash.route) { inclusive = true }
            }
            // Hand the message to the LoginScreen via the destination's savedStateHandle.
            navController.currentBackStackEntry
                ?.savedStateHandle
                ?.set("session_error", sessionError)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AuthBrand()
        Spacer(modifier = Modifier.height(32.dp))
        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        Spacer(modifier = Modifier.height(16.dp))
        Text("Sitzung wird geprüft …", style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}
