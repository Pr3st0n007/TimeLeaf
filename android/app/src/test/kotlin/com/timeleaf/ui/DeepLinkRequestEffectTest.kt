package com.timeleaf.ui

import android.app.Application
import android.net.Uri
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.core.net.toUri
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class DeepLinkRequestEffectTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun launchRequestWaitsForSplashThenOpensSelectedDateOnce() {
        val requests = Channel<Intent>(Channel.BUFFERED)
        val handledUris = mutableListOf<Uri?>()
        lateinit var navigateToCalendar: () -> Unit

        compose.setContent {
            val navController = rememberNavController()
            navigateToCalendar = {
                navController.navigate(Screen.Calendar.route) {
                    popUpTo(Screen.Splash.route) { inclusive = true }
                }
            }
            NavHost(navController, startDestination = Screen.Splash.route) {
                composable(Screen.Splash.route) { Text("Splash") }
                calendarDestination()
            }
            DeepLinkRequestEffect(navController, requests.receiveAsFlow()) { request, controller ->
                handledUris += request.data
                val date = request.data?.getQueryParameter("date")
                controller.navigate("calendar?date=$date&create=true")
            }
        }

        val widgetIntent = Intent(Intent.ACTION_VIEW, "timeleaf://calendar?date=2026-11-09&create=true".toUri())
        compose.runOnIdle {
            requests.trySend(widgetIntent)
            assertTrue(handledUris.isEmpty())
            navigateToCalendar()
        }

        compose.onNodeWithText("Calendar: 2026-11-09: true").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf(widgetIntent.data), handledUris)
        }
    }

    @Test
    fun activeCalendarHandlesNewIntentOnceAndPreservesSelectedDate() {
        val requests = Channel<Intent>(Channel.BUFFERED)
        val handledUris = mutableListOf<Uri?>()

        compose.setContent {
            val navController = rememberNavController()
            NavHost(navController, startDestination = Screen.Calendar.route) {
                composable(Screen.Calendar.route) { Text("Calendar home") }
                calendarDestination()
            }
            DeepLinkRequestEffect(navController, requests.receiveAsFlow()) { request, controller ->
                handledUris += request.data
                val date = request.data?.getQueryParameter("date")
                controller.navigate("calendar?date=$date&create=true")
            }
        }

        val widgetIntent = Intent(Intent.ACTION_VIEW, "timeleaf://calendar?date=2026-11-09&create=true".toUri())
        compose.runOnIdle { requests.trySend(widgetIntent) }

        compose.onNodeWithText("Calendar: 2026-11-09: true").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf(widgetIntent.data), handledUris)
        }
    }

    private fun androidx.navigation.NavGraphBuilder.calendarDestination() {
        composable(
            route = "calendar?date={date}&create={create}",
            arguments = listOf(
                navArgument("date") { type = NavType.StringType; nullable = true },
                navArgument("create") { type = NavType.BoolType; defaultValue = false },
            ),
        ) { entry ->
            Text("Calendar: ${entry.arguments?.getString("date")}: ${entry.arguments?.getBoolean("create")}")
        }
    }
}
