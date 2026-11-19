package com.timeleaf.ui.calendar

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import com.timeleaf.R
import com.timeleaf.domain.model.GermanFederalStates

@Composable
internal fun GermanPublicHolidayFilterControls(
    selectedStates: Set<String>,
    visible: Boolean,
    enabled: Boolean,
    onVisibleChange: (Boolean) -> Unit,
    onSelectedStatesChange: (Set<String>) -> Unit,
) {
    var showStatePicker by rememberSaveable { mutableStateOf(false) }
    val selectedLabel = if (selectedStates.isEmpty()) {
        stringResource(R.string.calendar_holidays_nationwide)
    } else {
        pluralStringResource(
            R.plurals.calendar_holidays_states_selected,
            selectedStates.size,
            selectedStates.size,
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = visible,
            onClick = { onVisibleChange(!visible) },
            enabled = enabled,
            modifier = Modifier.heightIn(min = 48.dp),
            label = { Text(stringResource(R.string.calendar_holidays)) },
        )
        OutlinedButton(
            onClick = { showStatePicker = true },
            enabled = enabled,
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Text(selectedLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

    if (showStatePicker) {
        GermanPublicHolidayStatesDialog(
            selectedStates = selectedStates,
            onDismiss = { showStatePicker = false },
            onConfirm = {
                onSelectedStatesChange(it)
                showStatePicker = false
            },
        )
    }
}

@Composable
private fun GermanPublicHolidayStatesDialog(
    selectedStates: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (Set<String>) -> Unit,
) {
    var draft by remember(selectedStates) { mutableStateOf(selectedStates) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.calendar_holidays_select_states)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.calendar_holidays_nationwide_hint),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                ) {
                    GermanFederalStates.all.forEach { state ->
                        val checked = state.code in draft
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .toggleable(
                                    value = checked,
                                    role = Role.Checkbox,
                                    onValueChange = { selected ->
                                        draft = if (selected) draft + state.code else draft - state.code
                                    },
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Text(state.name, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(draft) }) {
                Text(stringResource(R.string.tasks_field_save))
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { draft = emptySet() }) {
                    Text(stringResource(R.string.calendar_holidays_nationwide))
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.tasks_field_cancel))
                }
            }
        },
    )
}
