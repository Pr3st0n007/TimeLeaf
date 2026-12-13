package com.timeleaf.ui.settings

import android.app.Application
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.timeleaf.R
import com.timeleaf.data.network.PendingInviteDto
import com.timeleaf.data.repository.InviteRespondResult
import com.timeleaf.data.repository.InvitesListResult
import com.timeleaf.data.repository.InvitesRepository
import com.timeleaf.ui.BottomNavigationBar
import com.timeleaf.ui.screenType
import com.timeleaf.ui.Screen
import com.timeleaf.ui.theme.TimeLeafTheme
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InboxInviteNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val repository = mockk<InvitesRepository>()
    private lateinit var navigation: NavHostController
    private val invite = PendingInviteDto("invite", "calendar", "user", "reader", "2026-01-01", null, null, null, null, "Family", "#2E6F40")
    private val other = invite.copy(id = "other", calendarId = "other-calendar", calendarName = "Other")

    private fun showFlow(invites: List<PendingInviteDto>, result: InviteRespondResult) {
        coEvery { repository.listPending() } returns InvitesListResult.Success(invites)
        coEvery { repository.respond(invite.calendarId, invite.id, true) } returns result
        compose.setContent {
            TimeLeafTheme(darkTheme = false) {
                val controller = rememberNavController()
                navigation = controller
                val entry by controller.currentBackStackEntryAsState()
                Scaffold(bottomBar = { BottomNavigationBar(controller, entry?.destination?.screenType()) }) { padding ->
                    NavHost(controller, startDestination = Screen.Calendar, modifier = Modifier.padding(padding)) {
                        composable<Screen.Calendar> { Text("Calendar home") }
                        composable<Screen.Notifications> {
                            TextButton(onClick = { controller.navigate(Screen.Calendars()) }) { Text("Open invitation") }
                        }
                        composable<Screen.Calendars> {
                            var invitationOpen by remember { mutableStateOf(true) }
                            Column {
                                Text("Calendar settings")
                                if (invitationOpen) {
                                    InvitationSheet(onDismiss = { invitationOpen = false }) {
                                        InvitesContent(repository, onDone = {}, onAccepted = {
                                            completeNotificationInvite(it, invite.id, invite.calendarId) {
                                                controller.popBackStack(Screen.Notifications, inclusive = false)
                                            }
                                        })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.onNode(hasText(compose.activity.getString(R.string.nav_inbox)) and hasClickAction()).performClick()
        compose.onNodeWithText("Open invitation").performClick()
        compose.onNodeWithText("Family").assertIsDisplayed()
    }

    private fun assertReturnedToInbox() {
        compose.onNodeWithText("Open invitation").assertIsDisplayed()
        compose.onNodeWithText("Calendar settings").assertDoesNotExist()
        compose.onNodeWithText(compose.activity.getString(R.string.notification_target_unavailable)).assertDoesNotExist()
        compose.onNode(hasText(compose.activity.getString(R.string.nav_inbox)) and hasClickAction()).assertIsSelected()
        compose.runOnIdle {
            assertEquals(Screen.Notifications::class, navigation.currentDestination?.screenType())
            assertTrue(navigation.popBackStack())
        }
        compose.onNodeWithText("Calendar home").assertIsDisplayed()
        coVerify(exactly = 1) { repository.respond(invite.calendarId, invite.id, true) }
    }

    @Test
    fun acceptingLastInvitationReturnsToInboxWithoutSettingsBackStep() {
        showFlow(listOf(invite), InviteRespondResult.Success)
        compose.onNodeWithText(compose.activity.getString(R.string.invites_accept)).performClick()
        assertReturnedToInbox()
    }

    @Test
    fun acceptingTargetWithOtherInvitationsReturnsToInbox() {
        showFlow(listOf(invite, other), InviteRespondResult.Success)
        compose.onAllNodesWithText(compose.activity.getString(R.string.invites_accept))[0].performClick()
        assertReturnedToInbox()
    }

    @Test
    fun failedAcceptanceRemainsInSettingsAndShowsFailure() {
        showFlow(listOf(invite), InviteRespondResult.Failure("FORBIDDEN"))
        compose.onNodeWithText(compose.activity.getString(R.string.invites_accept)).performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.api_error_forbidden)).assertIsDisplayed()
        compose.runOnIdle { assertEquals(Screen.Calendars::class, navigation.currentDestination?.screenType()) }
    }

    @Test
    fun backClosesInvitationDialogBeforeLeavingCalendars() {
        showFlow(listOf(invite), InviteRespondResult.Success)
        compose.runOnIdle {
            val dialog = requireNotNull(ShadowDialog.getLatestDialog())
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
        }
        compose.onNodeWithText("Calendar settings").assertIsDisplayed()
        compose.onNodeWithText("Family").assertDoesNotExist()
        compose.runOnIdle { assertEquals(Screen.Calendars::class, navigation.currentDestination?.screenType()) }
    }
}
