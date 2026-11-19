package com.timeleaf.ui.notifications

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.timeleaf.R
import com.timeleaf.data.repository.Notification
import com.timeleaf.ui.shared.CompactTopAppBar
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun NotificationsScreen(navController: NavController) {
    val viewModel: NotificationsViewModel = hiltViewModel()
    val notifications by viewModel.items.collectAsState()
    val state by viewModel.uiState.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val currentUserId = SessionStore.userId(context)
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current
    var navigationError by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(30_000.milliseconds)
                viewModel.refresh()
            }
        }
    }
    
    Scaffold(
        topBar = {
            CompactTopAppBar(
                title = { Text(stringResource(R.string.reminder_notifications)) },
                actions = {
                    IconButton(
                        onClick = viewModel::refresh,
                        enabled = !state.isRefreshing,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.reminder_refresh))
                    }
                    if (notifications.any { it.isUnread }) {
                        TextButton(onClick = viewModel::markAllRead, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.reminder_read_all))
                        }
                    }
                }
            )
        }
    ) { paddingValues ->
        if (notifications.isEmpty() && state.errorResource == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentAlignment = Alignment.Center
            ) {
                Column(modifier = Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.Notifications,
                        contentDescription = null,
                        modifier = Modifier.size(40.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    if (state.isRefreshing) {
                        CircularProgressIndicator(Modifier.size(24.dp))
                        Spacer(Modifier.height(12.dp))
                    }
                    Text(
                        if (state.isRefreshing) stringResource(R.string.reminder_refresh) else stringResource(R.string.reminder_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                if (state.isRefreshing) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (state.readSyncError) item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                        Text(stringResource(R.string.notification_read_sync_failed), color = MaterialTheme.colorScheme.error)
                        if (state.pendingReadCount > 0) Text(
                            state.pendingReadCount.toString(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                        )
                        TextButton(onClick = viewModel::retryPendingReads, enabled = !state.retryingReadSync) {
                            Icon(Icons.Default.Refresh, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.notification_retry))
                        }
                    }
                }
                if (navigationError) item {
                    Text(
                        stringResource(R.string.notification_target_unavailable),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (state.errorResource != null) item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                        state.errorResource?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                        TextButton(onClick = viewModel::refresh, enabled = !state.isRefreshing) {
                            Icon(Icons.Default.Refresh, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.reminder_refresh))
                        }
                    }
                }
                if (notifications.isNotEmpty()) item {
                    val unreadCount = notifications.count { it.isUnread }
                    Text(
                        if (unreadCount > 0) {
                            pluralStringResource(R.plurals.notification_unread_count, unreadCount, unreadCount)
                        }
                        else stringResource(R.string.notification_all_read),
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(notifications.sortedBy { if (it.calendarReminder && it.confirmedAt == null) 0 else 1 }, key = { it.id }) { notification ->
                    val targetRoute = notificationTargetRoute(notification, currentUserId)
                    val invitationOutcome = resolvedInvitationOutcome(notification)
                    val openTarget = {
                        if (targetRoute == null && invitationOutcome == null) {
                            navigationError = true
                        } else if (targetRoute != null) {
                            unsavedChangesGuard.requestLeave {
                                val route = if (notification.targetType == "calendar" &&
                                    isCalendarInvitation(notification)) {
                                    "$targetRoute&fromInbox=true"
                                } else {
                                    targetRoute
                                }
                                navController.navigate(route)
                            }
                        }
                    }
                    NotificationCard(notification, state.actionPending,
                        canOpen = targetRoute != null,
                        onConfirm = { viewModel.reminderAction(notification.id) },
                        onSnooze = { viewModel.reminderAction(notification.id, it) },
                        onOpen = openTarget,
                        onMarkRead = { viewModel.markRead(notification.id) })
                }
            }
        }
    }
}

@Composable
private fun NotificationCard(
    notification: Notification,
    pending: Boolean,
    canOpen: Boolean,
    onConfirm: () -> Unit,
    onSnooze: (Long) -> Unit,
    onOpen: () -> Unit,
    onMarkRead: () -> Unit,
) {
    var snoozeOpen by remember { mutableStateOf(false) }
    val readStateDescription = stringResource(
        if (notification.isUnread) R.string.notification_unread else R.string.notification_read,
    )
    Surface(
        onClick = onOpen,
        enabled = canOpen,
        modifier = Modifier.fillMaxWidth().semantics {
            stateDescription = readStateDescription
        },
        color = if (!notification.isUnread)
                MaterialTheme.colorScheme.surface
            else
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = if (notification.isUnread) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
            ) {
            Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
            Icon(
                when (notification.type) {
                    "event_invite" -> Icons.Default.Event
                    "calendar_invite" -> Icons.Default.CalendarMonth
                    "task_assigned" -> Icons.Default.CheckCircle
                    else -> if (notification.calendarReminder) Icons.Default.NotificationsActive else Icons.Default.Info
                },
                contentDescription = null,
                tint = if (notification.isUnread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            }
            }
            Column(modifier = Modifier.weight(1f)) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        notificationTypeTitle(notification.type),
                        maxLines = 3,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (notification.isUnread) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    if (notification.title.isNotBlank()) {
                        Text(
                            notification.title,
                            maxLines = 3,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    notification.recurrenceScope?.let { scope ->
                        if (scope in setOf("series", "occurrence", "this_and_future")) {
                            Text(
                                stringResource(
                                    when (scope) {
                                        "series" -> R.string.notification_series
                                        "this_and_future" -> R.string.notification_this_and_future
                                        else -> R.string.notification_occurrence
                                    },
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    notification.participant?.let { participant ->
                        val participationLabel = stringResource(
                            if (participant) R.string.notification_participant else R.string.notification_viewer,
                        )
                        val responseLabel = notification.responseStatus?.let { status ->
                            stringResource(when (status) {
                                "accepted" -> R.string.notification_response_accepted
                                "declined" -> R.string.notification_response_declined
                                "tentative" -> R.string.notification_response_tentative
                                "pending" -> R.string.notification_response_pending
                                else -> R.string.notification_response_status
                            })
                        }
                        Text(
                            if (responseLabel == null) participationLabel
                            else "$participationLabel · ${stringResource(R.string.notification_response_status)}: $responseLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    invitationOutcomeMessage(notification)?.let { outcome ->
                        Text(
                            text = stringResource(outcome),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        (if (notification.isUnread) stringResource(R.string.notification_unread) + " · " else "") +
                            Instant.ofEpochMilli(notification.occurrenceStart ?: notification.createdAt)
                            .atZone(ZoneId.systemDefault())
                            .format(DateTimeFormatter.ofPattern("MMM d, HH:mm")),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(6.dp))
                if (notification.body.isNotBlank()) {
                    Text(
                        notification.body,
                        maxLines = 3,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (notification.calendarReminder) {
                    if (notification.confirmedAt != null) Text(stringResource(R.string.reminder_confirmed), color = MaterialTheme.colorScheme.primary)
                    else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = onConfirm, enabled = !pending) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.reminder_confirm))
                        }
                        Box {
                            OutlinedButton(onClick = { snoozeOpen = true }, enabled = !pending) {
                                Icon(Icons.Default.Snooze, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.reminder_snooze))
                            }
                            DropdownMenu(expanded = snoozeOpen, onDismissRequest = { snoozeOpen = false }) {
                                listOf(60L to R.string.reminder_in_hour, 1440L to R.string.reminder_in_day, 10080L to R.string.reminder_in_week).forEach { (minutes, label) ->
                                    DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = { snoozeOpen = false; onSnooze(minutes) })
                                }
                            }
                        }
                        }
                        notification.nextReminderAt?.let {
                            Text(stringResource(R.string.reminder_next, Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (canOpen && notification.eventId != null) TextButton(onClick = onOpen) {
                    Icon(Icons.Default.Event, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.reminder_open_event))
                }
                if (!canOpen && notification.isUnread) {
                    TextButton(onClick = onMarkRead, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.notification_mark_read))
                    }
                }
            }

        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}

internal fun invitationOutcomeMessage(notification: Notification): Int? =
    when (resolvedInvitationOutcome(notification)) {
        "accepted" -> R.string.notification_invitation_accepted
        "declined" -> R.string.notification_invitation_declined
        "withdrawn" -> R.string.notification_invitation_withdrawn
        "deleted_calendar" -> R.string.notification_invitation_deleted_calendar
        "unknown" -> R.string.notification_invitation_unknown
        "unavailable" -> R.string.notification_invitation_unavailable
        else -> null
    }

@Composable
private fun notificationTypeTitle(type: String): String = stringResource(
    when (type) {
        "new_event" -> R.string.notification_type_new_event
        "event_update", "update" -> R.string.notification_type_event_update
        "invite", "calendar_invite" -> R.string.notification_type_calendar_invite
        "reminder" -> R.string.notification_type_reminder
        "task_assignment" -> R.string.notification_type_task_assignment
        "event_activity", "comment", "reaction" -> R.string.notification_type_event_activity
        "calendar_membership" -> R.string.notification_type_calendar_membership
        "event_unavailable" -> R.string.notification_type_unavailable
        else -> R.string.reminder_notifications
    }
)
