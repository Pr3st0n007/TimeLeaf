package com.timeleaf.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.navigation.*
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.ThemeMode
import com.timeleaf.data.preferences.UserFormatPrefs
import com.timeleaf.data.preferences.UserPreferencesRepository
import com.timeleaf.data.repository.SyncRepository
import com.timeleaf.data.sync.SseService
import com.timeleaf.push.PushRegistration
import com.timeleaf.ui.auth.BiometricGate
import com.timeleaf.ui.auth.BiometricLockController
import com.timeleaf.ui.auth.LoginScreen
import com.timeleaf.ui.auth.RegisterScreen
import com.timeleaf.ui.auth.SplashScreen
import com.timeleaf.ui.calendar.CalendarScreen
import com.timeleaf.ui.event.EventDetailScreen
import com.timeleaf.ui.keep.KeepScreen
import com.timeleaf.ui.notifications.NotificationsScreen
import com.timeleaf.ui.settings.CalendarDetailScreen
import com.timeleaf.ui.settings.CalendarsScreen
import com.timeleaf.ui.settings.LocalUserPreferences
import com.timeleaf.ui.settings.ProfileScreen
import com.timeleaf.ui.settings.SettingsScreen
import com.timeleaf.ui.tasks.TaskBoardScreen
import com.timeleaf.ui.theme.TimeLeafTheme
import com.timeleaf.ui.widgets.QuickAddWidget
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed class Screen(val route: String) {
    data object Splash : Screen("splash")
    data object Login : Screen("login")
    data object Register : Screen("register")
    data object Calendar : Screen("calendar")
    data object Tasks : Screen("tasks")
    data object Keep : Screen("keep")
    data object Notifications : Screen("notifications")
    data object Settings : Screen("settings")
    data object Profile : Screen("settings/profile")
    data object Calendars : Screen("settings/calendars")
}

/** Builds a concrete navigation destination for the event-detail screen (T-D1/T-D2). */
internal fun eventDetailRoute(eventId: String): String = "event_detail/$eventId"

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    // d-d2 app-level integrations. All Hilt singletons; safe to inject here.
    @Inject lateinit var pushRegistration: PushRegistration
    @Inject lateinit var biometricLockController: BiometricLockController
    @Inject lateinit var userPreferencesRepository: UserPreferencesRepository
    @Inject lateinit var syncRepository: SyncRepository

    private var pendingStopJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Forward QuickAdd / reminder intent extras onto the in-app buses.
        handleAppIntent(intent)
        
        // Ensure periodic sync is scheduled if the user is logged in.
        if (SessionStore.hasSession(this)) {
            syncRepository.schedulePeriodicSync()
            lifecycleScope.launch {
                runCatching { syncRepository.pullAll(force = false) }
            }
        }

        setContent {
            val context = LocalContext.current
            var themeMode by remember { mutableStateOf(SessionStore.themeMode(context)) }
            val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            val prefs by userPreferencesRepository.prefsFlow
                .collectAsState(initial = UserFormatPrefs.DEFAULT)
            TimeLeafTheme(darkTheme = darkTheme) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    NotificationPermissionRequest()
                    CompositionLocalProvider(LocalUserPreferences provides prefs) {
                        BiometricGate(biometricLockController) {
                            AppContent(
                                themeMode = themeMode,
                                onThemeModeChange = {
                                    themeMode = it
                                    SessionStore.setThemeMode(context, it)
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    // Bridge so onNewIntent can reach the active NavController for URI deep links.
    private var currentNavController: NavController? = null

    @Composable
    private fun AppContent(
        themeMode: ThemeMode,
        onThemeModeChange: (ThemeMode) -> Unit,
    ) {
        val context = LocalContext.current
        val startDestination = remember {
            if (SessionStore.hasSession(context)) Screen.Splash.route else Screen.Login.route
        }
        val navController = rememberNavController()
        SideEffect { currentNavController = navController }

        // Handle URI deep links delivered through the launch intent.
        LaunchedEffect(intent) {
            handleDeepLink(intent, navController)
        }

        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = navBackStackEntry?.destination?.route
        val showBottomBar = currentRoute !in listOf(
            Screen.Splash.route, Screen.Login.route, Screen.Register.route,
        )

        Scaffold(
            bottomBar = {
                if (showBottomBar) {
                    BottomNavigationBar(navController, currentRoute)
                }
            },
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = startDestination,
                modifier = Modifier.padding(innerPadding),
            ) {
                composable(Screen.Splash.route) { SplashScreen(navController) }
                composable(Screen.Login.route) { LoginScreen(navController) }
                composable(Screen.Register.route) { RegisterScreen(navController) }
                composable(Screen.Calendar.route) { CalendarScreen(navController) }
                composable(Screen.Tasks.route) { TaskBoardScreen(navController) }
                composable(Screen.Keep.route) { KeepScreen(navController) }
                composable(Screen.Notifications.route) { NotificationsScreen(navController) }
                composable(Screen.Settings.route) {
                    SettingsScreen(
                        navController = navController,
                        themeMode = themeMode,
                        onThemeModeChange = onThemeModeChange,
                    )
                }
                composable(Screen.Profile.route) { ProfileScreen(navController) }
                composable(Screen.Calendars.route) { CalendarsScreen(navController) }
                composable(
                    route = "calendar_detail/{calendarId}",
                    arguments = listOf(navArgument("calendarId") { type = NavType.StringType }),
                ) { CalendarDetailScreen(navController) }

                // Deep link routes
                composable(
                    "calendar?date={date}&create={create}",
                    arguments = listOf(
                        navArgument("date") { type = NavType.StringType; nullable = true },
                        navArgument("create") { type = NavType.BoolType; defaultValue = false },
                    ),
                ) { backStackEntry ->
                    val date = backStackEntry.arguments?.getString("date")
                    CalendarScreen(navController, initialDate = date,
                        createEvent = backStackEntry.arguments?.getBoolean("create") == true)
                }
                composable(
                    "event/{eventId}",
                    arguments = listOf(navArgument("eventId") { type = NavType.StringType }),
                ) { backStackEntry ->
                    val eventId = backStackEntry.arguments?.getString("eventId")
                    CalendarScreen(navController, openEventId = eventId)
                }
                // Event detail (comments + reactions, T-D1 / T-D2)
                composable(
                    "event_detail/{eventId}",
                    arguments = listOf(navArgument("eventId") { type = NavType.StringType }),
                ) { backStackEntry ->
                    val eventId = backStackEntry.arguments?.getString("eventId").orEmpty()
                    EventDetailScreen(navController = navController, eventId = eventId)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAppIntent(intent)
        handleDeepLink(intent, currentNavController)
    }

    override fun onStart() {
        super.onStart()
        // Foreground: ensure the SSE service is running.
        pendingStopJob?.cancel()
        pendingStopJob = null
        if (SessionStore.hasSession(this)) {
            SseService.start(this)
        }
        
        // UnifiedPush registration is idempotent; only attempt with a session.
        if (SessionStore.hasSession(this)) {
            runCatching { pushRegistration.ensureRegistered() }
        }
    }

    override fun onStop() {
        super.onStop()
        // Backgrounded: keep SSE service running briefly so quick task-switches don't
        // churn the socket, then close it. The fallback WorkManager job remains.
        pendingStopJob?.cancel()
        pendingStopJob = lifecycleScope.launch {
            delay(SSE_GRACE_MS)
            runCatching { SseService.stop(this@MainActivity) }
        }
    }

    /**
     * Handles QuickAdd widget taps and reminder PendingIntents by republishing
     * them onto the in-app buses ([QuickAddBus] / [DeepLinkBus]).
     */
    private fun handleAppIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == QuickAddWidget.ACTION_QUICK_ADD) {
            QuickAddBus.requestQuickAdd()
            return
        }
        intent.getStringExtra(EXTRA_EVENT_ID)?.let { DeepLinkBus.requestOpenEvent(it) }
    }

    private fun handleDeepLink(intent: Intent?, navController: NavController?) {
        navController ?: return
        val uri: Uri = intent?.data ?: return
        if (uri.scheme != "timeleaf") return
        if (!SessionStore.hasSession(this)) return

        when (uri.host) {
            "calendar" -> {
                val rawDate = uri.getQueryParameter("date")
                val safeDate = rawDate?.takeIf(::isIsoDate)
                if (safeDate != null) {
                    val create = uri.getQueryParameter("create") == "true"
                    navController.navigate("calendar?date=$safeDate&create=$create")
                } else {
                    navController.navigate(Screen.Calendar.route)
                }
            }
            "event" -> {
                val raw = uri.pathSegments.firstOrNull()
                val safeId = raw?.takeIf(::isSafeEventId)
                if (safeId != null) {
                    navController.navigate(if (uri.getQueryParameter("details") == "true") eventDetailRoute(safeId) else "event/$safeId")
                }
            }
        }
    }

    /** ISO-8601 calendar date (`YYYY-MM-DD`), strictly validated. */
    private fun isIsoDate(value: String): Boolean = runCatching {
        value.length == 10 && java.time.LocalDate.parse(value) != null
    }.getOrDefault(false)

    /** UUIDs or short slugs: only `[A-Za-z0-9-_]`, max 64 chars. */
    private fun isSafeEventId(value: String): Boolean =
        value.isNotEmpty() && value.length <= 64 && value.all { c ->
            c.isLetterOrDigit() || c == '-' || c == '_'
        }

    companion object {
        private const val SSE_GRACE_MS = 10_000L  // 10 seconds grace period before stopping service
        /** Intent extra used by reminder PendingIntents to deep-link to an event. */
        const val EXTRA_EVENT_ID = "event_id"
    }
}

/**
 * Asks for `POST_NOTIFICATIONS` once on first composition on Android 13+.
 */
@Composable
private fun NotificationPermissionRequest() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { /* best-effort; receiver skips notifications when denied. */ }
    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

@Composable
fun BottomNavigationBar(
    navController: NavController,
    currentRoute: String?,
) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 8.dp,
    ) {
        NavigationBarItem(
            selected = currentRoute == Screen.Calendar.route,
            onClick = { navController.navigate(Screen.Calendar.route) { launchSingleTop = true } },
            icon = { Icon(Icons.Default.CalendarMonth, contentDescription = "Calendar") },
            label = { Text("Calendar") },
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.primary,
                selectedTextColor = MaterialTheme.colorScheme.primary,
                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
            ),
        )
        NavigationBarItem(
            selected = currentRoute == Screen.Tasks.route,
            onClick = { navController.navigate(Screen.Tasks.route) { launchSingleTop = true } },
            icon = { Icon(Icons.Default.CheckCircle, contentDescription = "Tasks") },
            label = { Text("Tasks") },
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.primary,
                selectedTextColor = MaterialTheme.colorScheme.primary,
                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
            ),
        )
        NavigationBarItem(
            selected = currentRoute == Screen.Keep.route,
            onClick = { navController.navigate(Screen.Keep.route) { launchSingleTop = true } },
            icon = { Icon(Icons.AutoMirrored.Filled.StickyNote2, contentDescription = "Keep") },
            label = { Text("Keep") },
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.primary,
                selectedTextColor = MaterialTheme.colorScheme.primary,
                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
            ),
        )
        NavigationBarItem(
            selected = currentRoute == Screen.Notifications.route,
            onClick = { navController.navigate(Screen.Notifications.route) { launchSingleTop = true } },
            icon = {
                BadgedBox(badge = { /* unread count badge handled in NotificationsScreen */ }) {
                    Icon(Icons.Default.Notifications, contentDescription = "Notifications")
                }
            },
            label = { Text("Notifications") },
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.primary,
                selectedTextColor = MaterialTheme.colorScheme.primary,
                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
            ),
        )
        NavigationBarItem(
            selected = currentRoute == Screen.Settings.route,
            onClick = { navController.navigate(Screen.Settings.route) { launchSingleTop = true } },
            icon = { Icon(Icons.Default.Settings, contentDescription = "Settings") },
            label = { Text("Settings") },
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.primary,
                selectedTextColor = MaterialTheme.colorScheme.primary,
                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
            ),
        )
    }
}
