package com.timeleaf.ui.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.timeleaf.R

/** Preset palette shared by setup, calendar creation and calendar editing. */
val CALENDAR_COLOR_PRESETS = listOf(
    "#2E6F40", "#1D4ED8", "#7C3AED", "#DB2777", "#DC2626", "#EA580C", "#CA8A04", "#0891B2",
)

private val HEX_COLOR = Regex("^#[0-9a-fA-F]{6}$")

fun isValidCalendarColor(value: String): Boolean = HEX_COLOR.matches(value.trim())

fun parseCalendarColorOrNull(value: String): Color? =
    if (isValidCalendarColor(value)) Color(android.graphics.Color.parseColor(value.trim())) else null

/**
 * Preset swatches plus a free hex field, mirroring the web `<input type="color">`.
 * [value] is always a `#RRGGBB` string (possibly partially typed).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalendarColorPicker(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val valid = isValidCalendarColor(value)
    val fieldValue = remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    LaunchedEffect(value) {
        if (fieldValue.value.text != value) {
            fieldValue.value = TextFieldValue(value, TextRange(value.length))
        }
    }
    Column(modifier) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            CALENDAR_COLOR_PRESETS.forEach { hex ->
                val selected = hex.equals(value.trim(), ignoreCase = true)
                val swatchLabel = stringResource(R.string.event_editor_color_swatch, hex)
                // 48dp hit target around a 36dp visual swatch.
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .selectable(selected = selected, role = Role.RadioButton, enabled = enabled) { onValueChange(hex) }
                        .semantics { contentDescription = swatchLabel },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color(android.graphics.Color.parseColor(hex)))
                            .border(
                                width = if (selected) 3.dp else 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                                shape = CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = fieldValue.value,
            onValueChange = { raw ->
                val trimmed = raw.text.trim()
                val cleaned = "#${trimmed.filterNot { it == '#' }}".take(7)
                val leadingTrim = raw.text.indexOf(trimmed).coerceAtLeast(0)
                fun mapOffset(offset: Int): Int {
                    if (trimmed.isEmpty()) return 1
                    val beforeCursor = trimmed.take((offset - leadingTrim).coerceIn(0, trimmed.length))
                    return (1 + beforeCursor.count { it != '#' }).coerceIn(1, cleaned.length)
                }
                fieldValue.value = TextFieldValue(
                    text = cleaned,
                    selection = TextRange(mapOffset(raw.selection.start), mapOffset(raw.selection.end)),
                )
                onValueChange(cleaned)
            },
            label = { Text(stringResource(R.string.calendar_color_hex)) },
            supportingText = if (!valid) ({ Text(stringResource(R.string.calendar_color_invalid)) }) else null,
            isError = !valid,
            singleLine = true,
            enabled = enabled,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
            leadingIcon = {
                Box(
                    Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(parseCalendarColorOrNull(value) ?: MaterialTheme.colorScheme.outlineVariant)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
