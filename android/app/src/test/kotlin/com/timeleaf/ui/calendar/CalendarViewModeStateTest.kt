package com.timeleaf.ui.calendar

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.MutableState
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class CalendarViewModeStateTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun weekViewModeIsRestored() {
        assertViewModeRestored(ViewMode.WEEK)
    }

    @Test
    fun dayViewModeIsRestored() {
        assertViewModeRestored(ViewMode.DAY)
    }

    @Test
    fun forcedMonthLinkOverridesWithoutChangingNormalViewModes() {
        ViewMode.entries.forEach { mode ->
            assertEquals(mode, calendarViewModeAfterLink(mode, forceMonthView = false))
            assertEquals(ViewMode.MONTH, calendarViewModeAfterLink(mode, forceMonthView = true))
        }
    }

    private fun assertViewModeRestored(expected: ViewMode) {
        val restoration = StateRestorationTester(compose)
        lateinit var viewMode: MutableState<ViewMode>
        restoration.setContent {
            viewMode = rememberCalendarViewMode()
        }

        compose.runOnIdle { viewMode.value = expected }
        restoration.emulateSavedInstanceStateRestore()
        compose.runOnIdle { assertEquals(expected, viewMode.value) }
    }
}
