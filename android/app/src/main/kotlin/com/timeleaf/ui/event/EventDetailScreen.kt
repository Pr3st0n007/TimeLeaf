package com.timeleaf.ui.event

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import com.timeleaf.R
import com.timeleaf.domain.model.EventComment
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TimeTreeGreen = Color(0xFF2F855A)
private val SurfaceBg = Color(0xFFFAFAFA)
private val Divider = Color(0xFFEEEEEE)
private val TextHigh = Color(0xFF1A1A1A)
private val TextMid = Color(0xFF6B7280)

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
    val currentUserId by viewModel.currentUserId.collectAsState()
    val snackbar = remember { SnackbarHostState() }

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
                            Icons.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.event_detail_back),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.White,
                    titleContentColor = TextHigh,
                    navigationIconContentColor = TimeTreeGreen,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            CommentInputBar(
                enabled = currentUserId != null,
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
            EventDetailsSection(event = event)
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

@Composable
private fun EventDetailsSection(event: com.timeleaf.domain.model.Event?) {
    Surface(color = Color.White) {
        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
            Text(
                text = stringResource(R.string.event_detail_section_details),
                style = MaterialTheme.typography.labelMedium,
                color = TextMid,
            )
            Spacer(Modifier.height(8.dp))
            if (event == null) {
                Text(
                    text = stringResource(R.string.event_detail_loading),
                    color = TextMid,
                )
                return@Surface
            }
            Text(
                text = event.title,
                style = MaterialTheme.typography.titleLarge,
                color = TextHigh,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = formatRange(event.startAt, event.endAt, event.allDay),
                style = MaterialTheme.typography.bodyMedium,
                color = TextMid,
            )
            event.location?.takeIf { it.isNotBlank() }?.let { loc ->
                Spacer(Modifier.height(4.dp))
                Text(text = loc, style = MaterialTheme.typography.bodyMedium, color = TextMid)
            }
        }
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

    val bubbleColor = if (isOwn) TimeTreeGreen else Color.White
    val textColor = if (isOwn) Color.White else TextHigh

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
                            modifier = Modifier.size(28.dp).testTag("comment_overflow_${comment.id}"),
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
private fun AvatarCircle(seed: String, color: Color = Color(0xFFB0BEC5)) {
    val initial = seed.firstOrNull()?.uppercaseChar()?.toString().orEmpty()
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = initial, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun CommentInputBar(
    enabled: Boolean,
    onSend: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    Surface(color = Color.White, shadowElevation = 2.dp) {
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
                    focusedContainerColor = Color(0xFFF3F4F6),
                    unfocusedContainerColor = Color(0xFFF3F4F6),
                    disabledContainerColor = Color(0xFFF3F4F6),
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
                shape = RoundedCornerShape(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            val canSend = enabled && text.isNotBlank()
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(if (canSend) TimeTreeGreen else Color(0xFFCBD5E0)),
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
                        Icons.Filled.Send,
                        contentDescription = stringResource(R.string.comment_send_cd),
                        tint = Color.White,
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
