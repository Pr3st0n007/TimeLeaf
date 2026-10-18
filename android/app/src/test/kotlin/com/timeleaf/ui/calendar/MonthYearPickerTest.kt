package com.timeleaf.ui.calendar

import android.widget.EditText
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.timeleaf.ui.theme.TimeLeafTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MonthYearPickerTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun wheels(date: LocalDate = LocalDate.of(2026, 1, 31)) = MonthYearWheels(
        context = ApplicationProvider.getApplicationContext(),
        initialDate = date,
        currentYear = 2026,
        locale = Locale.US,
        onChange = { _, _ -> },
    )

    @Test
    fun `preserves selected day and clamps short months including leap years`() {
        val original = LocalDate.of(2026, 1, 31)
        val picker = wheels(original)
        picker.monthPicker.value = 2
        assertEquals(LocalDate.of(2026, 2, 28), picker.selectedDate(original))
        picker.yearPicker.value = 2028
        assertEquals(LocalDate.of(2028, 2, 29), picker.selectedDate(original))
        picker.monthPicker.value = 3
        assertEquals(LocalDate.of(2028, 3, 31), picker.selectedDate(original))
    }

    @Test
    fun `month wheel wraps independently and year wheel has inclusive century bounds`() {
        val picker = wheels()
        assertTrue(picker.monthPicker.wrapSelectorWheel)
        assertFalse(picker.yearPicker.wrapSelectorWheel)
        picker.monthPicker.value = 12
        picker.monthPicker.value = 1
        assertEquals(2026, picker.yearPicker.value)
        assertEquals(1926, picker.yearPicker.minValue)
        assertEquals(2126, picker.yearPicker.maxValue)
        picker.monthPicker.value = 12
        picker.yearPicker.value = 2126
        assertEquals(LocalDate.of(2126, 12, 31), picker.selectedDate(LocalDate.of(2026, 1, 31)))
    }

    @Test
    fun `Go commits a year typed into the wheel`() {
        val picker = wheels()
        val input = picker.yearPicker.getChildAt(0) as EditText
        input.requestFocus()
        input.setText("2050")
        assertEquals(LocalDate.of(2050, 1, 31), picker.selectedDate(LocalDate.of(2026, 1, 31)))
    }

    @Test
    fun `dialog applies the displayed date only after Go`() {
        val original = LocalDate.of(2026, 10, 18)
        var confirmedDate: LocalDate? = null
        compose.setContent {
            TimeLeafTheme {
                MonthYearPickerDialog(original, onDismiss = {}, onConfirm = { confirmedDate = it })
            }
        }
        compose.onNodeWithText("Choose month and year").assertIsDisplayed()
        compose.runOnIdle { assertEquals(null, confirmedDate) }
        compose.onNodeWithText("Go").performClick()
        compose.runOnIdle { assertEquals(original, confirmedDate) }
    }

    @Test
    fun `Cancel dismisses without applying a date`() {
        var dismissed = false
        var confirmed = false
        compose.setContent {
            TimeLeafTheme {
                MonthYearPickerDialog(
                    LocalDate.of(2026, 10, 18),
                    onDismiss = { dismissed = true },
                    onConfirm = { confirmed = true },
                )
            }
        }
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle {
            assertTrue(dismissed)
            assertFalse(confirmed)
        }
    }
}