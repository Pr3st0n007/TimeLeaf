package com.timeleaf.ui.shared

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.timeleaf.R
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CalendarColorPickerTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    @Test
    fun `validator accepts six digit hex only`() {
        assertTrue(isValidCalendarColor("#2E6F40"))
        assertTrue(isValidCalendarColor(" #abcdef "))
        assertFalse(isValidCalendarColor("2E6F40"))
        assertFalse(isValidCalendarColor("#2E6F4"))
        assertFalse(isValidCalendarColor("#GGGGGG"))
        assertFalse(isValidCalendarColor(""))
        assertNull(parseCalendarColorOrNull("#12"))
        assertEquals(CALENDAR_COLOR_PRESETS.size, CALENDAR_COLOR_PRESETS.distinct().size)
        CALENDAR_COLOR_PRESETS.forEach { assertTrue(it, isValidCalendarColor(it)) }
    }

    @Test
    fun `tapping a swatch selects it and swatches expose 48dp targets`() {
        var current = ""
        compose.setContent {
            TimeLeafTheme {
                var value by remember { mutableStateOf(CALENDAR_COLOR_PRESETS.first()) }
                current = value
                CalendarColorPicker(value = value, onValueChange = { value = it; current = it })
            }
        }
        val second = CALENDAR_COLOR_PRESETS[1]
        compose.onNodeWithContentDescription(string(R.string.event_editor_color_swatch, second)).performClick()
        compose.waitForIdle()
        assertEquals(second, current)
        compose.onNodeWithContentDescription(string(R.string.event_editor_color_swatch, second)).assertIsSelected()
        val bounds = compose.onNodeWithContentDescription(string(R.string.event_editor_color_swatch, second))
            .fetchSemanticsNode().boundsInRoot
        val density = compose.activity.resources.displayMetrics.density
        assertTrue(bounds.width / density >= 48.dp.value - 0.5f)
        assertTrue(bounds.height / density >= 48.dp.value - 0.5f)
    }

    @Test
    fun `hex field auto prefixes and reports invalid input`() {
        var current = ""
        compose.setContent {
            TimeLeafTheme {
                var value by remember { mutableStateOf(CALENDAR_COLOR_PRESETS.first()) }
                current = value
                CalendarColorPicker(value = value, onValueChange = { value = it; current = it })
            }
        }
        val field = compose.onNodeWithText(string(R.string.calendar_color_hex))
        field.performTextClearance()
        field.performTextInput("12")
        compose.waitForIdle()
        assertEquals("#12", current)
        compose.onNodeWithText(string(R.string.calendar_color_invalid)).assertExists()
        field.performTextInput("3456")
        compose.waitForIdle()
        assertEquals("#123456", current)
        compose.onNodeWithText(string(R.string.calendar_color_invalid)).assertDoesNotExist()
    }
}
