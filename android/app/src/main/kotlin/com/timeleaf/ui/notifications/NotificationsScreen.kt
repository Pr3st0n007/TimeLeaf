package com.timeleaf.ui.notifications

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.timeleaf.R
import com.timeleaf.data.repository.Notification
import java.time.Duration
import java.time.Instant

private val TimeTreeGreen = Color(0xFF2F855A)
private val UnreadBackground = Color(0xFFF1FAF5)
private val ReadBackground = Color(0xFFFFFFFF)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(
    navController: NavController,
    viewModel: NotificationsViewModel = hiltViewModel(),
) {
    val items by viewModel.items.collectAsState()
    val ui by viewModel.uiState.collectAsState()

    LaunchedEffect(Unit) { viewModel.refresh() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.notifications_title),
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                actions = {
                    TextButton(
                        onClick = { viewModel.markAllRead() },
                        enabled = items.any { it.isUnread },
                    ) {
                        Icon(
                            Icons.Filled.Done,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.notifications_mark_all_read))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = TimeTreeGreen,
                    titleContentColor = Color.White,
                    actionIconContentColor = Color.White,
                ),
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                items.isEmpty() && ui.isRefreshing -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = TimeTreeGreen)
                    }
                }
                items.isEmpty() -> EmptyState()
                else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(items, key = { it.id }) { notification ->
                        NotificationRow(
                            notification = notification,
                            onClick = {
                                viewModel.markRead(notification.id)
                                handleDeepLink(navController, notification)
                            },
                        )
                        HorizontalDivider(color = Color(0xFFEFEFEF))
                    }
                }
            }
            ui.errorMessage?.let { msg ->
                Snackbar(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(16.dp),
                ) { Text(msg) }
            }
        }
    }
}

@Composable
private fun EmptyState() {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Filled.Notifications,
            contentDescription = null,
            tint = TimeTreeGreen.copy(alpha = 0.6f),
            modifier = Modifier.size(72.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.notifications_empty),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NotificationRow(notification: Notification, onClick: () -> Unit) {
    val background = if (notification.isUnread) UnreadBackground else ReadBackground
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(background)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Avatar(typeKey = notification.type)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                notification.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (notification.isUnread) FontWeight.Bold else FontWeight.Medium,
            )
            if (notification.body.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    notification.body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                relativeTime(notification.createdAt),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
            )
        }
        if (notification.isUnread) {
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(TimeTreeGreen),
            )
        }
    }
}

@Composable
private fun Avatar(typeKey: String) {
    val (bg, letter) = when (typeKey) {
        "invite" -> TimeTreeGreen to "I"
        "reminder" -> Color(0xFF2B6CB0) to "R"
        "update" -> Color(0xFFB7791F) to "U"
        "comment" -> Color(0xFF6B46C1) to "C"
        "reaction" -> Color(0xFFC53030) to "♥"
        else -> Color(0xFF4A5568) to "•"
    }
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Text(letter, color = Color.White, fontWeight = FontWeight.Bold)
    }
}

private fun handleDeepLink(navController: NavController, notification: Notification) {
    when {
        notification.eventId != null -> navController.navigate("calendar")
        notification.calendarId != null -> navController.navigate("calendar")
        notification.type == "invite" -> {
            // Invite-Screen noch nicht implementiert — siehe T-A4 offene Punkte.
        }
        else -> { /* no-op */ }
    }
}

private fun relativeTime(epochMillis: Long): String {
    val now = Instant.now().toEpochMilli()
    val diff = Duration.ofMillis(now - epochMillis)
    val seconds = diff.seconds
    return when {
        seconds < 60 -> "gerade eben"
        seconds < 3_600 -> "vor ${seconds / 60} Min."
        seconds < 86_400 -> "vor ${seconds / 3_600} Std."
        seconds < 604_800 -> "vor ${seconds / 86_400} T."
        else -> "vor ${seconds / 604_800} Wo."
    }
}
