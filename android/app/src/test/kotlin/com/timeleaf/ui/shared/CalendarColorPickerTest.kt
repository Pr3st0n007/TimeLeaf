package com.timeleaf.ui.shared

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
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
    fun `validator accepts six and eight digit RGBA hex`() {
        assertTrue(isValidCalendarColor("#2E6F40"))
        assertTrue(isValidCalendarColor("#FF000080"))
        assertTrue(isValidCalendarColor(" #abcdef "))
        assertTrue(isValidCalendarColor("#00FF0000"))
        assertFalse(isValidCalendarColor("2E6F40"))
        assertFalse(isValidCalendarColor("#2E6F4"))
        assertFalse(isValidCalendarColor("#1234567"))
        assertFalse(isValidCalendarColor("#GGGGGG"))
        assertFalse(isValidCalendarColor("#123456789"))
        assertFalse(isValidCalendarColor(""))
        assertNull(parseCalendarColorOrNull("#12"))
        assertEquals(128f / 255f, parseCalendarColorOrNull("#FF000080")!!.alpha, 0.001f)
        assertEquals("#12345640", withPickerAlpha("#123456", "#ABCDEF40"))
        assertEquals("#123456FF", withPickerAlpha("#123456", "#ABCDEF"))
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
        assertEquals(withPickerAlpha(second, CALENDAR_COLOR_PRESETS.first()), current)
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

    @Test
    fun `dialog applies valid alpha draft and cancel discards it`() {
        var current = "#2E6F40"
        var dismissed = false
        compose.setContent {
            TimeLeafTheme {
                ColorPickerDialog(
                    value = current,
                    presets = CALENDAR_COLOR_PRESETS,
                    onDismiss = { dismissed = true },
                    onApply = { current = it },
                )
            }
        }

        val dialogHex = compose.onNodeWithTag("colorPickerHex").assertExists()
        dialogHex.performTextClearance()
        dialogHex.performTextInput("FF000080")
        compose.onNodeWithText(string(R.string.color_picker_apply)).performClick()
        compose.waitForIdle()
        assertEquals("#FF000080", current)

        dialogHex.performTextClearance()
        dialogHex.performTextInput("00FF0000")
        compose.onNodeWithText(string(R.string.color_picker_cancel)).performClick()
        compose.waitForIdle()
        assertTrue(dismissed)
        assertEquals("#FF000080", current)
    }
}
