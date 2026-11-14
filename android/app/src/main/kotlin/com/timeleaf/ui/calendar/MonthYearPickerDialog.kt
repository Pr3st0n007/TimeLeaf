package com.timeleaf.ui.calendar

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.NumberPicker
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import com.timeleaf.R
import java.time.LocalDate
import java.time.Month
import java.time.Year
import java.time.YearMonth
import java.time.format.TextStyle
import java.util.Locale

@Composable
internal fun MonthYearPickerDialog(
    initialDate: LocalDate,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit,
) {
    val currentYear = remember { Year.now().value }
    var month by rememberSaveable { mutableIntStateOf(initialDate.monthValue) }
    var year by rememberSaveable { mutableIntStateOf(initialDate.year) }
    var wheels by remember { mutableStateOf<MonthYearWheels?>(null) }
    val locale = LocalConfiguration.current.locales[0]
    val textColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val monthLabel = stringResource(R.string.month_year_picker_month)
    val yearLabel = stringResource(R.string.month_year_picker_year)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.month_year_picker_title)) },
        text = {
            AndroidView(
                modifier = Modifier.fillMaxWidth(),
                factory = { context ->
                    MonthYearWheels(
                        context = context,
                        initialDate = YearMonth.of(year, month).atDay(1),
                        currentYear = currentYear,
                        locale = locale,
                        monthContentDescription = monthLabel,
                        yearContentDescription = yearLabel,
                        onChange = { selectedMonth, selectedYear ->
                            month = selectedMonth
                            year = selectedYear
                        },
                    ).also { wheels = it }
                },
                update = { picker ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        picker.monthPicker.textColor = textColor
                        picker.yearPicker.textColor = textColor
                    }
                },
            )
        },
        confirmButton = {
            TextButton(onClick = { wheels?.selectedDate(initialDate)?.let(onConfirm) }) {
                Text(stringResource(R.string.month_year_picker_go))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.event_cancel)) } },
    )
}

// Compose supplies the required picker state; this view is never inflated from XML.
@SuppressLint("ViewConstructor")
internal class MonthYearWheels(
    context: Context,
    initialDate: LocalDate,
    currentYear: Int,
    locale: Locale,
    monthContentDescription: String,
    yearContentDescription: String,
    onChange: (Int, Int) -> Unit,
) : LinearLayout(context) {
    val monthPicker = NumberPicker(context).apply {
        minValue = 1
        maxValue = 12
        displayedValues = Month.entries.map { it.getDisplayName(TextStyle.FULL, locale) }.toTypedArray()
        value = initialDate.monthValue
        wrapSelectorWheel = true
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        contentDescription = monthContentDescription
    }
    val yearPicker = NumberPicker(context).apply {
        minValue = currentYear - 100
        maxValue = currentYear + 100
        value = initialDate.year
        wrapSelectorWheel = false
        contentDescription = yearContentDescription
    }

    init {
        orientation = HORIZONTAL
        isFocusableInTouchMode = true
        addView(monthPicker, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.3f))
        addView(yearPicker, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        monthPicker.setOnValueChangedListener { _, _, _ -> onChange(monthPicker.value, yearPicker.value) }
        yearPicker.setOnValueChangedListener { _, _, _ -> onChange(monthPicker.value, yearPicker.value) }
    }

    fun selectedDate(originalDate: LocalDate): LocalDate {
        requestFocus()
        clearFocus()
        val selectedMonth = YearMonth.of(yearPicker.value, monthPicker.value)
        return selectedMonth.atDay(originalDate.dayOfMonth.coerceAtMost(selectedMonth.lengthOfMonth()))
    }
}