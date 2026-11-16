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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.ui.Screen
import com.timeleaf.ui.uiDeps
import com.timeleaf.ui.util.apiErrorMessageResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.IOException

/**
 * Verifies the cached session by calling `GET /auth/me` before routing to the main app.
 * - On success: navigate to Calendar.
 * - On a recoverable API/network error: keep the cached session and open Calendar.
 * - If token refresh definitively fails, the refresh coordinator clears the session and
 *   this screen navigates to the login screen.
 */
@Composable
fun SplashScreen(navController: NavController) {
    val context = LocalContext.current
    val resources = LocalResources.current

    LaunchedEffect(Unit) {
        val sessionError: String? = try {
            val resp = withContext(Dispatchers.IO) { context.uiDeps().api().getMe() }
            val user = resp.data
            if (user != null) {
                SessionStore.setIsAdmin(context, user.isAdmin)
                SessionStore.setDefaultCalendarIds(context, user.defaultEventCalendarId, user.defaultTaskCalendarId)
                null
            } else {
                resp.error?.let { resources.getString(apiErrorMessageResource(it.code)) }
                    ?: resources.getString(R.string.splash_session_expired)
            }
        } catch (e: HttpException) {
            if (e.code() == 401) {
                resources.getString(R.string.splash_session_expired)
            } else {
                resources.getString(R.string.splash_server_error, e.code())
            }
        } catch (_: IOException) {
            if (SessionStore.hasSession(context)) {
                resources.getString(R.string.splash_backend_unreachable)
            } else {
                resources.getString(R.string.splash_session_expired)
            }
        } catch (e: Exception) {
            resources.getString(R.string.common_error_generic)
        }

        if (sessionError == null || SessionStore.hasSession(context)) {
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
        Text(stringResource(R.string.splash_checking_session), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}
