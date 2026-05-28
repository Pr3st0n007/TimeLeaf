package com.timeleaf.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.timeleaf.ui.auth.LoginScreen
import com.timeleaf.ui.calendar.CalendarScreen
import com.timeleaf.ui.settings.CalendarDetailScreen
import com.timeleaf.ui.settings.CalendarsScreen
import com.timeleaf.ui.tasks.TaskListScreen
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val navController = rememberNavController()
                    NavHost(navController = navController, startDestination = "login") {
                        composable("login") { LoginScreen(navController) }
                        composable("calendar") { CalendarScreen(navController) }
                        composable("tasks") { TaskListScreen(navController) }
                        composable("calendars") { CalendarsScreen(navController) }
                        composable(
                            route = "calendar_detail/{calendarId}",
                            arguments = listOf(navArgument("calendarId") { type = NavType.StringType }),
                        ) { CalendarDetailScreen(navController) }
                    }
                }
            }
        }
    }
}
