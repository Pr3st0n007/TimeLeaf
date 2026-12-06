package com.timeleaf.ui.calendar

import android.app.Application
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.timeleaf.R
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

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
                CalendarRefreshStatus(
                    message = "Showing saved data; sync failed.",
                    isFailure = true,
                    retryAvailable = true,
                    retryLabel = "Retry",
                    onRetry = { retries++ },
                    compact = true,
                )
            }
        }

        compose.onNodeWithText("Showing saved data; sync failed.").assertIsDisplayed()
        compose.onNodeWithTag("calendar-data-status-failed").assertIsDisplayed()
        compose.onNodeWithText("Retry").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun `stale data can be refreshed`() {
        var refreshes = 0
        compose.setContent {
            MaterialTheme {
                CalendarRefreshStatus(
                    message = "Showing saved data; it may be out of date.",
                    isFailure = false,
                    retryAvailable = true,
                    retryLabel = "Refresh",
                    onRetry = { refreshes++ },
                    compact = true,
                )
            }
        }

        compose.onNodeWithTag("calendar-data-status-stale").assertIsDisplayed()
        compose.onNodeWithText("Showing saved data; it may be out of date.").assertIsDisplayed()
        compose.onNodeWithText("Refresh").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, refreshes) }
    }

    @Test
    fun `both statuses remain consistent across calendar views and filter states`() {
        var expanded by mutableStateOf(true)
        var mode by mutableStateOf(ViewMode.MONTH)
        var failed by mutableStateOf(true)
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(1f, 1.3f)) {
                    Column {
                        val message = if (failed) "Refresh failed" else "Data may be out of date"
                        val action = if (failed) "Retry" else "Refresh"
                        CalendarSelectionPanel(
                            expanded = expanded,
                            onExpandedChange = { expanded = it },
                            collapsedSummary = "2 people · 1 calendar",
                            expandedStatus = {
                                CalendarRefreshStatus(
                                    message = message,
                                    isFailure = failed,
                                    retryAvailable = true,
                                    retryLabel = action,
                                    onRetry = {},
                                    compact = true,
                                )
                            },
                        ) {
                            Text("Expanded filters")
                        }
                        if (!expanded) {
                            CalendarRefreshStatus(
                                message = message,
                                isFailure = failed,
                                retryAvailable = true,
                                retryLabel = action,
                                onRetry = {},
                            )
                        }
                        when (mode) {
                            ViewMode.MONTH -> Text("Month view")
                            ViewMode.WEEK -> Text("Week view")
                            ViewMode.DAY -> Text("Day view")
                        }
                        Button(onClick = {
                            mode = when (mode) {
                                ViewMode.MONTH -> ViewMode.WEEK
                                ViewMode.WEEK -> ViewMode.DAY
                                ViewMode.DAY -> ViewMode.MONTH
                            }
                        }) { Text("Next view") }
                        Button(onClick = { failed = !failed }) { Text("Toggle status") }
                    }
                }
            }
        }

        repeat(2) {
            val failure = if (it == 0) "calendar-data-status-failed" else "calendar-data-status-stale"
            val message = if (it == 0) "Refresh failed" else "Data may be out of date"
            val action = if (it == 0) "Retry" else "Refresh"
            repeat(3) {
                compose.onNodeWithText(message).assertIsDisplayed()
                compose.onNodeWithTag(failure).assertIsDisplayed()
                compose.onNodeWithText(action).assertIsDisplayed()
                compose.onNodeWithText("Next view").performClick()
            }
            compose.onNodeWithContentDescription(compose.activity.getString(R.string.calendar_filters_hide))
                .performClick()
            compose.onNodeWithTag("calendar-data-status-compact").assertDoesNotExist()
            compose.onNodeWithTag("calendar-data-status").assertIsDisplayed()
            compose.onNodeWithTag(failure).assertIsDisplayed()
            compose.onNodeWithText(message).assertIsDisplayed()
            compose.onNodeWithText(action).assertIsDisplayed()
            compose.onNodeWithContentDescription(compose.activity.getString(R.string.calendar_filters_show))
                .performClick()
            compose.onNodeWithText("Toggle status").performClick()
        }
    }

    @Test
    fun `compact status wraps at a narrow width with large text`() {
        var retries = 0
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(1f, 1.3f)) {
                    Box(Modifier.width(280.dp)) {
                        CalendarRefreshStatus(
                            message = "Aktualisierung fehlgeschlagen",
                            isFailure = true,
                            retryAvailable = true,
                            retryLabel = "Erneut versuchen",
                            onRetry = { retries++ },
                            compact = true,
                        )
                    }
                }
            }
        }

        val statusBounds = compose.onNodeWithTag("calendar-data-status-compact")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        val retryBounds = compose.onNodeWithText("Erneut versuchen")
            .assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot
        assertTrue(statusBounds.left >= 0f && statusBounds.right <= 280f)
        assertTrue(retryBounds.left >= statusBounds.left && retryBounds.right <= statusBounds.right)
        compose.onNodeWithText("Erneut versuchen").performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun `status clears after recovery`() {
        compose.setContent {
            var message by remember { mutableStateOf<String?>("Refresh failed") }
            MaterialTheme {
                Column {
                    message?.let {
                        CalendarRefreshStatus(
                            message = it,
                            isFailure = true,
                            retryAvailable = true,
                            retryLabel = "Retry",
                            onRetry = {},
                            compact = true,
                        )
                    }
                    Button(onClick = { message = null }) { Text("Recovered") }
                }
            }
        }

        compose.onNodeWithTag("calendar-data-status").assertIsDisplayed()
        compose.onNodeWithText("Recovered").performClick()
        compose.onNodeWithTag("calendar-data-status").assertDoesNotExist()
    }

    @Test
    fun `all refresh failures use the general message`() {
        assertEquals(
            R.string.calendar_refresh_failed,
            calendarRefreshFailureResource(IOException("offline")),
        )
        assertEquals(
            R.string.calendar_refresh_failed,
            calendarRefreshFailureResource(
                HttpException(Response.error<Any>(401, "".toResponseBody())),
            ),
        )
    }

    @Test
    fun `failed refresh is visible without cached events but successful empty data is not an error`() {
        val failedEmpty = calendarRefreshPresentation(
            incomplete = true,
            mayBeStale = false,
            failure = null,
        )
        val successfulEmpty = calendarRefreshPresentation(
            incomplete = false,
            mayBeStale = false,
            failure = null,
        )
        val stale = calendarRefreshPresentation(
            incomplete = false,
            mayBeStale = true,
            failure = null,
        )

        assertEquals(R.string.calendar_refresh_failed, failedEmpty.messageResource)
        assertTrue(failedEmpty.isFailure)
        assertTrue(failedEmpty.retryAvailable)
        assertEquals(null, successfulEmpty.messageResource)
        assertEquals(R.string.calendar_data_may_be_stale, stale.messageResource)
        assertEquals(false, stale.isFailure)
        assertEquals(true, stale.retryAvailable)
    }

    @Test
    fun `refresh keeps stale status while loading then resolves to success or failure`() {
        var incomplete by mutableStateOf(false)
        var stale by mutableStateOf(true)
        var loading by mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                val presentation = calendarRefreshPresentation(
                    incomplete = incomplete,
                    mayBeStale = stale,
                    failure = null,
                )
                Column {
                    presentation.messageResource?.let { resource ->
                        CalendarRefreshStatus(
                            message = compose.activity.getString(resource),
                            isFailure = presentation.isFailure,
                            retryAvailable = presentation.retryAvailable,
                            retryLabel = compose.activity.getString(
                                if (presentation.isFailure) R.string.calendar_retry else R.string.calendar_refresh,
                            ),
                            onRetry = {},
                            isLoading = loading,
                        )
                    }
                    Button(onClick = { loading = true }) { Text("Start") }
                    Button(onClick = {
                        loading = false
                        stale = false
                    }) { Text("Succeed") }
                    Button(onClick = {
                        loading = false
                        incomplete = true
                    }) { Text("Fail") }
                }
            }
        }

        compose.onNodeWithText("Refresh").performClick()
        compose.onNodeWithText("Start").performClick()
        compose.onNodeWithText("Data may be out of date").assertIsDisplayed()
        compose.onNodeWithText("Refresh").assertIsNotEnabled()
        compose.onNodeWithTag("calendar-data-status-loading").assertIsDisplayed()

        compose.onNodeWithText("Succeed").performClick()
        compose.onNodeWithTag("calendar-data-status").assertDoesNotExist()

        compose.runOnIdle { stale = true }
        compose.onNodeWithText("Fail").performClick()
        compose.onNodeWithText("Refresh failed").assertIsDisplayed()
        compose.onNodeWithTag("calendar-data-status-failed").assertIsDisplayed()
        compose.onNodeWithText("Retry").assertIsDisplayed()
    }

    @Test
    fun `all supported languages provide distinct short refresh states`() {
        val base = compose.activity.resources
        fun resources(language: String) = compose.activity.createConfigurationContext(
            Configuration(base.configuration).apply {
                setLocales(android.os.LocaleList.forLanguageTags(language))
            },
        ).resources
        val english = resources("en")
        val german = resources("de")
        val spanish = resources("es")

        assertEquals("Refresh failed", english.getString(R.string.calendar_refresh_failed))
        assertEquals("Data may be out of date", english.getString(R.string.calendar_data_may_be_stale))
        assertEquals("Refresh", english.getString(R.string.calendar_refresh))
        assertEquals("Aktualisierung fehlgeschlagen", german.getString(R.string.calendar_refresh_failed))
        assertEquals("Daten möglicherweise veraltet", german.getString(R.string.calendar_data_may_be_stale))
        assertEquals("Aktualisieren", german.getString(R.string.calendar_refresh))
        assertEquals("No se pudo actualizar", spanish.getString(R.string.calendar_refresh_failed))
        assertEquals("Los datos pueden estar desactualizados", spanish.getString(R.string.calendar_data_may_be_stale))
        assertEquals("Actualizar", spanish.getString(R.string.calendar_refresh))
    }
}
