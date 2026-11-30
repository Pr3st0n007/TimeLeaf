package com.timeleaf.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.navigation.*
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.timeleaf.BuildConfig
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.SessionStorageException
import com.timeleaf.data.auth.ThemeMode
import com.timeleaf.data.preferences.UserFormatPrefs
import com.timeleaf.data.preferences.UserPreferencesRepository
import com.timeleaf.data.repository.SyncRepository
import com.timeleaf.data.repository.NotificationRepository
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
import com.timeleaf.ui.notifications.notificationIntentRoute
import com.timeleaf.ui.notifications.notificationTargetRoute
import com.timeleaf.ui.settings.AdminScreen
import com.timeleaf.ui.settings.AppearanceScreen
import com.timeleaf.ui.settings.CalendarDetailScreen
import com.timeleaf.ui.settings.CalendarsScreen
import com.timeleaf.ui.settings.GroupDetailScreen
import com.timeleaf.ui.settings.LocalUserPreferences
import com.timeleaf.ui.settings.PeopleGroupsScreen
import com.timeleaf.ui.settings.PersonDetailScreen
import com.timeleaf.ui.settings.ProfileScreen
import com.timeleaf.ui.settings.PushNotificationsScreen
import com.timeleaf.ui.settings.SettingsScreen
import com.timeleaf.ui.tasks.TaskBoardScreen
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.shared.LocalLogoutNavigationGuard
import com.timeleaf.ui.shared.LogoutNavigationGuard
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
import kotlinx.coroutines.launch
import java.time.Instant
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
    data object PushNotifications : Screen("settings/push-notifications")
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
internal fun eventDetailRoute(
    eventId: String,
    occurrenceStart: String? = null,
    widgetDate: String? = null,
): String = buildString {
    append("event_detail/").append(eventId)
    val query = buildList {
        if (occurrenceStart != null) add("occurrenceStart=${Uri.encode(occurrenceStart)}")
        if (widgetDate != null) add("widgetDate=${Uri.encode(widgetDate)}")
    }
    if (query.isNotEmpty()) append("?").append(query.joinToString("&"))
}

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
            currentRoute?.startsWith("calendar_detail/") == true ||
            currentRoute?.startsWith("event_detail/") == true
    ) {
        padded.consumeWindowInsets(innerPadding)
    } else {
        padded
    }
}

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    private var sessionStorageUnavailable = false
    private val deepLinkRequests = Channel<Intent>(Channel.BUFFERED)
    private val deepLinkRequestFlow = deepLinkRequests.receiveAsFlow()

    // d-d2 app-level integrations. All Hilt singletons; safe to inject here.
    @Inject lateinit var pushRegistration: PushRegistration
    @Inject lateinit var biometricLockController: BiometricLockController
    @Inject lateinit var userPreferencesRepository: UserPreferencesRepository
    @Inject lateinit var syncRepository: SyncRepository
    @Inject lateinit var notificationRepository: NotificationRepository

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val hasSession = try {
            SessionStore.hasSession(this)
        } catch (_: SessionStorageException) {
            sessionStorageUnavailable = true
            setContent {
                TimeLeafTheme {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(stringResource(R.string.session_storage_unavailable))
                            Button(onClick = { recreate() }) {
                                Text(stringResource(R.string.session_storage_retry))
                            }
                        }
                    }
                }
            }
            return
        }
        intent?.let {
            it.putExtra(EXTRA_COLD_START_NAVIGATION, savedInstanceState == null)
            deepLinkRequests.trySend(it)
        }
        
        // Ensure periodic sync is scheduled if the user is logged in.
        if (hasSession) {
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
                            CompositionLocalProvider(
                                LocalUnsavedChangesGuard provides remember { UnsavedChangesGuard() },
                                LocalLogoutNavigationGuard provides remember { LogoutNavigationGuard() },
                            ) {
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
        val logoutNavigationGuard = LocalLogoutNavigationGuard.current
        val unreadNotifications by notificationRepository.observeUnreadCount()
            .collectAsState(initial = 0)
        DeepLinkRequestEffect(navController, deepLinkRequestFlow) { request, controller ->
            handleDeepLink(request, controller, unsavedChangesGuard, logoutNavigationGuard)
        }

        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = navBackStackEntry?.destination?.route
        BackHandler(enabled = logoutNavigationGuard.isBlocked || unsavedChangesGuard.hasUnsavedChanges || unsavedChangesGuard.isSaving) {
            logoutNavigationGuard.requestNavigation {
                unsavedChangesGuard.requestLeave { navController.popBackStack() }
            }
        }
        val showBottomBar = currentRoute !in listOf(
            Screen.Splash.route, Screen.Login.route, Screen.Register.route, Screen.Setup.route,
        ) && !WindowInsets.isImeVisible

        LaunchedEffect(showBottomBar) {
            if (showBottomBar) {
                if (SessionStore.hasSession(context)) {
                    runCatching { pushRegistration.ensureRegistered() }
                }
                try {
                    val user = context.uiDeps().api().getMe().data
                    if (user != null) {
                        val avatarScope = "${SessionStore.serverBaseUrl(
                            context,
                            BuildConfig.API_BASE_URL,
                        ).trimEnd('/')}|${user.id}"
                        userPreferencesRepository.setTimezone(user.timezone, user.useBrowserTimezone)
                        userPreferencesRepository.setAvatarUrl(user.avatarUrl, avatarScope)
                        userPreferencesRepository.setDisplayName(user.displayName)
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
                    BottomNavigationBar(navController, currentRoute, unreadNotifications > 0)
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
                composable(Screen.PushNotifications.route) { PushNotificationsScreen(navController) }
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
                composable(
                    "settings/calendars?notificationId={notificationId}&notificationOwner={notificationOwner}&notificationInvite={notificationInvite}&notificationCalendar={notificationCalendar}&fromInbox={fromInbox}",
                    arguments = listOf(
                        navArgument("notificationId") { type = NavType.StringType; nullable = true; defaultValue = null },
                        navArgument("notificationOwner") { type = NavType.StringType; nullable = true; defaultValue = null },
                        navArgument("notificationInvite") { type = NavType.StringType; nullable = true; defaultValue = null },
                        navArgument("notificationCalendar") { type = NavType.StringType; nullable = true; defaultValue = null },
                        navArgument("fromInbox") { type = NavType.BoolType; defaultValue = false },
                    ),
                ) { entry ->
                    CalendarsScreen(
                        navController = navController,
                        openInviteId = entry.arguments?.getString("notificationInvite"),
                        notificationCalendarId = entry.arguments?.getString("notificationCalendar"),
                        notificationId = entry.arguments?.getString("notificationId"),
                        notificationOwner = entry.arguments?.getString("notificationOwner"),
                        onNotificationOpened = ::markNotificationOpened,
                        onNotificationInviteAccepted = if (entry.arguments?.getString("notificationInvite") != null) {
                            {
                                finishNotificationInviteNavigation(
                                    navController,
                                    fromInbox = entry.arguments?.getBoolean("fromInbox") == true,
                                )
                            }
                        } else {
                            null
                        },
                    )
                }
                composable(Screen.Admin.route) { AdminScreen(navController) }
                composable(
                    route = "calendar_detail/{calendarId}?notificationId={notificationId}&notificationOwner={notificationOwner}",
                    arguments = listOf(
                        navArgument("calendarId") { type = NavType.StringType },
                        navArgument("notificationId") { type = NavType.StringType; nullable = true; defaultValue = null },
                        navArgument("notificationOwner") { type = NavType.StringType; nullable = true; defaultValue = null },
                    ),
                ) { entry ->
                    CalendarDetailScreen(
                        navController,
                        notificationId = entry.arguments?.getString("notificationId"),
                        notificationOwner = entry.arguments?.getString("notificationOwner"),
                        onNotificationOpened = ::markNotificationOpened,
                    )
                }

                // Deep link routes
                composable(
                    "task/{taskId}?notificationId={notificationId}&notificationOwner={notificationOwner}",
                    arguments = listOf(
                        navArgument("taskId") { type = NavType.StringType },
                        navArgument("notificationId") { type = NavType.StringType; nullable = true; defaultValue = null },
                        navArgument("notificationOwner") { type = NavType.StringType; nullable = true; defaultValue = null },
                    ),
                ) { backStackEntry ->
                    TaskBoardScreen(
                        openTaskId = backStackEntry.arguments?.getString("taskId"),
                        notificationId = backStackEntry.arguments?.getString("notificationId"),
                        notificationOwner = backStackEntry.arguments?.getString("notificationOwner"),
                        onNotificationOpened = ::markNotificationOpened,
                    )
                }
                composable(
                    "calendar?date={date}&create={create}&openDay={openDay}&monthView={monthView}",
                    arguments = listOf(
                        navArgument("date") { type = NavType.StringType; nullable = true },
                        navArgument("create") { type = NavType.BoolType; defaultValue = false },
                        navArgument("openDay") { type = NavType.BoolType; defaultValue = false },
                        navArgument("monthView") { type = NavType.BoolType; defaultValue = false },
                    ),
                ) { backStackEntry ->
                    val date = backStackEntry.arguments?.getString("date")
                    CalendarScreen(
                        navController,
                        initialDate = date,
                        createEvent = backStackEntry.arguments?.getBoolean("create") == true,
                        openDayDetails = backStackEntry.arguments?.getBoolean("openDay") == true,
                        forceMonthView = backStackEntry.arguments?.getBoolean("monthView") == true,
                    )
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
                    "event_detail/{eventId}?notificationId={notificationId}&notificationOwner={notificationOwner}&occurrenceStart={occurrenceStart}&widgetDate={widgetDate}",
                    arguments = listOf(
                        navArgument("eventId") { type = NavType.StringType },
                        navArgument("notificationId") { type = NavType.StringType; nullable = true; defaultValue = null },
                        navArgument("notificationOwner") { type = NavType.StringType; nullable = true; defaultValue = null },
                        navArgument("occurrenceStart") { type = NavType.StringType; nullable = true; defaultValue = null },
                        navArgument("widgetDate") { type = NavType.StringType; nullable = true; defaultValue = null },
                    ),
                ) { backStackEntry ->
                    val eventId = backStackEntry.arguments?.getString("eventId").orEmpty()
                    EventDetailScreen(
                        navController = navController,
                        eventId = eventId,
                        notificationId = backStackEntry.arguments?.getString("notificationId"),
                        notificationOwner = backStackEntry.arguments?.getString("notificationOwner"),
                        occurrenceStart = backStackEntry.arguments?.getString("occurrenceStart"),
                        widgetReturnDate = backStackEntry.arguments
                            ?.getString("widgetDate")
                            ?.takeIf(::isIsoDate),
                        onNotificationOpened = ::markNotificationOpened,
                    )
                }
            }
        }
        UnsavedChangesGuardDialog(unsavedChangesGuard)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.putExtra(EXTRA_COLD_START_NAVIGATION, false)
        deepLinkRequests.trySend(intent)
    }

    override fun onStart() {
        super.onStart()
        if (sessionStorageUnavailable) return

        // UnifiedPush registration is idempotent; only attempt with a session.
        if (SessionStore.hasSession(this)) {
            runCatching { pushRegistration.ensureRegistered() }
        }
    }

    private fun handleDeepLink(
        intent: Intent?,
        navController: NavController?,
        guard: UnsavedChangesGuard,
        logoutGuard: LogoutNavigationGuard,
    ) {
        navController ?: return
        intent ?: return
        if (!SessionStore.hasSession(this)) return

        fun navigate(route: String) = logoutGuard.requestNavigation {
            guard.requestLeave {
                navigateExternalTarget(
                    navController,
                    route,
                    coldStart = intent.getBooleanExtra(EXTRA_COLD_START_NAVIGATION, false),
                )
            }
        }
        if (intent.getBooleanExtra(EXTRA_LOCAL_REMINDER, false)) {
            val targetType = intent.getStringExtra(EXTRA_TARGET_TYPE)
            val targetId = intent.getStringExtra(EXTRA_TARGET_ID)
            val route = localReminderRoute(targetType, targetId, intent.getStringExtra(EXTRA_OCCURRENCE_START))
            if (route != null && targetType != null && targetId != null) {
                // A local reminder has no inbox id; opening its item reads the matching inbox entries.
                lifecycleScope.launch { notificationRepository.markTargetRemindersRead(targetType, targetId) }
                navigate(route)
            }
            return
        }
        if (intent.hasExtra(EXTRA_NOTIFICATION_ID)) {
            val notificationType = intent.getStringExtra(EXTRA_NOTIFICATION_TYPE)
            if (notificationType == "invite" || notificationType == "calendar_invite") {
                val notificationId = intent.getStringExtra(EXTRA_NOTIFICATION_ID)
                val ownerUserId = intent.getStringExtra(EXTRA_NOTIFICATION_OWNER)
                val currentUserId = SessionStore.userId(this)
                if (notificationId == null || ownerUserId == null || ownerUserId != currentUserId) {
                    Toast.makeText(this, R.string.notification_target_unavailable, Toast.LENGTH_LONG).show()
                    return
                }
                lifecycleScope.launch {
                    val notification = notificationRepository.resolveForIntent(notificationId, ownerUserId)
                    val route = notification?.let { notificationTargetRoute(it, currentUserId) }
                    if (route != null) navigate(route)
                    else navigate(Screen.Notifications.route)
                }
                return
            }
            val route = notificationIntentRoute(
                notificationId = intent.getStringExtra(EXTRA_NOTIFICATION_ID),
                ownerUserId = intent.getStringExtra(EXTRA_NOTIFICATION_OWNER),
                notificationType = notificationType,
                targetType = intent.getStringExtra(EXTRA_TARGET_TYPE),
                targetId = intent.getStringExtra(EXTRA_TARGET_ID),
                inviteId = intent.getStringExtra(EXTRA_INVITE_ID),
                occurrenceStart = intent.getStringExtra(EXTRA_OCCURRENCE_START),
                currentUserId = SessionStore.userId(this),
            )
            if (route != null) navigate(route)
            else Toast.makeText(this, R.string.notification_target_unavailable, Toast.LENGTH_LONG).show()
            return
        }
        appIntentRoute(intent, LocalDate.now())?.let {
            navigate(it)
            return
        }
        val uri: Uri = intent.data ?: return
        if (uri.scheme != "timeleaf") return

        when (uri.host) {
            "tasks" -> navigate(Screen.Tasks.route)
            "calendar" -> {
                navigate(calendarDeepLinkRoute(uri) ?: Screen.Calendar.route)
            }
            "task" -> {
                uri.pathSegments.firstOrNull()?.takeIf(::isSafeEventId)?.let { taskId ->
                    navigate("task/$taskId")
                }
            }
            "event" -> {
                eventDeepLinkRoute(uri)?.let(::navigate)
            }
        }
    }

    private fun markNotificationOpened(notificationId: String, ownerUserId: String) {
        if (SessionStore.userId(this) != ownerUserId) return
        lifecycleScope.launch { notificationRepository.markRead(notificationId) }
    }

    companion object {
        /** Intent extra used by reminder PendingIntents to deep-link to an event. */
        const val EXTRA_EVENT_ID = "event_id"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
        const val EXTRA_NOTIFICATION_OWNER = "notification_owner"
        const val EXTRA_NOTIFICATION_TYPE = "notification_type"
        const val EXTRA_TARGET_TYPE = "target_type"
        const val EXTRA_TARGET_ID = "target_id"
        const val EXTRA_INVITE_ID = "invite_id"
        const val EXTRA_OCCURRENCE_START = "occurrence_start"
        /** Marks an intent from a locally scheduled reminder, which targets an item without an inbox id. */
        const val EXTRA_LOCAL_REMINDER = "local_reminder"
        internal const val EXTRA_COLD_START_NAVIGATION = "com.timeleaf.extra.COLD_START_NAVIGATION"
    }
}

internal fun externalNavigationRoot(route: String): String = when {
    route == Screen.Tasks.route || route.startsWith("task/") -> Screen.Tasks.route
    route == Screen.Calendars.route || route.startsWith("${Screen.Calendars.route}?") ||
        route.startsWith("calendar_detail/") -> Screen.Calendars.route
    else -> Screen.Calendar.route
}

internal fun navigateExternalTarget(
    navController: NavController,
    route: String,
    coldStart: Boolean,
) {
    if (!coldStart) {
        navController.navigate(route)
        return
    }

    val root = externalNavigationRoot(route)
    navController.navigate(Screen.Calendar.route) {
        popUpTo(0) { inclusive = true }
        launchSingleTop = true
    }
    if (root != Screen.Calendar.route) navController.navigate(root)
    if (route != root) navController.navigate(route)
}

internal fun finishNotificationInviteNavigation(
    navController: NavController,
    fromInbox: Boolean,
) {
    val destination = if (fromInbox) Screen.Notifications.route else Screen.Calendars.route
    val returned = if (fromInbox) {
        navController.popBackStack(Screen.Notifications.route, inclusive = false)
    } else {
        navController.popBackStack()
    }
    if (!returned) {
        navController.navigate(destination) {
            popUpTo(0) { inclusive = true }
        }
    }
}

internal fun selectedBottomNavigationRoute(currentRoute: String?): String? = when {
    currentRoute?.startsWith("settings") == true ||
        currentRoute?.startsWith("calendar_detail/") == true -> Screen.Settings.route
    currentRoute?.startsWith("task/") == true -> Screen.Tasks.route
    currentRoute?.startsWith("calendar") == true ||
        currentRoute?.startsWith("event") == true -> Screen.Calendar.route
    else -> currentRoute
}

internal fun shouldHandleBottomNavigationClick(
    currentRoute: String?,
    destinationRoute: String,
): Boolean {
    if (currentRoute == destinationRoute) return false
    if (destinationRoute != Screen.Settings.route) return true
    if (selectedBottomNavigationRoute(currentRoute) != Screen.Settings.route) return true
    return currentRoute?.startsWith(Screen.Calendars.route) == true ||
        currentRoute?.startsWith("calendar_detail/") == true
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

internal fun localReminderRoute(targetType: String?, targetId: String?, occurrenceStart: String?): String? {
    if (targetId == null || !isSafeEventId(targetId)) return null
    return when (targetType) {
        "event" -> eventDetailRoute(targetId, occurrenceStart?.takeIf(::isIsoInstant))
        "task" -> "task/$targetId"
        else -> null
    }
}

internal fun calendarDeepLinkRoute(uri: Uri): String? {
    val rawDate = uri.getQueryParameter("date") ?: return null
    if (!isIsoDate(rawDate)) return null
    val create = uri.getQueryParameter("create") == "true"
    val openDay = uri.getQueryParameter("openDay") == "true"
    val monthView = uri.getQueryParameter("monthView") == "true"
    return "calendar?date=$rawDate&create=$create&openDay=$openDay&monthView=$monthView"
}

internal fun eventDeepLinkRoute(uri: Uri): String? {
    val eventId = uri.pathSegments.firstOrNull()?.takeIf(::isSafeEventId) ?: return null
    if (uri.getQueryParameter("details") != "true") return "event/$eventId"
    val occurrenceStart = uri.getQueryParameter("occurrenceStart")?.takeIf(::isIsoInstant)
    val widgetDate = uri.getQueryParameter("widgetDate")?.takeIf(::isIsoDate)
    return eventDetailRoute(eventId, occurrenceStart, widgetDate)
}

internal fun navigateBackFromEventDetail(
    navController: NavController,
    widgetReturnDate: String?,
) {
    if (widgetReturnDate == null || !isIsoDate(widgetReturnDate)) {
        navController.popBackStack()
        return
    }
    navController.navigate(
        "calendar?date=$widgetReturnDate&create=false&openDay=false&monthView=true",
    ) {
        popUpTo(0) { inclusive = true }
        launchSingleTop = true
    }
}

/** ISO-8601 calendar date (`YYYY-MM-DD`), strictly validated. */
private fun isIsoDate(value: String): Boolean = runCatching {
    value.length == 10 && LocalDate.parse(value) != null
}.getOrDefault(false)

private fun isIsoInstant(value: String): Boolean = runCatching {
    Instant.parse(value) != null
}.getOrDefault(false)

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
    hasUnreadNotifications: Boolean = false,
) {
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current
    val logoutNavigationGuard = LocalLogoutNavigationGuard.current
    val selectedRoute = selectedBottomNavigationRoute(currentRoute)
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
        val unreadInbox = screen == Screen.Notifications &&
            selectedRoute != Screen.Notifications.route &&
            hasUnreadNotifications
        val unreadDescription = stringResource(R.string.nav_inbox_unread)
        NavigationBarItem(
            modifier = if (unreadInbox) {
                Modifier.semantics { stateDescription = unreadDescription }
            } else {
                Modifier
            },
            selected = selectedRoute == screen.route,
            onClick = {
                if (shouldHandleBottomNavigationClick(currentRoute, screen.route)) {
                    logoutNavigationGuard.requestNavigation {
                        unsavedChangesGuard.requestLeave {
                            navController.navigate(screen.route) {
                                popUpTo(Screen.Calendar.route) { saveState = true }
                                launchSingleTop = true
                                restoreState = screen != Screen.Settings
                            }
                        }
                    }
                }
            },
            icon = {
                BadgedBox(
                    badge = {
                        if (unreadInbox) {
                            Badge(
                                modifier = Modifier
                                    .offset(x = 6.dp, y = (-6).dp)
                                    .size(8.dp)
                                    .testTag("inbox-unread-badge"),
                            )
                        }
                    },
                ) {
                    Icon(
                        icon,
                        contentDescription = null,
                        modifier = Modifier
                            .size(22.dp)
                            .then(
                                if (screen == Screen.Notifications) {
                                    Modifier.testTag("inbox-navigation-icon")
                                } else {
                                    Modifier
                                },
                            ),
                    )
                }
            },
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
