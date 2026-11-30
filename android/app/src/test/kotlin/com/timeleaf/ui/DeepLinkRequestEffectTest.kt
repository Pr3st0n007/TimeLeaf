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
import com.timeleaf.ui.widgets.QuickAddWidget
import com.timeleaf.ui.calendar.parseCalendarLinkTarget
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class DeepLinkRequestEffectTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun widgetAndNotificationIntentsChooseSafeDestinations() {
        val today = LocalDate.of(2026, 11, 15)
        val quickAdd = Intent(QuickAddWidget.ACTION_QUICK_ADD)
        val reminder = Intent().putExtra(MainActivity.EXTRA_EVENT_ID, "event-123")
        val malformed = Intent().putExtra(MainActivity.EXTRA_EVENT_ID, "../event")

        assertEquals("calendar?date=2026-11-15&create=true", appIntentRoute(quickAdd, today))
        assertEquals("event_detail/event-123", appIntentRoute(reminder, today))
        assertEquals(null, appIntentRoute(malformed, today))
        assertEquals(null, appIntentRoute(Intent(), today))
        assertEquals("task/task-9", localReminderRoute("task", "task-9", null))
        assertEquals(
            "event_detail/event-123?occurrenceStart=2026-11-09T08%3A00%3A00Z",
            localReminderRoute("event", "event-123", "2026-11-09T08:00:00Z"),
        )
        assertEquals(null, localReminderRoute("task", "../task", null))
        assertEquals(null, localReminderRoute("calendar", "cal-1", null))
        assertEquals(
            "calendar?date=2026-11-09&create=false&openDay=true&monthView=true",
            calendarDeepLinkRoute(
                "timeleaf://calendar?date=2026-11-09&openDay=true&monthView=true".toUri(),
            ),
        )
        assertEquals(null, calendarDeepLinkRoute("timeleaf://calendar?date=invalid&openDay=true".toUri()))
        assertEquals(
            LocalDate.of(2026, 11, 9),
            parseCalendarLinkTarget(
                initialDate = "2026-11-09",
                createEvent = false,
                openDayDetails = true,
                forceMonthView = true,
            )?.date,
        )
        assertEquals(
            true,
            parseCalendarLinkTarget(
                initialDate = "2026-11-09",
                createEvent = false,
                openDayDetails = true,
                forceMonthView = true,
            )?.openDayDetails,
        )
        assertEquals(
            "event_detail/event-123?occurrenceStart=2026-11-09T08%3A00%3A00Z&widgetDate=2026-11-10",
            eventDeepLinkRoute(
                Uri.Builder()
                    .scheme("timeleaf")
                    .authority("event")
                    .appendPath("event-123")
                    .appendQueryParameter("details", "true")
                    .appendQueryParameter("occurrenceStart", "2026-11-09T08:00:00Z")
                    .appendQueryParameter("widgetDate", "2026-11-10")
                    .build(),
            ),
        )
    }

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

        compose.onNodeWithText("Calendar: 2026-11-09: true: false: false").assertIsDisplayed()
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

        compose.onNodeWithText("Calendar: 2026-11-09: true: false: false").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf(widgetIntent.data), handledUris)
        }
    }

    @Test
    fun notificationRequestWaitsUntilAfterLogin() {
        val requests = Channel<Intent>(Channel.BUFFERED)
        var handled = 0
        lateinit var finishLogin: () -> Unit
        compose.setContent {
            val navController = rememberNavController()
            finishLogin = { navController.navigate(Screen.Calendar.route) }
            NavHost(navController, startDestination = Screen.Login.route) {
                composable(Screen.Login.route) { Text("Login") }
                composable(Screen.Calendar.route) { Text("Calendar home") }
                composable("event_detail/{eventId}") { Text("Event detail") }
            }
            DeepLinkRequestEffect(navController, requests.receiveAsFlow()) { request, controller ->
                val route = appIntentRoute(request, LocalDate.of(2026, 11, 15))
                if (route != null) {
                    handled++
                    controller.navigate(route)
                }
            }
        }
        compose.runOnIdle {
            requests.trySend(Intent().putExtra(MainActivity.EXTRA_EVENT_ID, "event-123"))
            assertEquals(0, handled)
            finishLogin()
        }
        compose.onNodeWithText("Event detail").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, handled) }
    }

    private fun androidx.navigation.NavGraphBuilder.calendarDestination() {
        composable(
            route = "calendar?date={date}&create={create}&openDay={openDay}&monthView={monthView}",
            arguments = listOf(
                navArgument("date") { type = NavType.StringType; nullable = true },
                navArgument("create") { type = NavType.BoolType; defaultValue = false },
                navArgument("openDay") { type = NavType.BoolType; defaultValue = false },
                navArgument("monthView") { type = NavType.BoolType; defaultValue = false },
            ),
        ) { entry ->
            Text(
                "Calendar: ${entry.arguments?.getString("date")}: " +
                    "${entry.arguments?.getBoolean("create")}: " +
                    "${entry.arguments?.getBoolean("openDay")}: " +
                    "${entry.arguments?.getBoolean("monthView")}",
            )
        }
    }
}
