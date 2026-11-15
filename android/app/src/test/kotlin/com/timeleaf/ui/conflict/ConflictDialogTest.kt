package com.timeleaf.ui.conflict

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.timeleaf.R
import com.timeleaf.ui.theme.TimeLeafTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class ConflictDialogTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun serverChoiceInvokesServerResolution() {
        var choice = ""
        compose.setContent {
            TimeLeafTheme {
                ConflictDialog(
                    yourChanges = mapOf("title" to "Local"),
                    serverState = mapOf("title" to "Remote"),
                    onAcceptServer = { choice = "server" },
                    onKeepYours = { choice = "local" },
                    onDismiss = { choice = "later" },
                )
            }
        }
        compose.onNodeWithText(compose.activity.getString(R.string.conflict_accept_server)).performClick()
        compose.runOnIdle { assertEquals("server", choice) }
    }

    @Test
    fun localChoiceIsDisabledWhenServerSnapshotIsUnavailable() {
        compose.setContent {
            TimeLeafTheme {
                ConflictDialog(
                    yourChanges = emptyMap(),
                    serverState = emptyMap(),
                    onAcceptServer = {},
                    onKeepYours = {},
                    onDismiss = {},
                    canKeepYours = false,
                )
            }
        }
        compose.onNodeWithText(compose.activity.getString(R.string.conflict_keep_mine))
            .assertIsNotEnabled()
    }
}
