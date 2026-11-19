package com.timeleaf.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timeleaf.domain.model.GermanPublicHoliday
import com.timeleaf.domain.model.GermanFederalStates
import com.timeleaf.R

@Composable
internal fun PublicHolidayLabel(
    holiday: GermanPublicHoliday,
    modifier: Modifier = Modifier,
    showJurisdiction: Boolean = false,
    clipHeight: Dp? = null,
    metrics: MonthChipMetrics? = null,
    centerContent: Boolean = false,
) {
    val jurisdiction = when {
        !showJurisdiction || holiday.applicableStates.isEmpty() -> null
        holiday.isNationwide -> stringResource(R.string.calendar_holiday_nationwide)
        else -> {
            val names = GermanFederalStates.all
                .filter { it.code in holiday.applicableStates }
                .joinToString { it.name }
            stringResource(R.string.calendar_holiday_applies_in, names)
        }
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(if (clipHeight != null) Modifier.height(clipHeight) else Modifier.heightIn(min = 18.dp))
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.tertiaryContainer)
            .testTag("holiday-clip-${holiday.date}-${holiday.name}")
            .semantics {
                contentDescription = listOfNotNull(holiday.name, jurisdiction).joinToString(", ")
            }
            .padding(horizontal = 4.dp, vertical = if (clipHeight != null) 0.dp else 2.dp),
        contentAlignment = if (centerContent) Alignment.Center else Alignment.TopStart,
    ) {
        Column(
            modifier = if (centerContent) Modifier.fillMaxWidth() else Modifier,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            horizontalAlignment = if (centerContent) Alignment.CenterHorizontally else Alignment.Start,
        ) {
            Text(
                text = holiday.name,
                modifier = if (centerContent) Modifier.fillMaxWidth() else Modifier,
                style = metrics?.let {
                    MaterialTheme.typography.labelSmall.copy(fontSize = it.fontSize.sp, lineHeight = it.lineHeight.sp)
                } ?: MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                textAlign = if (centerContent) TextAlign.Center else null,
                maxLines = 1,
                softWrap = !centerContent,
                overflow = TextOverflow.Ellipsis,
            )
            if (jurisdiction != null) {
                Spacer(Modifier.height(1.dp))
                Text(
                    text = jurisdiction,
                    modifier = if (centerContent) Modifier.fillMaxWidth() else Modifier,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    textAlign = if (centerContent) TextAlign.Center else null,
                )
            }
        }
    }
}

@Composable
internal fun CalendarDataStatus(
    message: String,
    retryAvailable: Boolean,
    retryLabel: String,
    onRetry: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        if (retryAvailable) TextButton(onClick = onRetry) { Text(retryLabel) }
    }
}
