package com.timeleaf.ui.event

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import com.timeleaf.R
import com.timeleaf.data.network.EventAttachmentDto
import com.timeleaf.data.repository.ReactionsRepository
import com.timeleaf.domain.model.EventComment
import com.timeleaf.ui.settings.CalendarRemindersDialog
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

private val TimeTreeGreen: Color
    @Composable get() = MaterialTheme.colorScheme.primary
private val SurfaceBg: Color
    @Composable get() = MaterialTheme.colorScheme.background
private val Divider: Color
    @Composable get() = MaterialTheme.colorScheme.outlineVariant
private val TextHigh: Color
    @Composable get() = MaterialTheme.colorScheme.onSurface
private val TextMid: Color
    @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

/**
 * TimeTree-styled event detail screen (T-D1). Renders the event title at
 * the top, the chat-style comments list below, and a sticky input bar at
 * the bottom. Own comments are right-aligned green bubbles; comments from
 * other members are left-aligned with the author avatar.
 *
 * The reactions/activity sections referenced in the design are not part of
 * T-D1 and intentionally omitted — they will land with T-D2 and T-D3.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventDetailScreen(
    navController: NavHostController,
    eventId: String,
    viewModel: EventDetailViewModel = hiltViewModel(),
) {
    val event by viewModel.event.collectAsState()
    val comments by viewModel.comments.collectAsState()
    val state by viewModel.state.collectAsState()
    val reactionsState by viewModel.reactionsState.collectAsState()
    val currentUserId by viewModel.currentUserId.collectAsState()
    val attachments by viewModel.attachments.collectAsState()
    val attachmentsLoading by viewModel.attachmentsLoading.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var showCollaboration by remember { mutableStateOf(false) }
    var showReminderSettings by remember { mutableStateOf(false) }
    if (showReminderSettings) CalendarRemindersDialog(eventId = eventId, onDismiss = { showReminderSettings = false })
    if (showCollaboration) EventCollaborationDialog(eventId = eventId, onDismiss = { showCollaboration = false })

    LaunchedEffect(state.error) {
        val error = state.error
        if (error != null) {
            snackbar.showSnackbar(error)
            viewModel.clearError()
        }
    }

    Scaffold(
        containerColor = SurfaceBg,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = event?.title ?: stringResource(R.string.event_detail_title),
                        maxLines = 1,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.event_detail_back),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = TextHigh,
                    navigationIconContentColor = TimeTreeGreen,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            CommentInputBar(
                enabled = currentUserId != null && event?.visibility == "full",
                onSend = { viewModel.send(it) },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(SurfaceBg),
        ) {
            EventDetailsSection(
                event = event,
                attachments = attachments,
                attachmentsLoading = attachmentsLoading,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.5f, false),
            )
            HorizontalDivider(color = Divider)
            if (event != null) TextButton(onClick = { showCollaboration = true }) { Text("Participation and privacy") }
            if (event != null) TextButton(onClick = { showReminderSettings = true }) { Text(stringResource(R.string.reminder_event_mode)) }
            if (event?.visibility == "full") {
            ReactionsBar(
                aggregates = reactionsState.aggregates,
                enabled = currentUserId != null,
                onToggle = { emoji -> viewModel.toggleReaction(emoji) },
            )
            HorizontalDivider(color = Divider)
            CommentsSection(
                comments = comments,
                currentUserId = currentUserId,
                hasMore = state.hasMore,
                loading = state.loading,
                onLoadMore = { viewModel.loadOlder() },
                onEdit = { id, body -> viewModel.edit(id, body) },
                onDelete = { id -> viewModel.delete(id) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            )
            }
        }
    }
}

@Composable
private fun EventDetailsSection(
    event: com.timeleaf.domain.model.Event?,
    attachments: List<EventAttachmentDto>,
    attachmentsLoading: Boolean,
    modifier: Modifier = Modifier,
) {
    val uriHandler = LocalUriHandler.current
    
    Surface(color = MaterialTheme.colorScheme.surface, modifier = modifier) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .padding(0.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.event_detail_section_details),
                    style = MaterialTheme.typography.labelMedium,
                    color = TextMid,
                )
            }

            if (event == null) {
                item {
                    Text(
                        text = stringResource(R.string.event_detail_loading),
                        color = TextMid,
                    )
                }
                return@LazyColumn
            }

            item {
                Text(
                    text = event.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextHigh,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            item {
                Text(
                    text = formatRange(event.startAt, event.endAt, event.allDay),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMid,
                )
            }

            event.location?.takeIf { it.isNotBlank() }?.let {
                item {
                    Text(text = it, style = MaterialTheme.typography.bodyMedium, color = TextMid)
                }
            }

            event.description?.takeIf { it.isNotBlank() }?.let {
                item {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMid,
                    )
                }
            }

            event.url?.takeIf { it.isNotBlank() }?.let { url ->
                item {
                    Text(
                        text = "🔗 Link",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMid,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = url,
                        style = MaterialTheme.typography.bodySmall,
                        color = TimeTreeGreen,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier
                            .clickable { uriHandler.openUri(url) }
                            .padding(4.dp),
                    )
                }
            }

            event.recurrenceRule?.takeIf { it.isNotBlank() }?.let { rrule ->
                item {
                    Text(
                        text = "🔄 Wiederholung",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMid,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = formatRecurrenceRule(rrule),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextHigh,
                    )
                }
            }

            if (attachments.isNotEmpty() || attachmentsLoading) {
                item {
                    Text(
                        text = "📎 Dateien",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMid,
                    )
                }
            }

            if (attachmentsLoading) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    }
                }
            }

            items(attachments) { attachment ->
                AttachmentRow(attachment = attachment, onOpen = { url -> uriHandler.openUri(url) })
            }
        }
    }
}

@Composable
private fun AttachmentRow(
    attachment: EventAttachmentDto,
    onOpen: (String) -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onOpen("/events/${attachment.event_id}/attachments/${attachment.id}/download") }
            .border(1.dp, Divider, RoundedCornerShape(8.dp)),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "📄",
                style = MaterialTheme.typography.titleMedium,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = attachment.original_name,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextHigh,
                    maxLines = 1,
                )
                Text(
                    text = "${attachment.mime_type} · ${formatBytes(attachment.size_bytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMid,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun formatRecurrenceRule(rrule: String): String {
    // Simple RRULE formatter - handles common patterns
    return when {
        rrule.contains("FREQ=DAILY") -> "Täglich"
        rrule.contains("FREQ=WEEKLY") -> {
            if (rrule.contains("BYDAY=")) "Wöchentlich" else "Jede Woche"
        }
        rrule.contains("FREQ=MONTHLY") -> "Monatlich"
        rrule.contains("FREQ=YEARLY") -> "Jährlich"
        else -> rrule
    }
}

private fun formatBytes(bytes: Long): String {
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> "${bytes / (1024 * 1024)} MB"
    }
}

@Composable
private fun CommentsSection(
    comments: List<EventComment>,
    currentUserId: String?,
    hasMore: Boolean,
    loading: Boolean,
    onLoadMore: () -> Unit,
    onEdit: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()

    // When the user scrolls to the *top* of the (reverse-rendered) list we
    // ask for older comments. `reverseLayout=true` so the freshest message
    // sits at the bottom of the visible area, just like TimeTree.
    val shouldLoadMore by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            hasMore && !loading && total > 0 && last >= total - 1
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) onLoadMore()
    }

    if (comments.isEmpty() && !loading) {
        Box(
            modifier = modifier.padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = stringResource(R.string.comment_empty),
                color = TextMid,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        return
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .background(SurfaceBg)
            .testTag("comments_list"),
        reverseLayout = true,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(comments, key = { it.id }) { comment ->
            CommentRow(
                comment = comment,
                isOwn = comment.authorId == currentUserId,
                onEdit = { newBody -> onEdit(comment.id, newBody) },
                onDelete = { onDelete(comment.id) },
            )
        }
        if (hasMore) {
            item("load_more") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (loading) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                    } else {
                        TextButton(onClick = onLoadMore) {
                            Text(stringResource(R.string.comment_load_more))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentRow(
    comment: EventComment,
    isOwn: Boolean,
    onEdit: (String) -> Unit,
    onDelete: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var editValue by remember { mutableStateOf(comment.body) }
    var confirmDelete by remember { mutableStateOf(false) }

    val bubbleColor = if (isOwn) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface
    val textColor = if (isOwn) MaterialTheme.colorScheme.onPrimaryContainer else TextHigh

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isOwn) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        if (!isOwn) {
            AvatarCircle(seed = comment.authorId)
            Spacer(Modifier.width(8.dp))
        }
        Column(
            horizontalAlignment = if (isOwn) Alignment.End else Alignment.Start,
            modifier = Modifier.widthIn(max = 280.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(bubbleColor)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                if (editing) {
                    OutlinedTextField(
                        value = editValue,
                        onValueChange = { editValue = it },
                        modifier = Modifier.widthIn(min = 200.dp),
                        singleLine = false,
                        maxLines = 6,
                    )
                } else {
                    Text(text = comment.body, color = textColor, fontSize = 14.sp)
                }
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = formatTimestamp(comment.createdAt),
                    color = TextMid,
                    fontSize = 11.sp,
                )
                if (comment.updatedAt != comment.createdAt) {
                    Text(
                        text = " · ${stringResource(R.string.comment_edited_marker)}",
                        color = TextMid,
                        fontSize = 11.sp,
                    )
                }
                if (isOwn && !editing) {
                    Box {
                        IconButton(
                            onClick = { showMenu = true },
                            modifier = Modifier.size(48.dp).testTag("comment_overflow_${comment.id}"),
                        ) {
                            Icon(
                                Icons.Filled.MoreVert,
                                contentDescription = stringResource(R.string.comment_overflow_cd),
                                tint = TextMid,
                            )
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.comment_action_edit)) },
                                onClick = {
                                    showMenu = false
                                    editing = true
                                    editValue = comment.body
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.comment_action_delete)) },
                                onClick = {
                                    showMenu = false
                                    confirmDelete = true
                                },
                            )
                        }
                    }
                }
            }
            if (editing) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { editing = false; editValue = comment.body }) {
                        Text(stringResource(R.string.comment_action_cancel))
                    }
                    TextButton(
                        onClick = {
                            editing = false
                            if (editValue.trim() != comment.body) onEdit(editValue)
                        },
                    ) { Text(stringResource(R.string.comment_action_save)) }
                }
            }
        }
        if (isOwn) {
            Spacer(Modifier.width(8.dp))
            AvatarCircle(seed = comment.authorId, color = TimeTreeGreen)
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.comment_delete_confirm_title)) },
            text = { Text(stringResource(R.string.comment_delete_confirm_body)) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) {
                    Text(stringResource(R.string.comment_action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.comment_action_cancel))
                }
            },
        )
    }
}

@Composable
private fun AvatarCircle(seed: String, color: Color = MaterialTheme.colorScheme.secondaryContainer) {
    val initial = seed.firstOrNull()?.uppercaseChar()?.toString().orEmpty()
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = initial, color = if (color.luminance() > 0.5f) Color(0xFF18251D) else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun CommentInputBar(
    enabled: Boolean,
    onSend: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.imePadding()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(stringResource(R.string.comment_input_hint), color = TextMid) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("comment_input"),
                singleLine = false,
                maxLines = 4,
                enabled = enabled,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
                shape = MaterialTheme.shapes.small,
            )
            Spacer(Modifier.width(8.dp))
            val canSend = enabled && text.isNotBlank()
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(if (canSend) TimeTreeGreen else MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                IconButton(
                    onClick = {
                        if (canSend) {
                            onSend(text)
                            text = ""
                        }
                    },
                    enabled = canSend,
                    modifier = Modifier.testTag("comment_send"),
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.Send,
                        contentDescription = stringResource(R.string.comment_send_cd),
                        tint = if (canSend) MaterialTheme.colorScheme.onPrimary else TextMid,
                    )
                }
            }
        }
    }
}

// ---- formatters ---------------------------------------------------------

private val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
private val DATE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM. HH:mm", Locale.getDefault())
private val RANGE_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d. MMM, HH:mm", Locale.getDefault())

private fun formatTimestamp(at: Instant): String {
    val zoned = at.atZone(ZoneId.systemDefault())
    val today = Instant.now().atZone(ZoneId.systemDefault()).toLocalDate()
    return if (zoned.toLocalDate() == today) TIME_FMT.format(zoned) else DATE_FMT.format(zoned)
}

private fun formatRange(start: Instant, end: Instant, allDay: Boolean): String {
    val zoneId = ZoneId.systemDefault()
    val s = start.atZone(zoneId)
    val e = end.atZone(zoneId)
    if (allDay) {
        val dateOnly = DateTimeFormatter.ofPattern("EEE d. MMM", Locale.getDefault())
        return dateOnly.format(s)
    }
    val startStr = RANGE_DATE.format(s)
    val endStr = if (s.toLocalDate() == e.toLocalDate()) TIME_FMT.format(e) else RANGE_DATE.format(e)
    return "$startStr – $endStr"
}

// ---- T-D2: reactions bar -------------------------------------------------

/** Curated default emoji set shown in the picker bottom-sheet. Ordered to
 *  match the TimeTree app's reaction set. */
private val DEFAULT_REACTION_EMOJIS = listOf("👍", "❤️", "😂", "😮", "😢", "🎉", "🙏", "🔥")

/** Horizontal chip row rendered under the event-details section. Renders
 *  one chip per distinct emoji (`{emoji} {count}`) plus an "Add" chip at
 *  the end that opens the [ReactionPickerSheet]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReactionsBar(
    aggregates: List<ReactionsRepository.Aggregate>,
    enabled: Boolean,
    onToggle: (String) -> Unit,
) {
    var showSheet by remember { mutableStateOf(false) }
    val scrollState = androidx.compose.foundation.rememberScrollState()
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .horizontalScroll(scrollState)
                .testTag("reactions_bar"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (aggregate in aggregates) {
                ReactionChip(
                    aggregate = aggregate,
                    enabled = enabled,
                    onClick = { onToggle(aggregate.emoji) },
                )
            }
            AddReactionChip(enabled = enabled, onClick = { showSheet = true })
        }
    }
    if (showSheet) {
        ReactionPickerSheet(
            onDismiss = { showSheet = false },
            onPick = { emoji ->
                showSheet = false
                onToggle(emoji)
            },
        )
    }
}

@Composable
private fun ReactionChip(
    aggregate: ReactionsRepository.Aggregate,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val mine = aggregate.reactedByMe
    val container = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
    val border = if (mine) TimeTreeGreen else Divider
    val textColor = if (mine) TimeTreeGreen else TextHigh
    val cd = stringResource(R.string.reaction_chip_cd, aggregate.emoji, aggregate.count)
    Row(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(container)
            .border(width = if (mine) 1.5.dp else 1.dp, color = border, shape = RoundedCornerShape(16.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .testTag("reaction_chip_${aggregate.emoji}")
            .semantics { contentDescription = cd },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text = aggregate.emoji, fontSize = 14.sp)
        Text(
            text = aggregate.count.toString(),
            fontSize = 13.sp,
            color = textColor,
            fontWeight = if (mine) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun AddReactionChip(enabled: Boolean, onClick: () -> Unit) {
    val cd = stringResource(R.string.reaction_add_cd)
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, Divider, CircleShape)
            .clickable(enabled = enabled) { onClick() }
            .testTag("reaction_add")
            .semantics { contentDescription = cd },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.Add,
            contentDescription = null,
            tint = TextMid,
            modifier = Modifier.size(18.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReactionPickerSheet(
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var custom by remember { mutableStateOf("") }
    var showCustom by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                text = stringResource(R.string.reaction_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                color = TextHigh,
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (emoji in DEFAULT_REACTION_EMOJIS) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .clickable {
                                scope.launch { sheetState.hide() }
                                onPick(emoji)
                            }
                            .testTag("reaction_sheet_$emoji"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = emoji, fontSize = 22.sp)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            if (!showCustom) {
                TextButton(onClick = { showCustom = true }) {
                    Text(stringResource(R.string.reaction_sheet_more))
                }
            } else {
                OutlinedTextField(
                    value = custom,
                    onValueChange = { if (it.length <= 16) custom = it },
                    placeholder = { Text(stringResource(R.string.reaction_sheet_custom_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("reaction_sheet_custom"),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.reaction_sheet_cancel))
                    }
                    TextButton(
                        enabled = custom.isNotBlank(),
                        onClick = {
                            val picked = custom.trim()
                            if (picked.isNotEmpty()) {
                                scope.launch { sheetState.hide() }
                                onPick(picked)
                            }
                        },
                    ) { Text(stringResource(R.string.reaction_sheet_apply)) }
                }
            }
        }
    }
}
