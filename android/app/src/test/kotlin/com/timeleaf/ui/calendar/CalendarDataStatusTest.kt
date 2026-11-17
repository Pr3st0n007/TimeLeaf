package com.timeleaf.ui.calendar

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w360dp-h800dp-mdpi")
class CalendarDataStatusTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `failed refresh shows retry and invokes the provided action`() {
        var retries = 0
        compose.setContent {
            MaterialTheme {
                CalendarDataStatus(
                    message = "Showing saved data; sync failed.",
                    retryAvailable = true,
                    retryLabel = "Retry",
                    onRetry = { retries++ },
                )
            }
        }

        compose.onNodeWithText("Showing saved data; sync failed.").assertIsDisplayed()
        compose.onNodeWithText("Retry").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun `retry is omitted when no failure can be retried`() {
        compose.setContent {
            MaterialTheme {
                CalendarDataStatus(
                    message = "Showing saved data; it may be out of date.",
                    retryAvailable = false,
                    retryLabel = "Retry",
                    onRetry = {},
                )
            }
        }

        compose.onNodeWithText("Retry").assertDoesNotExist()
    }
}
