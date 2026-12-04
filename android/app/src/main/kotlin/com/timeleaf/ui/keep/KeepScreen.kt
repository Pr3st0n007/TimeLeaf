package com.timeleaf.ui.keep

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChatBubbleOutline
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.domain.model.Memo
import com.timeleaf.R
import com.timeleaf.ui.calendar.parseHexColor
import com.timeleaf.ui.uiDeps
import com.timeleaf.ui.shared.CompactTopAppBar
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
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
    viewModel: KeepViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val discussionState by viewModel.discussion.collectAsStateWithLifecycle()
    val calendars by viewModel.calendars.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val currentUserId = remember { SessionStore.userId(context) }
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current
    val fallbackColor = MaterialTheme.colorScheme.primary

    var composerText by remember { mutableStateOf("") }
    var editingMemo by remember { mutableStateOf<Memo?>(null) }
    var deletingMemo by remember { mutableStateOf<Memo?>(null) }
    var defaultApplied by remember { mutableStateOf(false) }
    val composerFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var discussionMemo by remember { mutableStateOf<Memo?>(null) }

    SideEffect {
        if (editingMemo == null) {
            unsavedChangesGuard.register(
                isDirty = composerText.isNotBlank(),
                saving = uiState.isSending,
                discard = { composerText = "" },
            )
        }
    }
    DisposableEffect(unsavedChangesGuard) {
        onDispose { unsavedChangesGuard.unregister() }
    }

    LaunchedEffect(calendars, uiState.selectedCalendarId) {
        val selectionUnavailable = uiState.selectedCalendarId != null && calendars.none { it.id == uiState.selectedCalendarId }
        if ((!defaultApplied || selectionUnavailable) && calendars.isNotEmpty()) {
            val profile = runCatching {
                withContext(Dispatchers.IO) { context.uiDeps().api().getMe().data }
            }.getOrNull()
            val preferredId = profile?.defaultMemoCalendarId
                ?: calendars.firstOrNull { it.isDefault && it.ownerId == currentUserId }?.id
                ?: calendars.firstOrNull { it.isDefault }?.id
                ?: calendars.first().id
            viewModel.selectCalendar(preferredId)
            defaultApplied = true
        }
    }

    Scaffold(
        topBar = {
            CompactTopAppBar(
                title = { Text(stringResource(R.string.keep_title), style = MaterialTheme.typography.titleLarge) },
                actions = {
                    IconButton(
                        onClick = viewModel::refresh,
                        enabled = !uiState.isLoading && uiState.selectedCalendarId != null,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.keep_refresh_memos))
                    }
                }
            )
        },
        bottomBar = {
            MemoComposer(
                text = composerText,
                onTextChange = { composerText = it },
                enabled = uiState.selectedCalendarId != null && !uiState.isSending,
                isSending = uiState.isSending,
                onAdd = { viewModel.addMemo(composerText) { composerText = "" } },
                focusRequester = composerFocus,
                modifier = Modifier.imePadding(),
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
                        .padding(horizontal = 16.dp, vertical = 2.dp),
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
                    Text(
                        pluralStringResource(R.plurals.keep_memo_count, uiState.memos.size, uiState.memos.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            uiState.error?.let { err ->
                Row(
                    modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer).padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(err, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = viewModel::refresh, enabled = !uiState.isLoading) { Text(stringResource(R.string.keep_retry)) }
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
                                stringResource(if (calendars.isEmpty()) R.string.keep_no_calendars else R.string.keep_no_memos),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (uiState.selectedCalendarId != null) {
                                TextButton(onClick = {
                                    composerFocus.requestFocus()
                                    keyboard?.show()
                                }) { Text(stringResource(R.string.keep_new_memo)) }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(uiState.memos, key = { it.id }) { memo ->
                            MemoCard(
                                memo = memo,
                                isOwn = memo.authorId == currentUserId,
                                onEdit = { editingMemo = memo },
                                onDelete = { deletingMemo = memo },
                                onDiscussion = {
                                    viewModel.loadDiscussion(memo.id)
                                    discussionMemo = memo
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    val memoToEdit = editingMemo
    if (memoToEdit != null) {
        var editText by remember(memoToEdit.id) { mutableStateOf(memoToEdit.body) }
        var savingEdit by remember(memoToEdit.id) { mutableStateOf(false) }
        val requestEditDismiss = { unsavedChangesGuard.requestLeave { editingMemo = null } }
        SideEffect {
            unsavedChangesGuard.register(
                isDirty = editText != memoToEdit.body,
                saving = savingEdit || uiState.isUpdating,
                discard = { editText = memoToEdit.body },
            )
        }
        DisposableEffect(unsavedChangesGuard, memoToEdit.id) {
            onDispose { unsavedChangesGuard.unregister() }
        }
        ModalBottomSheet(onDismissRequest = requestEditDismiss) {
            Column(
                modifier = Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.keep_edit_memo), style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(
                    value = editText,
                    label = { Text(stringResource(R.string.keep_memo_label)) },
                    onValueChange = { input -> editText = input.take(MEMO_MAX_LENGTH) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 8,
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = requestEditDismiss) { Text(stringResource(R.string.event_cancel)) }
                    TextButton(
                        enabled = editText.isNotBlank() && !savingEdit && !uiState.isUpdating,
                        onClick = {
                            savingEdit = true
                            viewModel.updateMemo(memoToEdit.id, editText) { saved ->
                                savingEdit = false
                                if (saved) editingMemo = null
                            }
                        },
                    ) { Text(stringResource(R.string.event_save)) }
                }
            }
        }
    }

    val memoToDelete = deletingMemo
    if (memoToDelete != null) {
        AlertDialog(
            onDismissRequest = { deletingMemo = null },
            title = { Text(stringResource(R.string.keep_delete_memo_title)) },
            text = { Text(stringResource(R.string.keep_delete_memo_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteMemo(memoToDelete.id)
                        deletingMemo = null
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) { Text(stringResource(R.string.keep_delete_memo)) }
            },
            dismissButton = {
                TextButton(onClick = { deletingMemo = null }) { Text(stringResource(R.string.event_cancel)) }
            },
        )
    }

    discussionMemo?.let { memo ->
        MemoDiscussionSheet(
            memo = memo,
            state = discussionState,
            onDismiss = {
                discussionMemo = null
                viewModel.clearDiscussion()
            },
            onAddComment = viewModel::addComment,
            onToggleReaction = viewModel::toggleReaction,
            onRetry = { viewModel.loadDiscussion(memo.id) },
        )
    }
}

@Composable
internal fun MemoComposer(
    text: String,
    onTextChange: (String) -> Unit,
    enabled: Boolean,
    isSending: Boolean,
    onAdd: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        HorizontalDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { input -> onTextChange(input.take(MEMO_MAX_LENGTH)) },
                placeholder = { Text(stringResource(R.string.keep_add_memo)) },
                supportingText = {
                    if (text.isNotEmpty()) Text("${text.length} / $MEMO_MAX_LENGTH")
                },
                modifier = Modifier.weight(1f).focusRequester(focusRequester),
                maxLines = 4,
                minLines = 1,
                enabled = enabled,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onAdd() }),
            )
            FilledIconButton(
                modifier = Modifier.size(48.dp),
                onClick = onAdd,
                enabled = text.isNotBlank() && enabled && !isSending,
            ) {
                if (isSending) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.keep_add_memo_action))
                }
            }
        }
    }
}

@Composable
internal fun MemoCard(
    memo: Memo,
    isOwn: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onDiscussion: () -> Unit,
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
            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp, end = 4.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        memo.authorName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(
                        relativeTimestamp(memo.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (isOwn) {
                        Box {
                            IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(40.dp)) {
                                Icon(
                                    Icons.Default.MoreVert,
                                    contentDescription = stringResource(R.string.keep_memo_actions),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.keep_edit_action)) },
                                    onClick = { menuOpen = false; onEdit() },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.keep_delete_memo)) },
                                    onClick = { menuOpen = false; onDelete() },
                                )
                            }
                        }
                    }
                }
                Text(memo.body, style = MaterialTheme.typography.bodyMedium)
                TextButton(
                    onClick = onDiscussion,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(pluralStringResource(R.plurals.keep_comment_count, memo.commentsCount, memo.commentsCount))
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun MemoDiscussionSheet(
    memo: Memo,
    state: MemoDiscussionState,
    onDismiss: () -> Unit,
    onAddComment: (String, () -> Unit) -> Unit,
    onToggleReaction: (String) -> Unit,
    onRetry: () -> Unit,
) {
    var commentText by remember(state.memoId) { mutableStateOf("") }
    var showReactionMenu by remember { mutableStateOf(false) }
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current
    val requestDismiss = { unsavedChangesGuard.requestLeave(onDismiss) }
    SideEffect {
        unsavedChangesGuard.register(isDirty = commentText.isNotBlank(), saving = state.isSending, discard = {
            commentText = ""
        })
    }
    DisposableEffect(unsavedChangesGuard, state.memoId) {
        onDispose { unsavedChangesGuard.unregister() }
    }
    val reactionChoices = listOf("👍", "❤️", "😂", "🎉", "🤔", "👏")
    val visibleReactions = state.reactions.map { it.emoji }

    ModalBottomSheet(
        onDismissRequest = requestDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.85f).imePadding(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(stringResource(R.string.keep_discussion), style = MaterialTheme.typography.titleLarge)
                Text(
                    text = memo.body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    visibleReactions.forEach { emoji ->
                        val reaction = state.reactions.firstOrNull { it.emoji == emoji }
                        FilterChip(
                            selected = reaction?.reactedByMe == true,
                            onClick = { onToggleReaction(emoji) },
                            enabled = emoji !in state.reactionsInProgress,
                            label = {
                                Text(
                                    if (reaction == null) emoji else "$emoji ${reaction.count}",
                                    maxLines = 1,
                                )
                            },
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { showReactionMenu = true },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.Default.Add, contentDescription = stringResource(R.string.keep_add_reaction))
                        }
                        DropdownMenu(
                            expanded = showReactionMenu,
                            onDismissRequest = { showReactionMenu = false },
                        ) {
                            reactionChoices.forEach { emoji ->
                                DropdownMenuItem(
                                    text = { Text(emoji) },
                                    onClick = {
                                        showReactionMenu = false
                                        onToggleReaction(emoji)
                                    },
                                )
                            }
                        }
                    }
                }
            }
            HorizontalDivider()
            if (state.error != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        state.error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.keep_retry)) }
                }
            }
            if (state.isLoading) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (state.comments.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        "No comments yet. Start the conversation.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(state.comments, key = { it.id }) { comment ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                modifier = Modifier.size(36.dp).clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    comment.authorName.firstOrNull()?.uppercaseChar()?.toString().orEmpty(),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(comment.authorName, style = MaterialTheme.typography.labelLarge)
                                    Text(
                                        relativeTimestamp(comment.createdAt),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(comment.body, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = commentText,
                    onValueChange = { commentText = it.take(4000) },
                    placeholder = { Text(stringResource(R.string.keep_add_comment)) },
                    modifier = Modifier.weight(1f),
                    minLines = 1,
                    maxLines = 4,
                    enabled = !state.isSending,
                )
                FilledIconButton(
                    onClick = {
                        onAddComment(commentText) { commentText = "" }
                    },
                    enabled = commentText.isNotBlank() && !state.isSending,
                    modifier = Modifier.size(48.dp),
                ) {
                    if (state.isSending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.keep_post_comment))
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
