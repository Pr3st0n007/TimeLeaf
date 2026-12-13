package com.timeleaf.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.graphics.createBitmap
import androidx.navigation.compose.rememberNavController
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.shared.UnsavedChangesGuard
import com.timeleaf.ui.theme.TimeLeafTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.reflect.KClass

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class NotificationBadgeRenderingTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `inbox shows a nonnumeric unread state only when unread notifications exist`() {
        compose.setContent {
            var unread by remember { mutableStateOf(false) }
            var currentScreen by remember { mutableStateOf<KClass<out Screen>>(Screen.Calendar::class) }
            CompositionLocalProvider(LocalUnsavedChangesGuard provides remember { UnsavedChangesGuard() }) {
                Column {
                    BottomNavigationBar(
                        navController = rememberNavController(),
                        currentScreen = currentScreen,
                        hasUnreadNotifications = unread,
                    )
                    TextButton(onClick = { unread = true }) {
                        androidx.compose.material3.Text("Add unread")
                    }
                    TextButton(onClick = { currentScreen = Screen.Notifications::class }) {
                        androidx.compose.material3.Text("Open inbox")
                    }
                }
            }
        }

        val unreadState = hasStateDescription(compose.activity.getString(com.timeleaf.R.string.nav_inbox_unread))
        assertTrue(compose.onAllNodes(unreadState).fetchSemanticsNodes().isEmpty())
        assertTrue(
            compose.onAllNodesWithTag("inbox-unread-badge", useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isEmpty(),
        )
        compose.onNodeWithText("Add unread").performClick()
        assertTrue(compose.onAllNodes(unreadState).fetchSemanticsNodes().isNotEmpty())
        assertTrue(
            compose.onAllNodesWithTag("inbox-unread-badge", useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isNotEmpty(),
        )
        compose.onNodeWithText("Open inbox").performClick()
        assertTrue(compose.onAllNodes(unreadState).fetchSemanticsNodes().isEmpty())
        assertTrue(
            compose.onAllNodesWithTag("inbox-unread-badge", useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isEmpty(),
        )
    }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun `unread badge sits outside the inbox icon upper right edge`() {
        compose.setContent {
            CompositionLocalProvider(LocalUnsavedChangesGuard provides remember { UnsavedChangesGuard() }) {
                TimeLeafTheme {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        BottomNavigationBar(
                            navController = rememberNavController(),
                            currentScreen = Screen.Calendar::class,
                            hasUnreadNotifications = true,
                        )
                    }
                }
            }
        }

        val icon = compose.onNodeWithTag("inbox-navigation-icon", useUnmergedTree = true)
            .assertIsDisplayed()
        val badge = compose.onNodeWithTag("inbox-unread-badge", useUnmergedTree = true)
            .assertIsDisplayed()
        val iconBounds = icon.fetchSemanticsNode().boundsInRoot
        val badgeBounds = badge.fetchSemanticsNode().boundsInRoot

        assertTrue(
            "Unread badge must be separated from the icon on the right: badge=$badgeBounds, icon=$iconBounds",
            badgeBounds.left >= iconBounds.right + 2f,
        )
        assertTrue(
            "Unread badge must be separated from the icon above its top edge: badge=$badgeBounds, icon=$iconBounds",
            badgeBounds.bottom <= iconBounds.top - 2f,
        )
        assertEquals(8f, badgeBounds.right - badgeBounds.left, 0.25f)
        assertEquals(8f, badgeBounds.bottom - badgeBounds.top, 0.25f)
        screenshot()
    }

    private fun screenshot() {
        compose.waitForIdle()
        lateinit var bitmap: Bitmap
        compose.runOnIdle {
            val view = compose.activity.findViewById<View>(android.R.id.content)
            bitmap = createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
        }
        assertEquals(360, bitmap.width)
        assertEquals(800, bitmap.height)
        val output = File("build/reports/design/notification-badge-360x800-light-font1.0.png")
        assertTrue("Create screenshot directory", output.parentFile!!.let { it.isDirectory || it.mkdirs() })
        output.outputStream().use { stream ->
            assertTrue("Encode screenshot PNG", bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }
}
