package com.timeleaf.ui.shared

import android.graphics.Color as AndroidColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Slider
import androidx.compose.material3.rememberSliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.timeleaf.R
import kotlin.math.roundToInt
import java.util.Locale

internal fun isValidPickerHex(value: String): Boolean =
    Regex("^#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?$").matches(value.trim())

internal fun parsePickerHex(value: String): Color? {
    if (!isValidPickerHex(value)) return null
    val hex = value.trim().removePrefix("#").toLong(16)
    val argb = if (value.trim().length == 7) {
        (0xFFL shl 24) or hex
    } else {
        ((hex and 0xFF) shl 24) or (hex shr 8)
    }
    return Color(argb.toInt())
}

internal fun Color.toPickerHex(): String {
    val argb = toArgb()
    return "#%02X%02X%02X%02X".format(
        Locale.ROOT,
        AndroidColor.red(argb),
        AndroidColor.green(argb),
        AndroidColor.blue(argb),
        AndroidColor.alpha(argb),
    )
}

internal fun withPickerAlpha(preset: String, currentValue: String): String {
    val base = parsePickerHex(preset) ?: return preset
    val current = parsePickerHex(currentValue)
    val alpha = current?.let { AndroidColor.alpha(it.toArgb()) } ?: 255
    val argb = base.toArgb()
    return Color(AndroidColor.argb(alpha, AndroidColor.red(argb), AndroidColor.green(argb), AndroidColor.blue(argb))).toPickerHex()
}

@Composable
internal fun ColorPickerDialog(
    value: String,
    presets: List<String>,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit,
) {
    val initialColor = parsePickerHex(value) ?: parsePickerHex(presets.first()) ?: Color(0xFF2E6F40)
    var hexText by remember(value) { mutableStateOf(value) }
    var selectedColor by remember(value) { mutableStateOf(initialColor) }
    val initialHsv = remember(value) { FloatArray(3).also { AndroidColor.colorToHSV(initialColor.toArgb(), it) } }
    var hue by remember(value) { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember(value) { mutableFloatStateOf(initialHsv[1]) }
    var brightness by remember(value) { mutableFloatStateOf(initialHsv[2]) }
    var alpha by remember(value) { mutableIntStateOf(AndroidColor.alpha(initialColor.toArgb())) }
    val colorAreaDescription = stringResource(R.string.color_picker_area)
    val previewDescription = stringResource(R.string.color_picker_preview)
    val hueDescription = stringResource(R.string.color_picker_hue)
    val opacityDescription = stringResource(R.string.color_picker_opacity_value, (alpha / 255f * 100).roundToInt())
    val valid = parsePickerHex(hexText) != null
    val hueSliderState = rememberSliderState(hue, 0, 0f..360f)
    val alphaSliderState = rememberSliderState(alpha.toFloat(), 0, 0f..255f)
    // Keep slider thumbs in sync when the color changes via the area, presets, or hex field.
    if (hueSliderState.value != hue) hueSliderState.value = hue
    if (alphaSliderState.value != alpha.toFloat()) alphaSliderState.value = alpha.toFloat()

    fun setColor(color: Color, formatted: Boolean = true) {
        selectedColor = color
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(color.toArgb(), hsv)
        hue = hsv[0]
        saturation = hsv[1]
        brightness = hsv[2]
        alpha = AndroidColor.alpha(color.toArgb())
        if (formatted) hexText = color.toPickerHex()
    }

    fun setHsv(nextHue: Float = hue, nextSaturation: Float = saturation, nextBrightness: Float = brightness, nextAlpha: Int = alpha) {
        setColor(Color(AndroidColor.HSVToColor(nextAlpha, floatArrayOf(nextHue, nextSaturation, nextBrightness))))
    }

    val hexState = rememberTextFieldState(hexText)
    val hexInputTransformation = remember {
        InputTransformation {
            val raw = asCharSequence().toString()
            val cleaned = "#${raw.trim().removePrefix("#").filter { it.digitToIntOrNull(16) != null }.take(8)}"
            if (cleaned != raw) replace(0, length, cleaned)
        }
    }
    LaunchedEffect(hexState) {
        snapshotFlow { hexState.text.toString() }.collect { raw ->
            if (raw != hexText) {
                hexText = raw
                parsePickerHex(raw)?.let { setColor(it, formatted = false) }
            }
        }
    }
    LaunchedEffect(hexText) {
        if (hexState.text.toString() != hexText) hexState.setTextAndPlaceCursorAtEnd(hexText)
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().widthIn(max = 480.dp).padding(24.dp).heightIn(max = 640.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
        ) {
            Column(Modifier.fillMaxWidth().padding(24.dp)) {
                Text(stringResource(R.string.color_picker_title), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(16.dp))
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                            .semantics { contentDescription = previewDescription },
                    ) {
                        Checkerboard(Modifier.fillMaxSize())
                        Box(Modifier.fillMaxSize().background(selectedColor))
                    }

                    val hueColor = Color(AndroidColor.HSVToColor(floatArrayOf(hue, 1f, 1f)))
                    Box(
                        modifier = Modifier.fillMaxWidth().height(180.dp)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            .semantics {
                                contentDescription = colorAreaDescription
                                stateDescription = "${(saturation * 100).roundToInt()}%, ${(brightness * 100).roundToInt()}%"
                            }
                            .pointerInput(hue) {
                                fun update(position: Offset) {
                                    setHsv(
                                        nextSaturation = (position.x / size.width).coerceIn(0f, 1f),
                                        nextBrightness = (1f - position.y / size.height).coerceIn(0f, 1f),
                                    )
                                }
                                detectTapGestures { update(it) }
                            }
                            .pointerInput(hue) {
                                detectDragGestures { change, _ ->
                                    setHsv(
                                        nextSaturation = (change.position.x / size.width).coerceIn(0f, 1f),
                                        nextBrightness = (1f - change.position.y / size.height).coerceIn(0f, 1f),
                                    )
                                    change.consume()
                                }
                            },
                    ) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawRect(Brush.horizontalGradient(listOf(Color.White, hueColor)))
                            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                            val indicator = Offset(saturation * size.width, (1f - brightness) * size.height)
                            drawCircle(Color.White, radius = 9.dp.toPx(), center = indicator, style = Stroke(width = 2.dp.toPx()))
                            drawCircle(Color.Black.copy(alpha = 0.65f), radius = 10.dp.toPx(), center = indicator, style = Stroke(width = 1.dp.toPx()))
                        }
                    }

                    Text(stringResource(R.string.color_picker_hue))
                    Slider(
                        state = hueSliderState,
                        onValueChange = { setHsv(nextHue = it) },
                        modifier = Modifier.semantics { contentDescription = hueDescription },
                    )

                    Text(stringResource(R.string.color_picker_opacity, (alpha / 255f * 100).roundToInt()))
                    Slider(
                        state = alphaSliderState,
                        onValueChange = { setHsv(nextAlpha = it.roundToInt()) },
                        modifier = Modifier.semantics { contentDescription = opacityDescription },
                    )

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        presets.forEach { preset ->
                            val base = parsePickerHex(preset) ?: return@forEach
                            val argb = base.toArgb()
                            val swatch = Color(AndroidColor.argb(alpha, AndroidColor.red(argb), AndroidColor.green(argb), AndroidColor.blue(argb)))
                            val label = stringResource(R.string.event_editor_color_swatch, preset)
                            Box(
                                modifier = Modifier.size(40.dp).clip(CircleShape)
                                    .background(swatch)
                                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                    .selectable(
                                        selected = base.red == selectedColor.red && base.green == selectedColor.green && base.blue == selectedColor.blue,
                                        role = Role.RadioButton,
                                    ) { setColor(swatch) }
                                    .semantics { contentDescription = label },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (base.red == selectedColor.red && base.green == selectedColor.green && base.blue == selectedColor.blue) {
                                    androidx.compose.material3.Icon(Icons.Default.Check, contentDescription = null, tint = Color.White)
                                }
                            }
                        }
                    }

                    val hexLabel = stringResource(R.string.calendar_color_hex)
                    Column(
                        Modifier.fillMaxWidth()
                            .border(1.dp, if (valid) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.error, MaterialTheme.shapes.small)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(hexLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        BasicTextField(
                            state = hexState,
                            inputTransformation = hexInputTransformation,
                            lineLimits = TextFieldLineLimits.SingleLine,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                            modifier = Modifier.fillMaxWidth().testTag("colorPickerHex").semantics { contentDescription = hexLabel },
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        )
                        if (!valid) Text(stringResource(R.string.calendar_color_invalid), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.color_picker_cancel)) }
                    TextButton(enabled = valid, onClick = { parsePickerHex(hexText)?.let { onApply(it.toPickerHex()) } }) {
                        Text(stringResource(R.string.color_picker_apply))
                    }
                }
            }
        }
    }
}

@Composable
internal fun Checkerboard(modifier: Modifier = Modifier) {
    val first = MaterialTheme.colorScheme.surface
    val second = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier) {
        val tile = 10.dp.toPx()
        var y = 0f
        var row = 0
        while (y < size.height) {
            var x = 0f
            var column = 0
            while (x < size.width) {
                drawRect(if ((row + column) % 2 == 0) first else second, Offset(x, y), androidx.compose.ui.geometry.Size(tile, tile))
                x += tile
                column++
            }
            y += tile
            row++
        }
    }
}