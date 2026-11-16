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
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.sync.ConflictSessionBoundary
import com.timeleaf.ui.Screen
import com.timeleaf.ui.uiDeps
import com.timeleaf.ui.util.apiErrorMessageResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.IOException

/**
 * Opens the locally cached calendar immediately, then verifies/renews the session in the
 * process scope. A network timeout must not delay offline access to Room data.
 */
@Composable
fun SplashScreen(navController: NavController) {
    val context = LocalContext.current
    val resources = LocalResources.current

    LaunchedEffect(Unit) {
        val generation = ConflictSessionBoundary.capture()
        startSessionVerification(
            scope = ProcessLifecycleOwner.get().lifecycleScope,
            openCachedSession = {
                navController.navigate(Screen.Calendar.route) {
                    popUpTo(Screen.Splash.route) { inclusive = true }
                }
            },
            verifySession = {
                val sessionError: String? = try {
                    val resp = withContext(Dispatchers.IO) { context.uiDeps().api().getMe() }
                    val user = resp.data
                    if (user != null) {
                        ConflictSessionBoundary.ifCurrent(generation) {
                            SessionStore.setIsAdmin(context, user.isAdmin)
                            SessionStore.setDefaultCalendarIds(
                                context,
                                user.defaultEventCalendarId,
                                user.defaultTaskCalendarId,
                            )
                        }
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

                if (!ConflictSessionBoundary.isCurrent(generation)) {
                    if (SessionStore.hasSession(context)) null else sessionError
                } else if (SessionStore.hasSession(context)) {
                    null
                } else {
                    sessionError
                }
            },
            onSessionExpired = { sessionError ->
                navController.navigate(Screen.Login.route) {
                    popUpTo(0) { inclusive = true }
                }
                navController.currentBackStackEntry
                    ?.savedStateHandle
                    ?.set("session_error", sessionError ?: resources.getString(R.string.splash_session_expired))
            }
        )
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

internal fun startSessionVerification(
    scope: CoroutineScope,
    openCachedSession: () -> Unit,
    verifySession: suspend () -> String?,
    onSessionExpired: (String?) -> Unit,
): Job {
    openCachedSession()
    return scope.launch {
        verifySession()?.let(onSessionExpired)
    }
}
