package com.timeleaf.ui.keep

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.domain.model.Memo
import com.timeleaf.ui.calendar.parseHexColor
import com.timeleaf.ui.uiDeps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val MEMO_MAX_LENGTH = 2000

/** TimeTree-style "Keep" screen: shared memos per calendar (T-E2). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeepScreen(
    navController: NavController,
    viewModel: KeepViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val calendars by viewModel.calendars.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val currentUserId = remember { SessionStore.userId(context) }
    val fallbackColor = MaterialTheme.colorScheme.primary

    var composerText by remember { mutableStateOf("") }
    var editingMemo by remember { mutableStateOf<Memo?>(null) }
    var deletingMemo by remember { mutableStateOf<Memo?>(null) }
    var defaultApplied by remember { mutableStateOf(false) }
    val composerFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    LaunchedEffect(calendars, uiState.selectedCalendarId) {
        val selectionUnavailable = uiState.selectedCalendarId != null && calendars.none { it.id == uiState.selectedCalendarId }
        if ((!defaultApplied || selectionUnavailable) && calendars.isNotEmpty()) {
            val profile = runCatching {
                withContext(Dispatchers.IO) { context.uiDeps().api().getMe().data }
            }.getOrNull()
            val preferredId = profile?.default_memo_calendar_id
                ?: calendars.firstOrNull { it.isDefault && it.ownerId == currentUserId }?.id
                ?: calendars.firstOrNull { it.isDefault }?.id
                ?: calendars.first().id
            viewModel.selectCalendar(preferredId)
            defaultApplied = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Keep", style = MaterialTheme.typography.headlineMedium) },
                actions = {
                    IconButton(onClick = viewModel::refresh, enabled = !uiState.isLoading && uiState.selectedCalendarId != null) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh memos")
                    }
                },
            )
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
        ) {
            // Calendar selector (single-select chips, same styling as the
            // calendar filter row on the calendar screen).
            if (calendars.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    calendars.forEach { cal ->
                        val color = parseHexColor(cal.color, fallbackColor)
                        val selected = cal.id == uiState.selectedCalendarId
                        FilterChip(
                            selected = selected,
                            onClick = { viewModel.selectCalendar(cal.id) },
                            label = { Text(cal.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp)) },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(if (selected) color else color.copy(alpha = 0.35f))
                                        .border(1.dp, color, CircleShape),
                                )
                            },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    calendars.firstOrNull { it.id == uiState.selectedCalendarId }?.name ?: "Memos",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${uiState.memos.size} ${if (uiState.memos.size == 1) "memo" else "memos"}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            uiState.error?.let { err ->
                Row(
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(err, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = viewModel::refresh, enabled = !uiState.isLoading) { Text("Retry") }
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                if (uiState.isLoading && uiState.memos.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else if (uiState.memos.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(modifier = Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.AutoMirrored.Filled.StickyNote2,
                                contentDescription = null,
                                modifier = Modifier.size(40.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                if (calendars.isEmpty()) "No calendars available" else "No memos yet",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (uiState.selectedCalendarId != null) {
                                TextButton(onClick = {
                                    composerFocus.requestFocus()
                                    keyboard?.show()
                                }) { Text("New memo") }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(uiState.memos, key = { it.id }) { memo ->
                            MemoCard(
                                memo = memo,
                                isOwn = memo.authorId == currentUserId,
                                onEdit = { editingMemo = memo },
                                onDelete = { deletingMemo = memo },
                            )
                        }
                    }
                }
            }

            // Composer pinned to the bottom.
            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = composerText,
                    onValueChange = { input ->
                        composerText = input.take(MEMO_MAX_LENGTH)
                    },
                    label = { Text("New memo") },
                    placeholder = { Text("Add a memo…") },
                    supportingText = {
                        if (composerText.isNotEmpty()) Text("${composerText.length} / $MEMO_MAX_LENGTH")
                    },
                    modifier = Modifier.weight(1f).focusRequester(composerFocus),
                    maxLines = 4,
                    enabled = uiState.selectedCalendarId != null && !uiState.isSending,
                )
                FilledIconButton(
                    modifier = Modifier.padding(bottom = 24.dp).size(48.dp),
                    onClick = {
                        viewModel.addMemo(composerText)
                        composerText = ""
                    },
                    enabled = composerText.isNotBlank() &&
                        uiState.selectedCalendarId != null &&
                        !uiState.isSending,
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Add memo")
                }
            }
        }
    }

    val memoToEdit = editingMemo
    if (memoToEdit != null) {
        var editText by remember(memoToEdit.id) { mutableStateOf(memoToEdit.body) }
        AlertDialog(
            onDismissRequest = { editingMemo = null },
            title = { Text("Edit memo") },
            text = {
                OutlinedTextField(
                    value = editText,
                    label = { Text("Memo") },
                    onValueChange = { input -> editText = input.take(MEMO_MAX_LENGTH) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = editText.isNotBlank(),
                    onClick = {
                        viewModel.updateMemo(memoToEdit.id, editText)
                        editingMemo = null
                    },
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { editingMemo = null }) { Text("Cancel") }
            },
        )
    }

    val memoToDelete = deletingMemo
    if (memoToDelete != null) {
        AlertDialog(
            onDismissRequest = { deletingMemo = null },
            title = { Text("Delete memo?") },
            text = { Text("This memo will be removed for everyone with access.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteMemo(memoToDelete.id)
                        deletingMemo = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deletingMemo = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun MemoCard(
    memo: Memo,
    isOwn: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        memo.authorName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        relativeTimestamp(memo.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    memo.body,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
            if (isOwn) {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = "Memo actions",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Edit") },
                            onClick = {
                                menuOpen = false
                                onEdit()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Delete") },
                            onClick = {
                                menuOpen = false
                                onDelete()
                            },
                        )
                    }
                }
            }
        }
    }
}

/** Compact relative timestamp: "just now", "5m ago", "3h ago", "2d ago", else a date. */
private fun relativeTimestamp(instant: Instant, now: Instant = Instant.now()): String {
    val elapsed = Duration.between(instant, now)
    return when {
        elapsed.toMinutes() < 1 -> "just now"
        elapsed.toHours() < 1 -> "${elapsed.toMinutes()}m ago"
        elapsed.toDays() < 1 -> "${elapsed.toHours()}h ago"
        elapsed.toDays() < 7 -> "${elapsed.toDays()}d ago"
        else -> instant.atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("MMM d, yyyy"))
    }
}
