package com.timeleaf.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.preferences.UserFormatPrefs
import com.timeleaf.data.preferences.UserPreferencesRepository
import androidx.fragment.app.FragmentActivity
import com.timeleaf.data.sync.SseSyncClient
import com.timeleaf.push.PushRegistration
import com.timeleaf.ui.auth.BiometricGate
import com.timeleaf.ui.auth.BiometricLockController
import com.timeleaf.ui.auth.LoginScreen
import com.timeleaf.ui.calendar.CalendarScreen
import com.timeleaf.ui.event.EventDetailScreen
import com.timeleaf.ui.notifications.NotificationsScreen
import com.timeleaf.ui.notifications.NotificationsViewModel
import com.timeleaf.ui.settings.LocalUserPreferences
import com.timeleaf.ui.settings.ProfileScreen
import com.timeleaf.ui.tasks.TaskListScreen
import com.timeleaf.ui.widgets.QuickAddWidget
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val ROUTE_LOGIN = "login"
private const val ROUTE_CALENDAR = "calendar"
private const val ROUTE_TASKS = "tasks"
private const val ROUTE_NOTIFICATIONS = "notifications"
private const val ROUTE_PROFILE = "profile"
private const val ROUTE_EVENT_DETAIL = "event/{eventId}"

/** Builds a concrete navigation destination for [ROUTE_EVENT_DETAIL]. */
internal fun eventDetailRoute(eventId: String): String = "event/$eventId"

private val TimeTreeGreen = Color(0xFF2F855A)

private data class BottomNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val bottomItems = listOf(
    BottomNavItem(ROUTE_CALENDAR, "Kalender", Icons.Filled.DateRange),
    BottomNavItem(ROUTE_TASKS, "Aufgaben", Icons.Filled.CheckCircle),
    BottomNavItem(ROUTE_NOTIFICATIONS, "Benachrichtigungen", Icons.Filled.Notifications),
    BottomNavItem(ROUTE_PROFILE, "Profil", Icons.Filled.Person),
)

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    @Inject lateinit var sseSyncClient: SseSyncClient
    @Inject lateinit var userPreferencesRepository: UserPreferencesRepository
    @Inject lateinit var pushRegistration: PushRegistration
    @Inject lateinit var sessionStore: SessionStore
    @Inject lateinit var biometricLockController: BiometricLockController

    private var pendingStopJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleDeepLink(intent)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val navController = rememberNavController()
                    val prefs by userPreferencesRepository.prefsFlow
                        .collectAsState(initial = UserFormatPrefs.DEFAULT)
                    NotificationPermissionRequest()
                    CompositionLocalProvider(LocalUserPreferences provides prefs) {
                        BiometricGate(biometricLockController) {
                            AppNavHost(navController)
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDeepLink(intent)
    }

    /**
     * Reads the `event_id` extra attached by [com.timeleaf.notifications.ReminderReceiver]
     * and forwards it to [DeepLinkBus] so the calendar screen can react.
     * No UI navigation happens here yet — the bus is the integration
     * surface the editor will subscribe to.
     */
    private fun handleDeepLink(intent: Intent?) {
        if (intent == null) return
        if (intent.action == QuickAddWidget.ACTION_QUICK_ADD) {
            // Widget tap → republish via QuickAddBus. The calendar screen
            // observes the bus and shows the EventEditorDialog with the next
            // full hour as default start time. If no session exists the
            // signal is dropped — the login screen does not consume it.
            QuickAddBus.requestQuickAdd()
            return
        }
        val eventId = intent.getStringExtra(EXTRA_EVENT_ID) ?: return
        DeepLinkBus.requestOpenEvent(eventId)
    }

    override fun onStart() {
        super.onStart()
        // Coming back to the foreground: cancel any scheduled SSE stop and
        // ensure the stream is connected.
        pendingStopJob?.cancel()
        pendingStopJob = null
        sseSyncClient.start()
        // Trigger UnifiedPush registration once we have a session. Safe to call
        // repeatedly — `ensureRegistered` is idempotent.
        if (sessionStore.getAccessToken() != null) {
            runCatching { pushRegistration.ensureRegistered() }
        }
    }

    override fun onStop() {
        super.onStop()
        // Backgrounded: keep the connection alive for [SSE_GRACE_MS] so quick
        // task-switches don't churn the socket; then close it. The fallback
        // 15-minute WorkManager job continues to run.
        pendingStopJob?.cancel()
        pendingStopJob = lifecycleScope.launch {
            delay(SSE_GRACE_MS)
            sseSyncClient.stop()
        }
    }

    companion object {
        private const val SSE_GRACE_MS = 30_000L
        /** Intent extra used by reminder PendingIntents to deep-link to an event. */
        const val EXTRA_EVENT_ID = "event_id"
    }
}

/**
 * Asks for `POST_NOTIFICATIONS` once on first composition on Android 13+.
 * Keeping the request here means the rest of the app does not need to know
 * about the runtime permission model.
 */
@Composable
private fun NotificationPermissionRequest() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { /* Result is best-effort; receiver skips notifications when denied. */ }
    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

@Composable
private fun AppNavHost(navController: NavHostController) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute in bottomItems.map { it.route }

    // Widget Quick-Add (T-C4): when the bus emits, route the user to the
    // calendar screen so the EventEditorDialog can present itself. If the
    // user is still on the login screen the navigation is skipped — the
    // bus retains the request and is consumed once the calendar mounts
    // after a successful login.
    val routeRef = rememberUpdatedState(currentRoute)
    LaunchedEffect(Unit) {
        QuickAddBus.requests.collect {
            val route = routeRef.value
            if (route != null && route != ROUTE_LOGIN && route != ROUTE_CALENDAR) {
                navController.navigate(ROUTE_CALENDAR) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        }
    }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                AppBottomBar(navController, currentRoute)
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = ROUTE_LOGIN,
            modifier = Modifier.padding(padding),
        ) {
            composable(ROUTE_LOGIN) { LoginScreen(navController) }
            composable(ROUTE_CALENDAR) { CalendarScreen(navController) }
            composable(ROUTE_TASKS) { TaskListScreen(navController) }
            composable(ROUTE_NOTIFICATIONS) { NotificationsScreen(navController) }
            composable(ROUTE_PROFILE) { ProfileScreen(navController) }
            composable(ROUTE_EVENT_DETAIL) { backStackEntry ->
                val eventId = backStackEntry.arguments?.getString("eventId").orEmpty()
                EventDetailScreen(navController = navController, eventId = eventId)
            }
        }
    }
}

@Composable
private fun AppBottomBar(navController: NavHostController, currentRoute: String?) {
    val notificationsVm: NotificationsViewModel = hiltViewModel()
    val unread by notificationsVm.unreadCount.collectAsState()

    NavigationBar(containerColor = Color.White, contentColor = TimeTreeGreen) {
        bottomItems.forEach { item ->
            val selected = currentRoute == item.route
            NavigationBarItem(
                selected = selected,
                onClick = {
                    if (currentRoute != item.route) {
                        navController.navigate(item.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                },
                icon = {
                    if (item.route == ROUTE_NOTIFICATIONS && unread > 0) {
                        BadgedBox(badge = {
                            Badge(containerColor = TimeTreeGreen, contentColor = Color.White) {
                                Text(if (unread > 99) "99+" else unread.toString())
                            }
                        }) {
                            Icon(item.icon, contentDescription = item.label)
                        }
                    } else {
                        Icon(item.icon, contentDescription = item.label)
                    }
                },
                label = { Text(item.label) },
            )
        }
    }
}
