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
import com.timeleaf.ui.notifications.AppLink
import com.timeleaf.ui.notifications.NotificationRouter
import com.timeleaf.ui.notifications.RouteDecision
import com.timeleaf.ui.calendar.parseCalendarLinkTarget
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class DeepLinkRequestEffectTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun intentsAreReadIntoLinksForTheRouter() {
        val today = LocalDate.of(2026, 11, 15)
        fun route(intent: Intent) =
            (NotificationRouter.resolve(intent.toAppLink(), "user-1", today) as? RouteDecision.Open)?.route

        assertEquals("calendar?date=2026-11-15&create=true", route(Intent(QuickAddWidget.ACTION_QUICK_ADD)))
        // Reminder PendingIntents delivered before the inbox existed carry only an event id.
        assertEquals(
            "event_detail/event-123?fromNotification=true",
            route(Intent().putExtra(MainActivity.EXTRA_EVENT_ID, "event-123")),
        )
        assertEquals(null, route(Intent().putExtra(MainActivity.EXTRA_EVENT_ID, "../event")))
        assertEquals(null, route(Intent()))
        assertEquals(
            "calendar?date=2026-11-09&create=false&openDay=true&monthView=true",
            route(Intent(Intent.ACTION_VIEW, "timeleaf://calendar?date=2026-11-09&openDay=true&monthView=true".toUri())),
        )
        assertEquals(
            "event_detail/event-123?occurrenceStart=2026-11-09T08%3A00%3A00Z&widgetDate=2026-11-10",
            route(
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.Builder()
                        .scheme("timeleaf")
                        .authority("event")
                        .appendPath("event-123")
                        .appendQueryParameter("details", "true")
                        .appendQueryParameter("occurrenceStart", "2026-11-09T08:00:00Z")
                        .appendQueryParameter("widgetDate", "2026-11-10")
                        .build(),
                ),
            ),
        )

        val notification = Intent()
            .putExtra(MainActivity.EXTRA_NOTIFICATION_ID, "notification-1")
            .putExtra(MainActivity.EXTRA_NOTIFICATION_OWNER, "user-1")
            .putExtra(MainActivity.EXTRA_NOTIFICATION_TYPE, "reminder")
            .putExtra(MainActivity.EXTRA_TARGET_TYPE, "event")
            .putExtra(MainActivity.EXTRA_TARGET_ID, "event-123")
            .putExtra(MainActivity.EXTRA_EVENT_ID, "event-123")
            .putExtra(MainActivity.EXTRA_OCCURRENCE_START, "2026-11-09T08:00:00Z")
        assertEquals(
            AppLink(
                notificationId = "notification-1",
                notificationOwner = "user-1",
                notificationType = "reminder",
                targetType = "event",
                targetId = "event-123",
                occurrenceStart = "2026-11-09T08:00:00Z",
                legacyEventId = "event-123",
            ),
            notification.toAppLink(),
        )
        val reminder = Intent()
            .putExtra(MainActivity.EXTRA_LOCAL_REMINDER, true)
            .putExtra(MainActivity.EXTRA_TARGET_TYPE, "task")
            .putExtra(MainActivity.EXTRA_TARGET_ID, "task-9")
        assertEquals("task/task-9?fromNotification=true", route(reminder))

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
        assertTrue(launchedFromHistory(Intent().addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)))
        assertEquals(false, launchedFromHistory(Intent()))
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
                val decision = NotificationRouter.resolve(request.toAppLink(), "user-1", LocalDate.of(2026, 11, 15))
                if (decision is RouteDecision.Open) {
                    handled++
                    controller.navigate("event_detail/event-123")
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
