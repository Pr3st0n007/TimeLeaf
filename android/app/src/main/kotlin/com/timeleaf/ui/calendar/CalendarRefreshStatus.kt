package com.timeleaf.ui.calendar

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.timeleaf.R
import com.timeleaf.ui.util.userFacingErrorResource

internal data class CalendarRefreshPresentation(
    @StringRes val messageResource: Int?,
    val isFailure: Boolean,
    val retryAvailable: Boolean,
)

internal fun calendarRefreshPresentation(
    incomplete: Boolean,
    mayBeStale: Boolean,
    failure: Throwable?,
): CalendarRefreshPresentation = when {
    incomplete -> CalendarRefreshPresentation(
        messageResource = calendarRefreshFailureResource(failure),
        isFailure = true,
        retryAvailable = true,
    )
    mayBeStale -> CalendarRefreshPresentation(
        messageResource = R.string.calendar_data_may_be_stale,
        isFailure = false,
        retryAvailable = false,
    )
    else -> CalendarRefreshPresentation(
        messageResource = null,
        isFailure = false,
        retryAvailable = false,
    )
}

@StringRes
internal fun calendarRefreshFailureResource(failure: Throwable?): Int {
    if (failure == null) return R.string.calendar_refresh_failed
    val resource = userFacingErrorResource(failure)
    return if (resource == R.string.common_error_generic) {
        R.string.calendar_refresh_failed
    } else {
        resource
    }
}

@Composable
internal fun CalendarRefreshStatus(
    message: String,
    isFailure: Boolean,
    retryAvailable: Boolean,
    retryLabel: String,
    onRetry: () -> Unit,
    compact: Boolean = false,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("calendar-data-status")
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        if (!compact) {
            CalendarDataStatus(
                message = message,
                retryAvailable = retryAvailable,
                retryLabel = retryLabel,
                onRetry = onRetry,
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(start = 16.dp, end = 4.dp)
                    .testTag("calendar-data-status-compact"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (isFailure) Icons.Outlined.ErrorOutline else Icons.Outlined.Info,
                    contentDescription = null,
                    tint = if (isFailure) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(18.dp)
                        .testTag(if (isFailure) "calendar-data-status-failed" else "calendar-data-status-stale"),
                )
                Text(
                    text = message,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isFailure) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (retryAvailable) {
                    TextButton(onClick = onRetry) { Text(retryLabel) }
                }
            }
        }
    }
}
