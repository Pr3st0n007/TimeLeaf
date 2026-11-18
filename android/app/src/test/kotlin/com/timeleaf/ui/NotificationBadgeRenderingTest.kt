package com.timeleaf.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.TextButton
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNode
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.compose.rememberNavController
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.shared.UnsavedChangesGuard
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class NotificationBadgeRenderingTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun inbox shows a nonnumeric unread state only when unread notifications exist() {
        compose.setContent {
            var unread by remember { mutableStateOf(false) }
            var currentRoute by remember { mutableStateOf(Screen.Calendar.route) }
            CompositionLocalProvider(LocalUnsavedChangesGuard provides remember { UnsavedChangesGuard() }) {
                BottomNavigationBar(
                    navController = rememberNavController(),
                    currentRoute = currentRoute,
                    hasUnreadNotifications = unread,
                )
                TextButton(onClick = { unread = true }) {
                    androidx.compose.material3.Text("Add unread")
                }
                TextButton(onClick = { currentRoute = Screen.Notifications.route }) {
                    androidx.compose.material3.Text("Open inbox")
                }
            }
        }

        val unreadState = hasStateDescription("Notifications inbox has unread notifications")
        compose.onNode(unreadState).assertDoesNotExist()
        compose.onNodeWithText("Add unread").performClick()
        compose.onNode(unreadState).assertExists()
        compose.onNodeWithText("Open inbox").performClick()
        compose.onNode(unreadState).assertDoesNotExist()
    }
}
