package com.timeleaf.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.timeleaf.R
import com.timeleaf.ui.event.EventDetailSystemBackHandler
import com.timeleaf.ui.notifications.InboxNotice
import com.timeleaf.ui.notifications.RouteDecision
import com.timeleaf.ui.theme.TimeLeafTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val WIDGET_DATE = "2026-11-09"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotificationNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navigation: NavHostController

    private fun showNavigationGraph() {
        compose.setContent {
            TimeLeafTheme(darkTheme = false) {
                val controller = rememberNavController()
                navigation = controller
                val entry by controller.currentBackStackEntryAsState()
                Scaffold(bottomBar = { BottomNavigationBar(controller, entry?.destination?.route) }) { padding ->
                    NavHost(
                        controller,
                        startDestination = Screen.Calendar.route,
                        modifier = Modifier.padding(padding),
                    ) {
                        composable(Screen.Calendar.route) { Text("Calendar root") }
                        composable(
                            "calendar?date={date}&create={create}&openDay={openDay}&monthView={monthView}",
                            arguments = listOf(
                                navArgument("date") { type = NavType.StringType; nullable = true },
                                navArgument("create") { type = NavType.BoolType; defaultValue = false },
                                navArgument("openDay") { type = NavType.BoolType; defaultValue = false },
                                navArgument("monthView") { type = NavType.BoolType; defaultValue = false },
                            ),
                        ) { entry ->
                            Text(
                                "Calendar date: ${entry.arguments?.getString("date")} " +
                                    "month=${entry.arguments?.getBoolean("monthView")} " +
                                    "day=${entry.arguments?.getBoolean("openDay")}",
                            )
                        }
                        composable(Screen.Tasks.route) { Text("Tasks root") }
                        composable(Screen.Notifications.route) { Text("Inbox root") }
                        composable(Screen.Settings.route) { Text("Settings root") }
                        composable(Screen.Calendars.route) { Text("Calendars root") }
                        composable(Screen.Profile.route) { Text("Profile settings") }
                        composable(
                            "event_detail/{eventId}?widgetDate={widgetDate}",
                            arguments = listOf(
                                navArgument("eventId") { type = NavType.StringType },
                                navArgument("widgetDate") {
                                    type = NavType.StringType
                                    nullable = true
                                    defaultValue = null
                                },
                            ),
                        ) { entry ->
                            val widgetDate = entry.arguments?.getString("widgetDate")
                            val back = { navigateBackFromEventDetail(controller, widgetDate) }
                            EventDetailSystemBackHandler(widgetDate, back)
                            Text("Event target")
                            TextButton(onClick = back) { Text("Event app back") }
                        }
                        composable("task/{taskId}") { Text("Task target") }
                        composable("calendar_detail/{calendarId}") { Text("Calendar target") }
                        composable("${Screen.Calendars.route}?notificationInvite={inviteId}") {
                            Text("Invitation target")
                        }
                    }
                }
            }
        }
    }

    @Test
    fun affectedSelectedTabsLeaveDetailDestinationsWithoutAddingLoops() {
        showNavigationGraph()

        compose.runOnIdle {
            navigation.navigate(Screen.Notifications.route)
            navigation.navigate("event_detail/event-1")
        }
        compose.onNodeWithText("Event target").assertIsDisplayed()
        compose.onNode(hasText(compose.activity.getString(R.string.nav_calendar)) and hasClickAction()).performClick()
        compose.runOnIdle { assertEquals(Screen.Calendar.route, navigation.currentDestination?.route) }
        compose.onNodeWithText("Calendar root").assertIsDisplayed()
        compose.runOnIdle { assertNull(navigation.previousBackStackEntry) }

        compose.runOnIdle {
            navigation.navigate(Screen.Notifications.route)
            navigation.navigate("task/task-1")
        }
        compose.onNodeWithText("Task target").assertIsDisplayed()
        compose.onNode(hasText(compose.activity.getString(R.string.nav_tasks)) and hasClickAction()).assertIsSelected()
        compose.onNode(hasText(compose.activity.getString(R.string.nav_tasks)) and hasClickAction()).performClick()
        compose.runOnIdle { assertEquals(Screen.Tasks.route, navigation.currentDestination?.route) }
        compose.onNodeWithText("Tasks root").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(navigation.popBackStack())
            assertEquals(Screen.Calendar.route, navigation.currentDestination?.route)
        }

        compose.runOnIdle {
            navigation.navigate(Screen.Settings.route)
            navigation.navigate("${Screen.Calendars.route}?notificationInvite=invite-1")
        }
        compose.onNode(hasText(compose.activity.getString(R.string.nav_settings)) and hasClickAction()).performClick()
        compose.onNodeWithText("Settings root").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(Screen.Settings.route, navigation.currentDestination?.route)
            assertTrue(navigation.popBackStack())
        }
        compose.onNodeWithText("Calendar root").assertIsDisplayed()
    }

    @Test
    fun taskAndCalendarTabsRecognizeDetailRoutesButOtherSettingsSubpagesKeepTheirBehavior() {
        assertEquals(Screen.Tasks.route, selectedBottomNavigationRoute("task/task-1"))
        assertEquals(Screen.Calendar.route, selectedBottomNavigationRoute("event/event-1"))
        assertTrue(shouldHandleBottomNavigationClick("task/task-1", Screen.Tasks.route))
        assertTrue(shouldHandleBottomNavigationClick("${Screen.Calendars.route}?notificationInvite=invite-1", Screen.Settings.route))
        assertTrue(shouldHandleBottomNavigationClick("calendar_detail/calendar-1", Screen.Settings.route))
        assertFalse(shouldHandleBottomNavigationClick(Screen.Profile.route, Screen.Settings.route))
    }

    @Test
    fun warmExternalTargetReturnsToPreviousAppState() {
        showNavigationGraph()
        compose.runOnIdle {
            navigation.navigate(Screen.Settings.route)
            navigateExternalTarget(navigation, "task/task-1", coldStart = false)
        }
        compose.onNodeWithText("Task target").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(navigation.popBackStack())
            assertEquals(Screen.Settings.route, navigation.currentDestination?.route)
        }
    }

    @Test
    fun coldExternalTargetsReceiveTheirAppropriateMainScreenFallback() {
        assertEquals(Screen.Calendar.route, externalNavigationRoot("event_detail/event-1"))
        assertEquals(Screen.Tasks.route, externalNavigationRoot("task/task-1"))
        assertEquals(Screen.Calendars.route, externalNavigationRoot("calendar_detail/calendar-1"))
        assertEquals(
            Screen.Calendars.route,
            externalNavigationRoot("${Screen.Calendars.route}?notificationInvite=invite-1"),
        )

        showNavigationGraph()
        compose.runOnIdle {
            navigation.navigate(Screen.Notifications.route)
            navigateExternalTarget(navigation, "task/task-1", coldStart = true)
        }
        compose.onNodeWithText("Task target").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(navigation.popBackStack())
            assertEquals(Screen.Tasks.route, navigation.currentDestination?.route)
            assertTrue(navigation.popBackStack())
            assertEquals(Screen.Calendar.route, navigation.currentDestination?.route)
            assertFalse(navigation.popBackStack())
        }
    }

    @Test
    fun widgetEventAppBackReturnsToItsSelectedDayWhenWarmAndColdStarting() {
        showNavigationGraph()
        val route = eventDetailRoute("event-1", widgetDate = WIDGET_DATE)

        compose.runOnIdle {
            navigation.navigate(Screen.Settings.route)
            navigateExternalTarget(navigation, route, coldStart = false)
        }
        compose.onNodeWithText("Event app back").performClick()
        assertWidgetCalendarReturn()

        compose.runOnIdle {
            navigation.navigate(Screen.Tasks.route)
            navigateExternalTarget(navigation, route, coldStart = true)
        }
        compose.onNodeWithText("Event app back").performClick()
        assertWidgetCalendarReturn()
    }

    @Test
    fun widgetEventSystemBackReturnsToItsSelectedDayWhenWarmAndColdStarting() {
        showNavigationGraph()
        val route = eventDetailRoute("event-1", widgetDate = WIDGET_DATE)

        compose.runOnIdle {
            navigation.navigate(Screen.Settings.route)
            navigateExternalTarget(navigation, route, coldStart = false)
        }
        compose.onNodeWithText("Event target").assertIsDisplayed()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertWidgetCalendarReturn()

        compose.runOnIdle {
            navigation.navigate(Screen.Tasks.route)
            navigateExternalTarget(navigation, route, coldStart = true)
        }
        compose.onNodeWithText("Event target").assertIsDisplayed()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertWidgetCalendarReturn()
    }

    private fun assertWidgetCalendarReturn() {
        compose.onNodeWithText(
            "Calendar date: $WIDGET_DATE month=true day=false",
        ).assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(WIDGET_DATE, navigation.currentBackStackEntry?.arguments?.getString("date"))
            assertEquals(true, navigation.currentBackStackEntry?.arguments?.getBoolean("monthView"))
            assertEquals(false, navigation.currentBackStackEntry?.arguments?.getBoolean("openDay"))
            assertFalse(navigation.popBackStack())
        }
    }

    @Test
    fun notificationTargetsOpenAboveTheInboxIdenticallyWhenWarmAndColdStarting() {
        showNavigationGraph()
        val open = RouteDecision.Open("task/task-1", viaInbox = true)

        listOf(false, true).forEach { coldStart ->
            compose.runOnIdle {
                if (!coldStart) {
                    navigation.navigate(Screen.Settings.route)
                    navigation.navigate(Screen.Profile.route)
                }
                navigateRouteDecision(navigation, open, coldStart)
                // A repeated tap must not stack a second copy of the target.
                navigateRouteDecision(navigation, open, coldStart)
            }
            compose.onNodeWithText("Task target").assertIsDisplayed()
            compose.runOnIdle {
                assertTrue(navigation.popBackStack())
                assertEquals(Screen.Notifications.route, navigation.currentDestination?.route)
                assertTrue(navigation.popBackStack())
                assertEquals(Screen.Calendar.route, navigation.currentDestination?.route)
                assertFalse(navigation.popBackStack())
            }
        }
    }

    @Test
    fun inboxTapKeepsTheExistingInboxEntryBeneathTheTarget() {
        showNavigationGraph()
        compose.runOnIdle {
            navigation.navigate(Screen.Notifications.route)
            val inbox = navigation.currentBackStackEntry
            navigateNotificationTarget(navigation, "event_detail/event-1")
            assertTrue(navigation.popBackStack())
            assertEquals(inbox, navigation.currentBackStackEntry)
        }
    }

    @Test
    fun unavailableOrForeignNotificationsOpenTheInboxWithANotice() {
        showNavigationGraph()
        compose.runOnIdle {
            navigation.navigate(Screen.Tasks.route)
            navigateRouteDecision(navigation, RouteDecision.Inbox(InboxNotice.OTHER_ACCOUNT), coldStart = false)
        }
        compose.onNodeWithText("Inbox root").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(
                InboxNotice.OTHER_ACCOUNT.name,
                navigation.currentBackStackEntry?.savedStateHandle?.get<String>(INBOX_NOTICE_KEY),
            )
            // A target that turns out to be missing returns to the same Inbox entry.
            val inbox = navigation.currentBackStackEntry
            navigateNotificationTarget(navigation, "task/task-1")
            showInbox(navigation, InboxNotice.TARGET_UNAVAILABLE)
            assertEquals(inbox, navigation.currentBackStackEntry)
            assertEquals(
                InboxNotice.TARGET_UNAVAILABLE.name,
                inbox?.savedStateHandle?.get<String>(INBOX_NOTICE_KEY),
            )
            assertTrue(navigation.popBackStack())
            assertEquals(Screen.Calendar.route, navigation.currentDestination?.route)
            assertFalse(navigation.popBackStack())
        }
    }

    @Test
    fun invitationCompletionUsesInboxOrSystemNotificationOrigin() {
        showNavigationGraph()
        compose.runOnIdle {
            navigation.navigate(Screen.Notifications.route)
            navigation.navigate("${Screen.Calendars.route}?notificationInvite=invite-1")
            finishNotificationInviteNavigation(navigation, fromInbox = true)
        }
        compose.onNodeWithText("Inbox root").assertIsDisplayed()

        compose.runOnIdle {
            navigation.navigate(Screen.Settings.route)
            navigation.navigate("${Screen.Calendars.route}?notificationInvite=invite-2")
            finishNotificationInviteNavigation(navigation, fromInbox = false)
            assertEquals(Screen.Settings.route, navigation.currentDestination?.route)
        }
    }
}
