package com.timeleaf.ui.calendar

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MonthYearWheelsTest {
    @Test
    fun `month wheel wraps independently and year wheel has inclusive century bounds`() {
        val picker = MonthYearWheels(
            context = ApplicationProvider.getApplicationContext(),
            initialDate = LocalDate.of(2026, 1, 31),
            currentYear = 2026,
            locale = Locale.US,
            monthContentDescription = "Month",
            yearContentDescription = "Year",
            onChange = { _, _ -> },
        )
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
}
