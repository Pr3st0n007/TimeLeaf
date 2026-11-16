package com.timeleaf.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.navigation.*
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.ThemeMode
import com.timeleaf.data.preferences.UserFormatPrefs
import com.timeleaf.data.preferences.UserPreferencesRepository
import com.timeleaf.data.repository.SyncRepository
import com.timeleaf.push.PushRegistration
import com.timeleaf.ui.auth.BiometricGate
import com.timeleaf.ui.auth.BiometricLockController
import com.timeleaf.ui.auth.LoginScreen
import com.timeleaf.ui.auth.RegisterScreen
import com.timeleaf.ui.auth.SetupScreen
import com.timeleaf.ui.auth.SplashScreen
import com.timeleaf.ui.calendar.CalendarScreen
import com.timeleaf.ui.event.EventDetailScreen
import com.timeleaf.ui.keep.KeepScreen
import com.timeleaf.ui.notifications.NotificationsScreen
import com.timeleaf.ui.settings.AdminScreen
import com.timeleaf.ui.settings.AppearanceScreen
import com.timeleaf.ui.settings.CalendarDetailScreen
import com.timeleaf.ui.settings.CalendarsScreen
import com.timeleaf.ui.settings.GroupDetailScreen
import com.timeleaf.ui.settings.LocalUserPreferences
import com.timeleaf.ui.settings.PeopleGroupsScreen
import com.timeleaf.ui.settings.PersonDetailScreen
import com.timeleaf.ui.settings.ProfileScreen
import com.timeleaf.ui.settings.SettingsScreen
import com.timeleaf.ui.tasks.TaskBoardScreen
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.shared.UnsavedChangesGuard
import com.timeleaf.ui.shared.UnsavedChangesGuardDialog
import com.timeleaf.ui.theme.TimeLeafTheme
import com.timeleaf.ui.widgets.QuickAddWidget
import com.timeleaf.util.AppLanguage
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import java.time.LocalDate
import javax.inject.Inject

sealed class Screen(val route: String) {
    data object Splash : Screen("splash")
    data object Login : Screen("login")
    data object Register : Screen("register")
    data object Setup : Screen("setup")
    data object Calendar : Screen("calendar")
    data object Tasks : Screen("tasks")
    data object Keep : Screen("keep")
    data object Notifications : Screen("notifications")
    data object Settings : Screen("settings")
    data object Profile : Screen("settings/profile")
    data object Appearance : Screen("settings/appearance")
    data object People : Screen("settings/people")
    data object PersonDetail : Screen("settings/people/person/{personId}") {
        fun route(personId: String) = "settings/people/person/$personId"
    }
    data object GroupDetail : Screen("settings/people/group/{groupId}") {
        fun route(groupId: String) = "settings/people/group/$groupId"
    }
    data object Calendars : Screen("settings/calendars")
    data object Admin : Screen("settings/admin")
}

/** Builds a concrete navigation destination for the event-detail screen (T-D1/T-D2). */
internal fun eventDetailRoute(eventId: String): String = "event_detail/$eventId"

private val compactHeaderRoutes = setOf(
    Screen.Tasks.route,
    Screen.Keep.route,
    Screen.Notifications.route,
    Screen.Settings.route,
)

internal fun Modifier.appContentModifier(
    innerPadding: PaddingValues,
    currentRoute: String?,
): Modifier {
    val padded = padding(innerPadding)
    return if (
        currentRoute in compactHeaderRoutes ||
            currentRoute?.startsWith("settings/") == true ||
            currentRoute?.startsWith("calendar_detail/") == true
    ) {
        padded.consumeWindowInsets(innerPadding)
    } else {
        padded
    }
}

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    private val deepLinkRequests = Channel<Intent>(Channel.BUFFERED)
    private val deepLinkRequestFlow = deepLinkRequests.receiveAsFlow()

    // d-d2 app-level integrations. All Hilt singletons; safe to inject here.
    @Inject lateinit var pushRegistration: PushRegistration
    @Inject lateinit var biometricLockController: BiometricLockController
    @Inject lateinit var userPreferencesRepository: UserPreferencesRepository
    @Inject lateinit var syncRepository: SyncRepository

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent?.let(deepLinkRequests::trySend)
        
        // Ensure periodic sync is scheduled if the user is logged in.
        if (SessionStore.hasSession(this)) {
            syncRepository.schedulePeriodicSync()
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
                    AppPermissionRequest()
                    CompositionLocalProvider(LocalUserPreferences provides prefs) {
                        BiometricGate(biometricLockController) {
                            CompositionLocalProvider(LocalUnsavedChangesGuard provides remember { UnsavedChangesGuard() }) {
                                AppContent(
                                    themeMode = themeMode,
                                    onThemeModeChange = { themeMode = it },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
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
        val unsavedChangesGuard = LocalUnsavedChangesGuard.current
        DeepLinkRequestEffect(navController, deepLinkRequestFlow) { request, controller ->
            handleDeepLink(request, controller, unsavedChangesGuard)
        }

        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = navBackStackEntry?.destination?.route
        BackHandler(enabled = unsavedChangesGuard.hasUnsavedChanges || unsavedChangesGuard.isSaving) {
            unsavedChangesGuard.requestLeave { navController.popBackStack() }
        }
        val showBottomBar = currentRoute !in listOf(
            Screen.Splash.route, Screen.Login.route, Screen.Register.route, Screen.Setup.route,
        ) && !WindowInsets.isImeVisible

        LaunchedEffect(showBottomBar) {
            if (showBottomBar) {
                try {
                    val user = context.uiDeps().api().getMe().data
                    if (user != null) {
                        userPreferencesRepository.setTimezone(user.timezone, user.useBrowserTimezone)
                        SessionStore.setIsAdmin(context, user.isAdmin)
                        SessionStore.setDefaultCalendarIds(context, user.defaultEventCalendarId, user.defaultTaskCalendarId)
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                }
            }
        }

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
                modifier = Modifier.appContentModifier(innerPadding, currentRoute),
            ) {
                composable(Screen.Splash.route) { SplashScreen(navController) }
                composable(Screen.Login.route) { LoginScreen(navController) }
                composable(Screen.Register.route) { RegisterScreen(navController) }
                composable(Screen.Setup.route) { SetupScreen(navController) }
                composable(Screen.Calendar.route) { CalendarScreen(navController) }
                composable(Screen.Tasks.route) { TaskBoardScreen() }
                composable(Screen.Keep.route) { KeepScreen() }
                composable(Screen.Notifications.route) { NotificationsScreen(navController) }
                composable(Screen.Settings.route) {
                    SettingsScreen(navController = navController, themeMode = themeMode)
                }
                composable(Screen.Profile.route) { ProfileScreen(navController) }
                composable(Screen.Appearance.route) {
                    AppearanceScreen(navController = navController, themeMode = themeMode, onThemeModeChange = onThemeModeChange)
                }
                composable(Screen.People.route) { PeopleGroupsScreen(navController) }
                composable(
                    route = Screen.PersonDetail.route,
                    arguments = listOf(navArgument("personId") { type = NavType.StringType }),
                ) { backStackEntry ->
                    PersonDetailScreen(navController, backStackEntry.arguments?.getString("personId").orEmpty())
                }
                composable(
                    route = Screen.GroupDetail.route,
                    arguments = listOf(navArgument("groupId") { type = NavType.StringType }),
                ) { backStackEntry ->
                    GroupDetailScreen(navController, backStackEntry.arguments?.getString("groupId").orEmpty())
                }
                composable(Screen.Calendars.route) { CalendarsScreen(navController) }
                composable(Screen.Admin.route) { AdminScreen(navController) }
                composable(
                    route = "calendar_detail/{calendarId}",
                    arguments = listOf(navArgument("calendarId") { type = NavType.StringType }),
                ) { CalendarDetailScreen(navController) }

                // Deep link routes
                composable(
                    "task/{taskId}",
                    arguments = listOf(navArgument("taskId") { type = NavType.StringType }),
                ) { backStackEntry ->
                    TaskBoardScreen(openTaskId = backStackEntry.arguments?.getString("taskId"))
                }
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
        UnsavedChangesGuardDialog(unsavedChangesGuard)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        deepLinkRequests.trySend(intent)
    }

    override fun onStart() {
        super.onStart()

        // UnifiedPush registration is idempotent; only attempt with a session.
        if (SessionStore.hasSession(this)) {
            runCatching { pushRegistration.ensureRegistered() }
        }
    }

    private fun handleDeepLink(intent: Intent?, navController: NavController?, guard: UnsavedChangesGuard) {
        navController ?: return
        intent ?: return
        if (!SessionStore.hasSession(this)) return

        fun navigate(route: String) = guard.requestLeave { navController.navigate(route) }
        appIntentRoute(intent, LocalDate.now())?.let {
            navigate(it)
            return
        }
        val uri: Uri = intent.data ?: return
        if (uri.scheme != "timeleaf") return

        when (uri.host) {
            "tasks" -> navigate(Screen.Tasks.route)
            "calendar" -> {
                val rawDate = uri.getQueryParameter("date")
                val safeDate = rawDate?.takeIf(::isIsoDate)
                if (safeDate != null) {
                    val create = uri.getQueryParameter("create") == "true"
                    navigate("calendar?date=$safeDate&create=$create")
                } else {
                    navigate(Screen.Calendar.route)
                }
            }
            "task" -> {
                uri.pathSegments.firstOrNull()?.takeIf(::isSafeEventId)?.let { taskId ->
                    navigate("task/$taskId")
                }
            }
            "event" -> {
                val raw = uri.pathSegments.firstOrNull()
                val safeId = raw?.takeIf(::isSafeEventId)
                if (safeId != null) {
                    navigate(if (uri.getQueryParameter("details") == "true") eventDetailRoute(safeId) else "event/$safeId")
                }
            }
        }
    }

    /** ISO-8601 calendar date (`YYYY-MM-DD`), strictly validated. */
    private fun isIsoDate(value: String): Boolean = runCatching {
        value.length == 10 && LocalDate.parse(value) != null
    }.getOrDefault(false)

    companion object {
        /** Intent extra used by reminder PendingIntents to deep-link to an event. */
        const val EXTRA_EVENT_ID = "event_id"
    }
}

internal fun appIntentRoute(intent: Intent, today: LocalDate): String? {
    if (intent.action == QuickAddWidget.ACTION_QUICK_ADD) {
        return "calendar?date=$today&create=true"
    }
    val eventId = intent.getStringExtra(MainActivity.EXTRA_EVENT_ID) ?: return null
    if (!isSafeEventId(eventId)) {
        android.util.Log.w("MainActivity", "Ignoring invalid event ID in app intent")
        return null
    }
    return eventDetailRoute(eventId)
}

/** UUIDs or short slugs, maximum 64 characters. */
private fun isSafeEventId(value: String): Boolean =
    value.isNotEmpty() && value.length <= 64 && value.all { c ->
        c.isLetterOrDigit() || c == '-' || c == '_'
    }

@Composable
internal fun DeepLinkRequestEffect(
    navController: NavController,
    requests: Flow<Intent>,
    handleRequest: (Intent, NavController) -> Unit,
) {
    LaunchedEffect(navController, requests) {
        requests.collect { request ->
            navController.currentBackStackEntryFlow.first {
                it.destination.route !in setOf(
                    Screen.Splash.route,
                    Screen.Login.route,
                    Screen.Register.route,
                    Screen.Setup.route,
                )
            }
            handleRequest(request, navController)
        }
    }
}

@Composable
private fun AppPermissionRequest() {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { }
    LaunchedEffect(Unit) {
        val permissions = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (Build.VERSION.SDK_INT >= 37) {
                add(Manifest.permission.ACCESS_LOCAL_NETWORK)
            }
        }.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (permissions.isNotEmpty()) launcher.launch(permissions.toTypedArray())
    }
}

@Composable
fun BottomNavigationBar(
    navController: NavController,
    currentRoute: String?,
) {
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current
    val selectedRoute = when {
        currentRoute?.startsWith("settings") == true || currentRoute?.startsWith("calendar_detail/") == true -> Screen.Settings.route
        currentRoute?.startsWith("calendar") == true || currentRoute?.startsWith("event") == true -> Screen.Calendar.route
        else -> currentRoute
    }
    val destinations = listOf(
        Triple(Screen.Calendar, stringResource(R.string.nav_calendar), if (selectedRoute == Screen.Calendar.route) Icons.Filled.CalendarMonth else Icons.Outlined.CalendarMonth),
        Triple(Screen.Tasks, stringResource(R.string.nav_tasks), if (selectedRoute == Screen.Tasks.route) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle),
        Triple(Screen.Keep, stringResource(R.string.nav_notes), Icons.AutoMirrored.Filled.StickyNote2),
        Triple(Screen.Notifications, stringResource(R.string.nav_inbox), if (selectedRoute == Screen.Notifications.route) Icons.Filled.Notifications else Icons.Outlined.Notifications),
        Triple(Screen.Settings, stringResource(R.string.nav_settings), if (selectedRoute == Screen.Settings.route) Icons.Filled.Settings else Icons.Outlined.Settings),
    )
    Column {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
    ) {
        destinations.forEach { (screen, label, icon) ->
        NavigationBarItem(
            selected = selectedRoute == screen.route,
            onClick = {
                val isSettingsSubpage = screen == Screen.Settings && selectedRoute == Screen.Settings.route
                if (currentRoute != screen.route && !isSettingsSubpage) {
                    unsavedChangesGuard.requestLeave {
                        navController.navigate(screen.route) {
                            popUpTo(Screen.Calendar.route) { saveState = true }
                            launchSingleTop = true
                            restoreState = screen != Screen.Settings
                        }
                    }
                }
            },
            icon = { Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp)) },
            label = {
                Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.primary,
                selectedTextColor = MaterialTheme.colorScheme.primary,
                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        )
        }
    }
    }
}
