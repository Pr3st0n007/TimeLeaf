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
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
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
                Scaffold(bottomBar = { BottomNavigationBar(controller, entry?.destination?.screenType()) }) { padding ->
                    NavHost(
                        controller,
                        startDestination = Screen.Calendar,
                        modifier = Modifier.padding(padding),
                    ) {
                        composable<Screen.Calendar> { Text("Calendar root") }
                        composable<Screen.CalendarDate> { entry ->
                            val screen = entry.toRoute<Screen.CalendarDate>()
                            Text("Calendar date: ${screen.date} month=${screen.monthView} day=${screen.openDay}")
                        }
                        composable<Screen.Tasks> { Text("Tasks root") }
                        composable<Screen.Notifications> { Text("Inbox root") }
                        composable<Screen.Settings> { Text("Settings root") }
                        composable<Screen.Calendars> { entry ->
                            val invite = entry.toRoute<Screen.Calendars>().notificationInvite
                            Text(if (invite == null) "Calendars root" else "Invitation target")
                        }
                        composable<Screen.Profile> { Text("Profile settings") }
                        composable<Screen.EventDetail> { entry ->
                            val widgetDate = entry.toRoute<Screen.EventDetail>().widgetDate
                            val back = { navigateBackFromEventDetail(controller, widgetDate) }
                            EventDetailSystemBackHandler(widgetDate, back)
                            Text("Event target")
                            TextButton(onClick = back) { Text("Event app back") }
                        }
                        composable<Screen.Task> { Text("Task target") }
                        composable<Screen.CalendarDetail> { Text("Calendar target") }
                    }
                }
            }
        }
    }

    private fun currentScreen() = navigation.currentDestination?.screenType()

    @Test
    fun affectedSelectedTabsLeaveDetailDestinationsWithoutAddingLoops() {
        showNavigationGraph()

        compose.runOnIdle {
            navigation.navigate(Screen.Notifications)
            navigation.navigate(Screen.EventDetail("event-1"))
        }
        compose.onNodeWithText("Event target").assertIsDisplayed()
        compose.onNode(hasText(compose.activity.getString(R.string.nav_calendar)) and hasClickAction()).performClick()
        compose.runOnIdle { assertEquals(Screen.Calendar::class, currentScreen()) }
        compose.onNodeWithText("Calendar root").assertIsDisplayed()
        compose.runOnIdle { assertNull(navigation.previousBackStackEntry) }

        compose.runOnIdle {
            navigation.navigate(Screen.Notifications)
            navigation.navigate(Screen.Task("task-1"))
        }
        compose.onNodeWithText("Task target").assertIsDisplayed()
        compose.onNode(hasText(compose.activity.getString(R.string.nav_tasks)) and hasClickAction()).assertIsSelected()
        compose.onNode(hasText(compose.activity.getString(R.string.nav_tasks)) and hasClickAction()).performClick()
        compose.runOnIdle { assertEquals(Screen.Tasks::class, currentScreen()) }
        compose.onNodeWithText("Tasks root").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(navigation.popBackStack())
            assertEquals(Screen.Calendar::class, currentScreen())
        }

        compose.runOnIdle {
            navigation.navigate(Screen.Settings)
            navigation.navigate(Screen.Calendars(notificationInvite = "invite-1"))
        }
        compose.onNode(hasText(compose.activity.getString(R.string.nav_settings)) and hasClickAction()).performClick()
        compose.onNodeWithText("Settings root").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(Screen.Settings::class, currentScreen())
            assertTrue(navigation.popBackStack())
        }
        compose.onNodeWithText("Calendar root").assertIsDisplayed()
    }

    @Test
    fun taskAndCalendarTabsRecognizeDetailRoutesButOtherSettingsSubpagesKeepTheirBehavior() {
        assertEquals(Screen.Tasks::class, selectedBottomNavigationTab(Screen.Task::class))
        assertEquals(Screen.Calendar::class, selectedBottomNavigationTab(Screen.CalendarEvent::class))
        assertTrue(shouldHandleBottomNavigationClick(Screen.Task::class, Screen.Tasks::class))
        assertTrue(shouldHandleBottomNavigationClick(Screen.Calendars::class, Screen.Settings::class))
        assertTrue(shouldHandleBottomNavigationClick(Screen.CalendarDetail::class, Screen.Settings::class))
        assertFalse(shouldHandleBottomNavigationClick(Screen.Profile::class, Screen.Settings::class))
    }

    @Test
    fun warmExternalTargetReturnsToPreviousAppState() {
        showNavigationGraph()
        compose.runOnIdle {
            navigation.navigate(Screen.Settings)
            navigateExternalTarget(navigation, Screen.Task("task-1"), coldStart = false)
        }
        compose.onNodeWithText("Task target").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(navigation.popBackStack())
            assertEquals(Screen.Settings::class, currentScreen())
        }
    }

    @Test
    fun coldExternalTargetsReceiveTheirAppropriateMainScreenFallback() {
        assertEquals(Screen.Calendar, externalNavigationRoot(Screen.EventDetail("event-1")))
        assertEquals(Screen.Tasks, externalNavigationRoot(Screen.Task("task-1")))
        assertEquals(Screen.Calendars(), externalNavigationRoot(Screen.CalendarDetail("calendar-1")))
        assertEquals(
            Screen.Calendars(),
            externalNavigationRoot(Screen.Calendars(notificationInvite = "invite-1")),
        )

        showNavigationGraph()
        compose.runOnIdle {
            navigation.navigate(Screen.Notifications)
            navigateExternalTarget(navigation, Screen.Task("task-1"), coldStart = true)
        }
        compose.onNodeWithText("Task target").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(navigation.popBackStack())
            assertEquals(Screen.Tasks::class, currentScreen())
            assertTrue(navigation.popBackStack())
            assertEquals(Screen.Calendar::class, currentScreen())
            assertFalse(navigation.popBackStack())
        }
    }

    @Test
    fun widgetEventAppBackReturnsToItsSelectedDayWhenWarmAndColdStarting() {
        showNavigationGraph()
        val route = eventDetailRoute("event-1", widgetDate = WIDGET_DATE)

        compose.runOnIdle {
            navigation.navigate(Screen.Settings)
            navigateExternalTarget(navigation, route, coldStart = false)
        }
        compose.onNodeWithText("Event app back").performClick()
        assertWidgetCalendarReturn()

        compose.runOnIdle {
            navigation.navigate(Screen.Tasks)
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
            navigation.navigate(Screen.Settings)
            navigateExternalTarget(navigation, route, coldStart = false)
        }
        compose.onNodeWithText("Event target").assertIsDisplayed()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertWidgetCalendarReturn()

        compose.runOnIdle {
            navigation.navigate(Screen.Tasks)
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
            assertEquals(
                Screen.CalendarDate(date = WIDGET_DATE, monthView = true),
                navigation.currentBackStackEntry?.toRoute<Screen.CalendarDate>(),
            )
            assertFalse(navigation.popBackStack())
        }
    }

    @Test
    fun notificationTargetsOpenAboveTheInboxIdenticallyWhenWarmAndColdStarting() {
        showNavigationGraph()
        val open = RouteDecision.Open(Screen.Task("task-1"), viaInbox = true)

        listOf(false, true).forEach { coldStart ->
            compose.runOnIdle {
                if (!coldStart) {
                    navigation.navigate(Screen.Settings)
                    navigation.navigate(Screen.Profile)
                }
                navigateRouteDecision(navigation, open, coldStart)
                // A repeated tap must not stack a second copy of the target.
                navigateRouteDecision(navigation, open, coldStart)
            }
            compose.onNodeWithText("Task target").assertIsDisplayed()
            compose.runOnIdle {
                assertTrue(navigation.popBackStack())
                assertEquals(Screen.Notifications::class, currentScreen())
                assertTrue(navigation.popBackStack())
                assertEquals(Screen.Calendar::class, currentScreen())
                assertFalse(navigation.popBackStack())
            }
        }
    }

    @Test
    fun inboxTapKeepsTheExistingInboxEntryBeneathTheTarget() {
        showNavigationGraph()
        compose.runOnIdle {
            navigation.navigate(Screen.Notifications)
            val inbox = navigation.currentBackStackEntry
            navigateNotificationTarget(navigation, Screen.EventDetail("event-1"))
            assertTrue(navigation.popBackStack())
            assertEquals(inbox, navigation.currentBackStackEntry)
        }
    }

    @Test
    fun inboxTabShowsTheListAfterLeavingANotificationTargetThroughAnotherTab() {
        showNavigationGraph()
        compose.runOnIdle {
            navigation.navigate(Screen.Tasks)
            navigateNotificationTarget(navigation, Screen.Task("task-1"))
        }
        compose.onNodeWithText("Task target").assertIsDisplayed()
        compose.onNode(hasText(compose.activity.getString(R.string.nav_calendar)) and hasClickAction()).performClick()
        compose.onNodeWithText("Calendar root").assertIsDisplayed()

        compose.onNode(hasText(compose.activity.getString(R.string.nav_inbox)) and hasClickAction()).performClick()
        compose.onNodeWithText("Inbox root").assertIsDisplayed()
        compose.runOnIdle {
            assertTrue(navigation.popBackStack())
            assertEquals(Screen.Calendar::class, currentScreen())
            assertFalse(navigation.popBackStack())
        }

        // Tapping Inbox while its target is open returns to the list as well.
        compose.runOnIdle {
            navigateNotificationTarget(navigation, Screen.EventDetail("event-1"))
        }
        compose.onNodeWithText("Event target").assertIsDisplayed()
        compose.onNode(hasText(compose.activity.getString(R.string.nav_inbox)) and hasClickAction()).performClick()
        compose.onNodeWithText("Inbox root").assertIsDisplayed()
    }

    @Test
    fun unavailableOrForeignNotificationsOpenTheInboxWithANotice() {
        showNavigationGraph()
        compose.runOnIdle {
            navigation.navigate(Screen.Tasks)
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
            navigateNotificationTarget(navigation, Screen.Task("task-1"))
            showInbox(navigation, InboxNotice.TARGET_UNAVAILABLE)
            assertEquals(inbox, navigation.currentBackStackEntry)
            assertEquals(
                InboxNotice.TARGET_UNAVAILABLE.name,
                inbox?.savedStateHandle?.get<String>(INBOX_NOTICE_KEY),
            )
            assertTrue(navigation.popBackStack())
            assertEquals(Screen.Calendar::class, currentScreen())
            assertFalse(navigation.popBackStack())
        }
    }

    @Test
    fun invitationCompletionUsesInboxOrSystemNotificationOrigin() {
        showNavigationGraph()
        compose.runOnIdle {
            navigation.navigate(Screen.Notifications)
            navigation.navigate(Screen.Calendars(notificationInvite = "invite-1"))
            finishNotificationInviteNavigation(navigation, fromInbox = true)
        }
        compose.onNodeWithText("Inbox root").assertIsDisplayed()

        compose.runOnIdle {
            navigation.navigate(Screen.Settings)
            navigation.navigate(Screen.Calendars(notificationInvite = "invite-2"))
            finishNotificationInviteNavigation(navigation, fromInbox = false)
            assertEquals(Screen.Settings::class, currentScreen())
        }
    }
}
