package com.timeleaf.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Notifications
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.timeleaf.ui.auth.LoginScreen
import com.timeleaf.ui.calendar.CalendarScreen
import com.timeleaf.ui.notifications.NotificationsScreen
import com.timeleaf.ui.notifications.NotificationsViewModel
import com.timeleaf.ui.tasks.TaskListScreen
import dagger.hilt.android.AndroidEntryPoint

private const val ROUTE_LOGIN = "login"
private const val ROUTE_CALENDAR = "calendar"
private const val ROUTE_TASKS = "tasks"
private const val ROUTE_NOTIFICATIONS = "notifications"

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
)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val navController = rememberNavController()
                    AppNavHost(navController)
                }
            }
        }
    }
}

@Composable
private fun AppNavHost(navController: NavHostController) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute in bottomItems.map { it.route }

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
