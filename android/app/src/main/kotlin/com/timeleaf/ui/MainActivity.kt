package com.timeleaf.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.*
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.ThemeMode
import com.timeleaf.ui.auth.LoginScreen
import com.timeleaf.ui.auth.RegisterScreen
import com.timeleaf.ui.auth.SplashScreen
import com.timeleaf.ui.calendar.CalendarScreen
import com.timeleaf.ui.notifications.NotificationsScreen
import com.timeleaf.ui.settings.CalendarDetailScreen
import com.timeleaf.ui.settings.CalendarsScreen
import com.timeleaf.ui.settings.ProfileScreen
import com.timeleaf.ui.settings.SettingsScreen
import com.timeleaf.ui.tasks.TaskBoardScreen
import com.timeleaf.ui.theme.TimeLeafTheme
import dagger.hilt.android.AndroidEntryPoint

sealed class Screen(val route: String) {
    data object Splash : Screen("splash")
    data object Login : Screen("login")
    data object Register : Screen("register")
    data object Calendar : Screen("calendar")
    data object Tasks : Screen("tasks")
    data object Notifications : Screen("notifications")
    data object Settings : Screen("settings")
    data object Profile : Screen("settings/profile")
    data object Calendars : Screen("settings/calendars")
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        setContent {
            val context = LocalContext.current
            var themeMode by remember { mutableStateOf(SessionStore.themeMode(context)) }
            val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            TimeLeafTheme(darkTheme = darkTheme) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val startDestination = remember {
                        if (SessionStore.hasSession(context)) Screen.Splash.route else Screen.Login.route
                    }
                    val navController = rememberNavController()
                    
                    // Handle deep links
                    LaunchedEffect(intent) {
                        handleDeepLink(intent, navController)
                    }
                    
                    val navBackStackEntry by navController.currentBackStackEntryAsState()
                    val currentRoute = navBackStackEntry?.destination?.route
                    val showBottomBar = currentRoute !in listOf(Screen.Splash.route, Screen.Login.route, Screen.Register.route)
                    
                    Scaffold(
                        bottomBar = {
                            if (showBottomBar) {
                                BottomNavigationBar(navController, currentRoute)
                            }
                        }
                    ) { innerPadding ->
                        NavHost(
                            navController = navController,
                            startDestination = startDestination,
                            modifier = Modifier.padding(innerPadding)
                        ) {
                            composable(Screen.Splash.route) { SplashScreen(navController) }
                            composable(Screen.Login.route) { LoginScreen(navController) }
                            composable(Screen.Register.route) { RegisterScreen(navController) }
                            composable(Screen.Calendar.route) { CalendarScreen(navController) }
                            composable(Screen.Tasks.route) { TaskBoardScreen(navController) }
                            composable(Screen.Notifications.route) { NotificationsScreen(navController) }
                            composable(Screen.Settings.route) {
                                SettingsScreen(
                                    navController = navController,
                                    themeMode = themeMode,
                                    onThemeModeChange = {
                                        themeMode = it
                                        SessionStore.setThemeMode(context, it)
                                    },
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
                                "calendar?date={date}",
                                arguments = listOf(navArgument("date") { type = NavType.StringType; nullable = true })
                            ) { backStackEntry ->
                                val date = backStackEntry.arguments?.getString("date")
                                CalendarScreen(navController, initialDate = date)
                            }
                            composable(
                                "event/{eventId}",
                                arguments = listOf(navArgument("eventId") { type = NavType.StringType })
                            ) { backStackEntry ->
                                val eventId = backStackEntry.arguments?.getString("eventId")
                                CalendarScreen(navController, openEventId = eventId)
                            }
                        }
                    }
                }
            }
        }
    }
    
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }
    
    private fun handleDeepLink(intent: Intent?, navController: NavController) {
        val uri: Uri = intent?.data ?: return
        if (uri.scheme != "timeleaf") return

        when (uri.host) {
            "calendar" -> {
                val rawDate = uri.getQueryParameter("date")
                val safeDate = rawDate?.takeIf(::isIsoDate)
                if (safeDate != null) {
                    navController.navigate("calendar?date=$safeDate")
                } else {
                    navController.navigate(Screen.Calendar.route)
                }
            }
            "event" -> {
                // Accept the first path segment only and validate the format to avoid
                // injecting arbitrary content into the nav route.
                val raw = uri.pathSegments.firstOrNull()
                val safeId = raw?.takeIf(::isSafeEventId)
                if (safeId != null) {
                    navController.navigate("event/$safeId")
                }
            }
        }
    }

    /** ISO-8601 calendar date (`YYYY-MM-DD`), strictly validated. */
    private fun isIsoDate(value: String): Boolean = runCatching {
        // Length check guards against extremely long inputs before parsing.
        value.length == 10 && java.time.LocalDate.parse(value) != null
    }.getOrDefault(false)

    /** UUIDs or short slugs: only `[A-Za-z0-9-_]`, max 64 chars. */
    private fun isSafeEventId(value: String): Boolean =
        value.isNotEmpty() && value.length <= 64 && value.all { c ->
            c.isLetterOrDigit() || c == '-' || c == '_'
        }
}

@Composable
fun BottomNavigationBar(
    navController: NavController,
    currentRoute: String?
) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 8.dp
    ) {
        NavigationBarItem(
            selected = currentRoute == Screen.Calendar.route,
            onClick = { navController.navigate(Screen.Calendar.route) { launchSingleTop = true } },
            icon = { Icon(Icons.Default.CalendarMonth, contentDescription = "Calendar") },
            label = { Text("Calendar") },
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.primary,
                selectedTextColor = MaterialTheme.colorScheme.primary,
                indicatorColor = MaterialTheme.colorScheme.primaryContainer
            )
        )
        NavigationBarItem(
            selected = currentRoute == Screen.Tasks.route,
            onClick = { navController.navigate(Screen.Tasks.route) { launchSingleTop = true } },
            icon = { Icon(Icons.Default.CheckCircle, contentDescription = "Tasks") },
            label = { Text("Tasks") },
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.primary,
                selectedTextColor = MaterialTheme.colorScheme.primary,
                indicatorColor = MaterialTheme.colorScheme.primaryContainer
            )
        )
        NavigationBarItem(
            selected = currentRoute == Screen.Notifications.route,
            onClick = { navController.navigate(Screen.Notifications.route) { launchSingleTop = true } },
            icon = {
                BadgedBox(
                    badge = { /* TODO: Show unread count */ }
                ) {
                    Icon(Icons.Default.Notifications, contentDescription = "Notifications")
                }
            },
            label = { Text("Notifications") },
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.primary,
                selectedTextColor = MaterialTheme.colorScheme.primary,
                indicatorColor = MaterialTheme.colorScheme.primaryContainer
            )
        )
        NavigationBarItem(
            selected = currentRoute == Screen.Settings.route,
            onClick = { navController.navigate(Screen.Settings.route) { launchSingleTop = true } },
            icon = { Icon(Icons.Default.Settings, contentDescription = "Settings") },
            label = { Text("Settings") },
            colors = NavigationBarItemDefaults.colors(
                selectedIconColor = MaterialTheme.colorScheme.primary,
                selectedTextColor = MaterialTheme.colorScheme.primary,
                indicatorColor = MaterialTheme.colorScheme.primaryContainer
            )
        )
    }
}

