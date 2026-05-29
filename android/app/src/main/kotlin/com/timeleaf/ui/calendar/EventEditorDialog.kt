package com.timeleaf.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.timeleaf.R
import com.timeleaf.data.repository.EventDraft
import com.timeleaf.domain.model.EventEditScope
import com.timeleaf.domain.model.EventStatus
import com.timeleaf.util.RecurrenceRule
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// ----- TimeTree palette ----------------------------------------------------
private val SurfaceBg = Color(0xFF101417)
private val CardBg = Color(0xFF1B2024)
private val Divider = Color(0xFF272E33)
private val Primary = Color(0xFF2EBD6B)
private val TextHigh = Color(0xFFE6EAEC)
private val TextMid = Color(0xFF9BA4AA)

private val LABEL_COLORS = listOf(
    "#2EBD6B", "#3FA6F7", "#F4B400", "#E94E4E",
    "#9C27B0", "#FF7043", "#26A69A", "#5C6BC0",
)

private val REMINDER_PRESETS = listOf(
    0 to R.string.event_reminder_at_start,
    5 to R.string.event_reminder_5min,
    15 to R.string.event_reminder_15min,
    60 to R.string.event_reminder_1h,
    1440 to R.string.event_reminder_1d,
)

/** Initial values consumed by [EventEditorDialog]. */
data class EventEditorInitialValues(
    val eventId: String? = null,
    val calendarId: String,
    val title: String = "",
    val description: String? = null,
    val startAt: Instant = LocalDateTime.now()
        .withMinute(0).withSecond(0).withNano(0).plusHours(1)
        .atZone(ZoneId.systemDefault()).toInstant(),
    val endAt: Instant = LocalDateTime.now()
        .withMinute(0).withSecond(0).withNano(0).plusHours(2)
        .atZone(ZoneId.systemDefault()).toInstant(),
    val allDay: Boolean = false,
    val location: String? = null,
    val url: String? = null,
    val labelColor: String? = null,
    val recurrenceRule: String? = null,
    val recurrenceUntil: Instant? = null,
    val reminderOffsets: List<Int> = emptyList(),
    val status: EventStatus = EventStatus.CONFIRMED,
    val isRecurringInstance: Boolean = false,
)

/**
 * TimeTree-styled bottom-sheet editor for an event. Renders icon rows for
 * each option, an "+"-row of chip buttons for optional fields and exposes a
 * scope picker when a recurring instance is being saved or deleted.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventEditorDialog(
    initial: EventEditorInitialValues,
    onDismiss: () -> Unit,
    onSave: (EventDraft, EventEditScope) -> Unit,
    onDelete: ((EventEditScope) -> Unit)? = null,
) {
    var title by rememberSaveable { mutableStateOf(initial.title) }
    var description by rememberSaveable { mutableStateOf(initial.description ?: "") }
    var allDay by rememberSaveable { mutableStateOf(initial.allDay) }
    var startAt by rememberSaveable { mutableStateOf(initial.startAt) }
    var endAt by rememberSaveable { mutableStateOf(initial.endAt) }
    var location by rememberSaveable { mutableStateOf(initial.location ?: "") }
    var url by rememberSaveable { mutableStateOf(initial.url ?: "") }
    var labelColor by rememberSaveable { mutableStateOf(initial.labelColor) }
    var recurrenceRule by rememberSaveable { mutableStateOf(initial.recurrenceRule) }
    var recurrenceUntil by rememberSaveable { mutableStateOf(initial.recurrenceUntil) }
    var status by rememberSaveable { mutableStateOf(initial.status) }
    var reminders by rememberSaveable { mutableStateOf(initial.reminderOffsets) }
    var showRecurrenceSheet by rememberSaveable { mutableStateOf(false) }
    var showReminderSheet by rememberSaveable { mutableStateOf(false) }
    var showColorSheet by rememberSaveable { mutableStateOf(false) }
    var showScopePicker by rememberSaveable { mutableStateOf<ScopePickerMode?>(null) }
    var urlError by rememberSaveable { mutableStateOf<String?>(null) }

    fun validateUrl(value: String): Boolean {
        if (value.isBlank()) { urlError = null; return true }
        val ok = runCatching { java.net.URI(value).also { it.toURL() } }.isSuccess
        urlError = if (ok) null else "Ungültige URL"
        return ok
    }

    fun buildDraft() = EventDraft(
        calendarId = initial.calendarId,
        title = title.trim(),
        description = description.ifBlank { null },
        startAt = startAt,
        endAt = endAt,
        allDay = allDay,
        location = location.ifBlank { null },
        url = url.ifBlank { null },
        labelColor = labelColor,
        recurrenceRule = recurrenceRule,
        recurrenceUntil = recurrenceUntil ?: RecurrenceRule.parseOrNull(recurrenceRule)?.until,
        reminderOffsets = reminders,
        status = status,
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(color = SurfaceBg, modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                EditorTopBar(
                    isEdit = initial.eventId != null,
                    canSave = title.isNotBlank() && urlError == null,
                    onClose = onDismiss,
                    onSave = {
                        if (!validateUrl(url)) return@EditorTopBar
                        if (initial.isRecurringInstance) {
                            showScopePicker = ScopePickerMode.SAVE
                        } else {
                            onSave(buildDraft(), EventEditScope.THIS)
                        }
                    },
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 0.dp, vertical = 8.dp),
                ) {
                    TitleField(value = title, onValueChange = { title = it })
                    DividerLine()

                    OptionRow(
                        icon = Icons.Default.DateRange,
                        label = stringResource(R.string.event_all_day),
                        trailing = {
                            Switch(
                                checked = allDay,
                                onCheckedChange = { allDay = it },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = Primary,
                                ),
                            )
                        },
                    )
                    DividerLine()

                    DateTimeRow(
                        label = stringResource(R.string.event_start),
                        instant = startAt,
                        allDay = allDay,
                        onChange = { startAt = it },
                    )
                    DividerLine()
                    DateTimeRow(
                        label = stringResource(R.string.event_end),
                        instant = endAt,
                        allDay = allDay,
                        onChange = { endAt = it },
                    )
                    DividerLine()

                    OptionRow(
                        icon = Icons.Default.Refresh,
                        label = stringResource(R.string.event_recurrence),
                        trailingText = describeRecurrence(recurrenceRule),
                        onClick = { showRecurrenceSheet = true },
                    )
                    DividerLine()

                    StatusRow(status = status, onChange = { status = it })
                    DividerLine()

                    OptionRow(
                        icon = Icons.Default.Settings,
                        label = stringResource(R.string.event_label_color),
                        trailing = {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(
                                        labelColor?.let { runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull() }
                                            ?: Color.Transparent,
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (labelColor == null) TextMid else Color.Transparent,
                                        shape = CircleShape,
                                    ),
                            )
                        },
                        onClick = { showColorSheet = true },
                    )
                    DividerLine()

                    // Reminders — TimeTree style "Sie werden erinnert im Voraus".
                    ReminderSection(
                        reminders = reminders,
                        onAdd = { showReminderSheet = true },
                        onRemove = { offset -> reminders = reminders - offset },
                    )
                    DividerLine()

                    UrlRow(value = url, error = urlError, onChange = {
                        url = it
                        validateUrl(it)
                    })
                    DividerLine()

                    OptionalFieldsRow(
                        location = location,
                        onLocationChange = { location = it },
                    )

                    if (initial.eventId != null && onDelete != null) {
                        Spacer(Modifier.height(24.dp))
                        TextButton(
                            onClick = {
                                if (initial.isRecurringInstance) {
                                    showScopePicker = ScopePickerMode.DELETE
                                } else {
                                    onDelete(EventEditScope.THIS)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                stringResource(R.string.event_delete),
                                color = Color(0xFFE94E4E),
                            )
                        }
                    }
                    Spacer(Modifier.height(48.dp))
                }
            }

            if (showRecurrenceSheet) {
                RecurrenceSheet(
                    current = RecurrenceRule.parseOrNull(recurrenceRule),
                    onDismiss = { showRecurrenceSheet = false },
                    onPicked = { rule ->
                        recurrenceRule = rule?.toRRuleString()
                        recurrenceUntil = rule?.until
                        showRecurrenceSheet = false
                    },
                )
            }
            if (showReminderSheet) {
                ReminderPickerSheet(
                    selected = reminders,
                    onDismiss = { showReminderSheet = false },
                    onConfirm = { reminders = it; showReminderSheet = false },
                )
            }
            if (showColorSheet) {
                ColorPickerSheet(
                    selected = labelColor,
                    onDismiss = { showColorSheet = false },
                    onPicked = { labelColor = it; showColorSheet = false },
                )
            }
            showScopePicker?.let { mode ->
                EditScopePicker(
                    isDelete = mode == ScopePickerMode.DELETE,
                    onDismiss = { showScopePicker = null },
                    onPicked = { scope ->
                        showScopePicker = null
                        if (mode == ScopePickerMode.DELETE) onDelete?.invoke(scope)
                        else onSave(buildDraft(), scope)
                    },
                )
            }
        }
    }
}

private enum class ScopePickerMode { SAVE, DELETE }

// ---------------------------------------------------------------------------
// Top bar
// ---------------------------------------------------------------------------
@Composable
private fun EditorTopBar(
    isEdit: Boolean,
    canSave: Boolean,
    onClose: () -> Unit,
    onSave: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceBg)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onClose) {
            Icon(Icons.Default.Close, contentDescription = "Close", tint = TextHigh)
        }
        Text(
            text = stringResource(
                if (isEdit) R.string.event_editor_title_edit else R.string.event_editor_title_new
            ),
            color = TextHigh,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onSave, enabled = canSave) {
            Text(
                stringResource(R.string.event_save),
                color = if (canSave) Primary else TextMid,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
    DividerLine()
}

// ---------------------------------------------------------------------------
// Rows
// ---------------------------------------------------------------------------
@Composable
private fun TitleField(value: String, onValueChange: (String) -> Unit) {
    BasicEditorText(
        value = value,
        onValueChange = onValueChange,
        placeholder = stringResource(R.string.event_title_placeholder),
        textSize = 20.sp,
        bold = true,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
    )
}

@Composable
private fun OptionRow(
    icon: ImageVector,
    label: String,
    trailing: (@Composable () -> Unit)? = null,
    trailingText: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = Primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, color = TextHigh, modifier = Modifier.weight(1f))
        if (trailingText != null) {
            Text(trailingText, color = TextMid, fontSize = 14.sp)
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
private fun DateTimeRow(
    label: String,
    instant: Instant,
    allDay: Boolean,
    onChange: (Instant) -> Unit,
) {
    val local = LocalDateTime.ofInstant(instant, ZoneId.systemDefault())
    val dateText = local.format(DateTimeFormatter.ofPattern("EE, d. MMM yyyy", Locale.GERMAN))
    val timeText = local.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"))

    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.DateRange, null, tint = Primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, color = TextMid, modifier = Modifier.width(56.dp))
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                dateText,
                color = TextHigh,
                modifier = Modifier
                    .clickable { showDatePicker = true }
                    .padding(8.dp),
            )
            if (!allDay) {
                Text(
                    timeText,
                    color = TextHigh,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable { showTimePicker = true }
                        .padding(8.dp),
                )
            }
        }
    }

    if (showDatePicker) {
        SimpleDatePickerDialog(
            initial = local.toLocalDate(),
            onDismiss = { showDatePicker = false },
            onPicked = { picked ->
                val merged = LocalDateTime.of(picked, local.toLocalTime())
                onChange(merged.atZone(ZoneId.systemDefault()).toInstant())
                showDatePicker = false
            },
        )
    }
    if (showTimePicker) {
        SimpleTimePickerDialog(
            initial = local.toLocalTime(),
            onDismiss = { showTimePicker = false },
            onPicked = { picked ->
                val merged = LocalDateTime.of(local.toLocalDate(), picked)
                onChange(merged.atZone(ZoneId.systemDefault()).toInstant())
                showTimePicker = false
            },
        )
    }
}

@Composable
private fun StatusRow(status: EventStatus, onChange: (EventStatus) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Check, null, tint = Primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(stringResource(R.string.event_status), color = TextHigh, modifier = Modifier.weight(1f))
        SingleChoiceSegmentedButtonRow {
            EventStatus.entries.forEachIndexed { i, s ->
                SegmentedButton(
                    selected = status == s,
                    onClick = { onChange(s) },
                    shape = SegmentedButtonDefaults.itemShape(i, EventStatus.entries.size),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = Primary,
                        activeContentColor = Color.White,
                        inactiveContainerColor = CardBg,
                        inactiveContentColor = TextMid,
                    ),
                ) {
                    Text(stringResource(when (s) {
                        EventStatus.CONFIRMED -> R.string.event_status_confirmed
                        EventStatus.TENTATIVE -> R.string.event_status_tentative
                        EventStatus.CANCELLED -> R.string.event_status_cancelled
                    }))
                }
            }
        }
    }
}

@Composable
private fun ReminderSection(
    reminders: List<Int>,
    onAdd: () -> Unit,
    onRemove: (Int) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Notifications, null, tint = Primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(16.dp))
            Text(stringResource(R.string.event_reminders), color = TextHigh, modifier = Modifier.weight(1f))
            TextButton(onClick = onAdd) {
                Text("+", color = Primary, fontSize = 20.sp)
            }
        }
        reminders.forEach { offset ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 38.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.event_reminder_lead_in, formatReminderLabel(offset)),
                    color = TextMid,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { onRemove(offset) }) {
                    Icon(Icons.Default.Close, null, tint = TextMid, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun UrlRow(value: String, error: String?, onChange: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Star, null, tint = Primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(16.dp))
            Text(stringResource(R.string.event_url), color = TextHigh, modifier = Modifier.width(80.dp))
            BasicEditorText(
                value = value,
                onValueChange = onChange,
                placeholder = "https://...",
                keyboardType = KeyboardType.Uri,
                modifier = Modifier.weight(1f),
            )
        }
        if (error != null) {
            Text(error, color = Color(0xFFE94E4E), fontSize = 12.sp, modifier = Modifier.padding(start = 38.dp, top = 4.dp))
        }
    }
}

@Composable
private fun OptionalFieldsRow(location: String, onLocationChange: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.LocationOn, null, tint = Primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(stringResource(R.string.event_location), color = TextHigh, modifier = Modifier.width(80.dp))
        BasicEditorText(
            value = location,
            onValueChange = onLocationChange,
            placeholder = stringResource(R.string.event_location_placeholder),
            modifier = Modifier.weight(1f),
        )
    }
    DividerLine()
    // "+"-row of chip buttons for optional fields (visible-only for parity
    // with TimeTree; the actual editors are already wired above or are
    // tracked in follow-up tickets).
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        listOf(
            R.string.event_chip_recurrence,
            R.string.event_chip_countdown,
            R.string.event_chip_url,
            R.string.event_chip_note,
            R.string.event_chip_file,
        ).forEach { resId ->
            AssistChip(
                onClick = { /* opens the appropriate editor above or is tracked in follow-up tickets */ },
                label = { Text(stringResource(resId), color = TextHigh) },
                colors = AssistChipDefaults.assistChipColors(containerColor = CardBg),
                leadingIcon = {
                    Icon(Icons.Default.Add, null, tint = Primary, modifier = Modifier.size(16.dp))
                },
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Sheets
// ---------------------------------------------------------------------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecurrenceSheet(
    current: RecurrenceRule?,
    onDismiss: () -> Unit,
    onPicked: (RecurrenceRule?) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = CardBg) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.event_recurrence), color = TextHigh, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(16.dp))
            val presets = listOf(
                null to R.string.event_recurrence_never,
                RecurrenceRule(RecurrenceRule.Frequency.DAILY) to R.string.event_recurrence_daily,
                RecurrenceRule(RecurrenceRule.Frequency.WEEKLY) to R.string.event_recurrence_weekly,
                RecurrenceRule(RecurrenceRule.Frequency.MONTHLY) to R.string.event_recurrence_monthly,
                RecurrenceRule(RecurrenceRule.Frequency.YEARLY) to R.string.event_recurrence_yearly,
            )
            presets.forEach { (rule, label) ->
                val selected = (rule == null && current == null) ||
                    (rule != null && current?.frequency == rule.frequency && current.byDay.isEmpty() && current.interval == 1)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPicked(rule) }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(label), color = TextHigh, modifier = Modifier.weight(1f))
                    if (selected) Icon(Icons.Default.Check, null, tint = Primary)
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.event_recurrence_custom_hint),
                color = TextMid,
                fontSize = 12.sp,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderPickerSheet(
    selected: List<Int>,
    onDismiss: () -> Unit,
    onConfirm: (List<Int>) -> Unit,
) {
    var current by remember { mutableStateOf(selected.toSet()) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = CardBg) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.event_reminders), color = TextHigh, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(16.dp))
            REMINDER_PRESETS.forEach { (offset, labelRes) ->
                val checked = offset in current
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            current = if (checked) current - offset else current + offset
                        }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(labelRes), color = TextHigh, modifier = Modifier.weight(1f))
                    Checkbox(
                        checked = checked,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(checkedColor = Primary),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = { onConfirm(current.sorted()) },
                colors = ButtonDefaults.buttonColors(containerColor = Primary),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.event_save)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColorPickerSheet(
    selected: String?,
    onDismiss: () -> Unit,
    onPicked: (String?) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = CardBg) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.event_label_color), color = TextHigh, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LABEL_COLORS.forEach { hex ->
                    val color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrNull() ?: return@forEach
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(color)
                            .clickable { onPicked(hex) }
                            .border(
                                width = if (selected == hex) 2.dp else 0.dp,
                                color = TextHigh,
                                shape = CircleShape,
                            ),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = { onPicked(null) }) {
                Text(stringResource(R.string.event_label_color_none), color = TextMid)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun EditScopePicker(
    isDelete: Boolean,
    onDismiss: () -> Unit,
    onPicked: (EventEditScope) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardBg,
        title = {
            Text(
                stringResource(if (isDelete) R.string.event_scope_delete_title else R.string.event_scope_save_title),
                color = TextHigh,
            )
        },
        text = {
            Column {
                ScopeRow(R.string.event_scope_this) { onPicked(EventEditScope.THIS) }
                ScopeRow(R.string.event_scope_this_and_future) { onPicked(EventEditScope.THIS_AND_FUTURE) }
                ScopeRow(R.string.event_scope_all) { onPicked(EventEditScope.ALL) }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.event_cancel), color = TextMid) }
        },
    )
}

@Composable
private fun ScopeRow(labelRes: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(labelRes), color = TextHigh)
    }
}

// ---------------------------------------------------------------------------
// Helpers
// ---------------------------------------------------------------------------
@Composable
private fun DividerLine() {
    HorizontalDivider(color = Divider, thickness = 0.5.dp)
}

@Composable
private fun BasicEditorText(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    textSize: androidx.compose.ui.unit.TextUnit = 16.sp,
    bold: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    androidx.compose.foundation.text.BasicTextField(
        value = value,
        onValueChange = onValueChange,
        textStyle = androidx.compose.ui.text.TextStyle(
            color = TextHigh,
            fontSize = textSize,
            fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        ),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(Primary),
        modifier = modifier,
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(placeholder, color = TextMid, fontSize = textSize)
                }
                inner()
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SimpleDatePickerDialog(
    initial: LocalDate,
    onDismiss: () -> Unit,
    onPicked: (LocalDate) -> Unit,
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneId.of("UTC")).toInstant().toEpochMilli(),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let {
                    onPicked(Instant.ofEpochMilli(it).atZone(ZoneId.of("UTC")).toLocalDate())
                }
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    ) { DatePicker(state = state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SimpleTimePickerDialog(
    initial: LocalTime,
    onDismiss: () -> Unit,
    onPicked: (LocalTime) -> Unit,
) {
    val prefs = com.timeleaf.ui.settings.LocalUserPreferences.current
    val is24h = com.timeleaf.ui.settings.FormatPrefs.is24Hour(prefs.timeFormat)
    val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = is24h)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { onPicked(LocalTime.of(state.hour, state.minute)) }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
        text = { TimePicker(state = state) },
        containerColor = CardBg,
    )
}

@Composable
private fun describeRecurrence(rule: String?): String {
    val parsed = RecurrenceRule.parseOrNull(rule) ?: return stringResource(R.string.event_recurrence_never)
    return when (parsed.frequency) {
        RecurrenceRule.Frequency.DAILY -> stringResource(R.string.event_recurrence_daily)
        RecurrenceRule.Frequency.WEEKLY -> stringResource(R.string.event_recurrence_weekly)
        RecurrenceRule.Frequency.MONTHLY -> stringResource(R.string.event_recurrence_monthly)
        RecurrenceRule.Frequency.YEARLY -> stringResource(R.string.event_recurrence_yearly)
    }
}

@Composable
private fun formatReminderLabel(minutes: Int): String = when {
    minutes == 0 -> stringResource(R.string.event_reminder_at_start_short)
    minutes < 60 -> stringResource(R.string.event_reminder_minutes_before, minutes)
    minutes < 1440 -> stringResource(R.string.event_reminder_hours_before, minutes / 60)
    else -> stringResource(R.string.event_reminder_days_before, minutes / 1440)
}
