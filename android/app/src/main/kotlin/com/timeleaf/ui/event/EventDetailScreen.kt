package com.timeleaf.ui.event

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddReaction
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavHostController
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.EventAttachmentDto
import com.timeleaf.data.network.EventAttendeeDto
import com.timeleaf.data.repository.EventDeleteResult
import com.timeleaf.data.repository.ReactionsRepository
import com.timeleaf.domain.model.EventComment
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventStatus
import com.timeleaf.ui.settings.LocalUserPreferences
import com.timeleaf.ui.shared.AccountAvatar
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.settings.CalendarRemindersDialog
import com.timeleaf.ui.calendar.parseHexColor
import com.timeleaf.ui.calendar.EventEditorDialog
import com.timeleaf.ui.Screen
import com.timeleaf.ui.navigateBackFromEventDetail
import com.timeleaf.ui.uiDeps
import com.timeleaf.ui.util.userFacingErrorMessage
import com.timeleaf.util.RecurrenceRule
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
internal fun EventDetailSystemBackHandler(
    widgetReturnDate: String?,
    onBack: () -> Unit,
) {
    BackHandler(enabled = widgetReturnDate != null, onBack = onBack)
}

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

internal const val EVENT_DELETE_MESSAGE_KEY = "event_delete_message"

internal enum class NotificationOccurrenceResolution {
    AVAILABLE,
    SERIES_FALLBACK,
    UNAVAILABLE,
}

internal suspend fun resolveNotificationOccurrence(
    event: Event?,
    eventId: String,
    occurrenceStart: Instant,
    exactOccurrenceExists: suspend (String, Instant) -> Boolean,
): NotificationOccurrenceResolution {
    if (event == null || event.id != eventId) return NotificationOccurrenceResolution.UNAVAILABLE
    val recurring = event.recurrenceRule != null || event.parentEventId != null
    if (!recurring) {
        return if (event.startAt == occurrenceStart) {
            NotificationOccurrenceResolution.AVAILABLE
        } else {
            NotificationOccurrenceResolution.UNAVAILABLE
        }
    }
    return if (exactOccurrenceExists(event.calendarId, occurrenceStart)) {
        NotificationOccurrenceResolution.AVAILABLE
    } else {
        NotificationOccurrenceResolution.SERIES_FALLBACK
    }
}

internal fun shouldMarkNotificationOpened(
    event: Event?,
    eventId: String,
    eventLoading: Boolean,
    occurrenceVerified: Boolean,
    occurrenceUnavailable: Boolean,
    notificationId: String?,
    notificationOwner: String?,
    currentUserId: String?,
): Boolean = event != null && !eventLoading && occurrenceVerified && !occurrenceUnavailable &&
    notificationId != null && notificationOwner != null && currentUserId == notificationOwner && event.id == eventId

internal fun navigateToCalendarAfterEventDelete(
    navController: NavHostController,
    eventDate: LocalDate,
    message: String?,
) {
    val calendarEntry = runCatching { navController.getBackStackEntry(Screen.Calendar) }.getOrNull()
    val returnedToCalendar = if (calendarEntry != null) {
        if (message != null) calendarEntry.savedStateHandle[EVENT_DELETE_MESSAGE_KEY] = message
        navController.popBackStack(Screen.Calendar, inclusive = false)
    } else false
    if (!returnedToCalendar) {
        navController.navigate(Screen.CalendarDate(date = eventDate.toString())) {
            val currentId = navController.currentDestination?.id
            if (currentId != null) popUpTo(currentId) { inclusive = true }
            launchSingleTop = true
        }
        if (message != null) navController.currentBackStackEntry?.savedStateHandle?.set(EVENT_DELETE_MESSAGE_KEY, message)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventDetailScreen(
    navController: NavHostController,
    eventId: String,
    viewModel: EventDetailViewModel = hiltViewModel(),
    notificationId: String? = null,
    notificationOwner: String? = null,
    occurrenceStart: String? = null,
    widgetReturnDate: String? = null,
    fromNotification: Boolean = false,
    onNotificationOpened: (String, String) -> Unit = { _, _ -> },
    onNotificationTargetMissing: (() -> Unit)? = null,
) {
    val loadedEvent = viewModel.event.collectAsStateWithLifecycle().value
    val comments by viewModel.comments.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val commentComposer by viewModel.commentComposer.collectAsStateWithLifecycle()
    val reactionsState by viewModel.reactionsState.collectAsStateWithLifecycle()
    val commentReactions by viewModel.commentReactions.collectAsStateWithLifecycle()
    val reactionPeople by viewModel.reactionPeople.collectAsStateWithLifecycle()
    val currentUserId by viewModel.currentUserId.collectAsStateWithLifecycle()
    val currentUserDisplayName by viewModel.currentUserDisplayName.collectAsStateWithLifecycle()
    val currentUserAvatarUrl by viewModel.currentUserAvatarUrl.collectAsStateWithLifecycle()
    val commentAuthorNames by viewModel.commentAuthorNames.collectAsStateWithLifecycle()
    val commentAuthorAvatarUrls by viewModel.commentAuthorAvatarUrls.collectAsStateWithLifecycle()
    val attendees by viewModel.attendees.collectAsStateWithLifecycle()
    val manageablePeople by viewModel.manageablePeople.collectAsStateWithLifecycle()
    val attendeesLoading by viewModel.attendeesLoading.collectAsStateWithLifecycle()
    val attendeesError by viewModel.attendeesError.collectAsStateWithLifecycle()
    val attendeesCached by viewModel.attendeesCached.collectAsStateWithLifecycle()
    val attendeeSyncState by viewModel.attendeeSyncState.collectAsStateWithLifecycle()
    val attachments by viewModel.attachments.collectAsStateWithLifecycle()
    val attachmentsLoading by viewModel.attachmentsLoading.collectAsStateWithLifecycle()
    val attachmentsError by viewModel.attachmentsError.collectAsStateWithLifecycle()
    val savedAttachmentIds by viewModel.savedAttachmentIds.collectAsStateWithLifecycle()
    val attachmentOperationId by viewModel.attachmentOperationId.collectAsStateWithLifecycle()
    val attachmentActionError by viewModel.attachmentActionError.collectAsStateWithLifecycle()
    val attachmentOwners by viewModel.attachmentOwners.collectAsStateWithLifecycle()
    val deletingAttachment by viewModel.deletingAttachment.collectAsStateWithLifecycle()
    val eventLoading by viewModel.eventLoading.collectAsStateWithLifecycle()
    val offline by viewModel.offline.collectAsStateWithLifecycle()
    val permissionBlocked by viewModel.permissionBlocked.collectAsStateWithLifecycle()
    val privateNote by viewModel.privateNote.collectAsStateWithLifecycle()
    var privateNoteDraft by rememberSaveable(eventId) {
        mutableStateOf(privateNote?.note.orEmpty())
    }
    var privateNoteBaseline by rememberSaveable(eventId) { mutableStateOf<String?>(null) }
    var privateNoteOwner by rememberSaveable(eventId) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val resources = LocalResources.current
    val parsedOccurrence = remember(occurrenceStart) {
        occurrenceStart?.let { runCatching { Instant.parse(it) }.getOrNull() }
    }
    val invalidOccurrence = occurrenceStart != null && parsedOccurrence == null
    var occurrenceVerified by remember(notificationId, occurrenceStart) {
        mutableStateOf(occurrenceStart == null || invalidOccurrence)
    }
    var occurrenceUnavailable by remember(notificationId, occurrenceStart) { mutableStateOf(invalidOccurrence) }
    var seriesFallback by remember(notificationId, occurrenceStart) { mutableStateOf(false) }
    val notificationTargetMessage = stringResource(R.string.notification_target_unavailable)
    val occurrenceFallbackMessage = stringResource(R.string.notification_series_fallback)
    LaunchedEffect(loadedEvent, eventLoading, parsedOccurrence, notificationId, notificationOwner) {
        if (notificationId == null || occurrenceStart == null || parsedOccurrence == null ||
            eventLoading || occurrenceVerified) return@LaunchedEffect
        if (notificationOwner == null || SessionStore.userId(context) != notificationOwner) {
            occurrenceUnavailable = true
            occurrenceVerified = true
            return@LaunchedEffect
        }
        val resolution = resolveNotificationOccurrence(loadedEvent, eventId, parsedOccurrence) { calendarId, occurrence ->
            val response = runCatching {
                context.uiDeps().api().getEvents(
                    calendarId,
                    occurrence.toString(),
                    occurrence.plusSeconds(24 * 60 * 60).toString(),
                )
            }.getOrNull()
            response?.data.orEmpty().any {
                it.id == eventId &&
                    runCatching { Instant.parse(it.startAt) == occurrence }.getOrDefault(false)
            }
        }
        when (resolution) {
            NotificationOccurrenceResolution.AVAILABLE -> Unit
            NotificationOccurrenceResolution.SERIES_FALLBACK -> seriesFallback = true
            NotificationOccurrenceResolution.UNAVAILABLE -> occurrenceUnavailable = true
        }
        occurrenceVerified = true
    }
    var eventEverLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(loadedEvent, eventLoading) {
        if (loadedEvent != null) {
            eventEverLoaded = true
        } else if (!eventLoading && !eventEverLoaded && (notificationId != null || fromNotification)) {
            // Deleted, no longer accessible, or not in the offline cache.
            onNotificationTargetMissing?.invoke()
        }
    }
    val event = remember(loadedEvent, parsedOccurrence, occurrenceVerified, occurrenceUnavailable, seriesFallback) {
        if (loadedEvent != null && parsedOccurrence != null && occurrenceVerified &&
            !occurrenceUnavailable && !seriesFallback) {
            val duration = java.time.Duration.between(loadedEvent.startAt, loadedEvent.endAt)
            loadedEvent.copy(
                startAt = parsedOccurrence,
                endAt = parsedOccurrence.plus(duration),
                occurrenceStartAt = parsedOccurrence,
            )
        } else loadedEvent
    }
    LaunchedEffect(privateNote?.ownerId, privateNote?.note, eventLoading, offline, event?.visibility) {
        val note = privateNote
        if (note == null) {
            if (!eventLoading && !offline && event?.visibility == "full") {
                privateNoteOwner = null
                privateNoteBaseline = null
                privateNoteDraft = ""
            }
            return@LaunchedEffect
        }
        if (privateNoteOwner != note.ownerId ||
            privateNoteBaseline == null ||
            privateNoteDraft == privateNoteBaseline) {
            privateNoteDraft = note.note
        }
        privateNoteOwner = note.ownerId
        privateNoteBaseline = note.note
    }
    val currentNoteOwner = privateNote?.ownerId ?: privateNoteOwner
    val currentNoteBaseline = privateNote?.note ?: privateNoteBaseline
    val privateNoteGuardOwner = currentUserId ?: SessionStore.userId(context)
    val privateNoteDirty = event?.visibility == "full" && currentNoteOwner == privateNoteGuardOwner &&
        currentNoteBaseline != null && privateNoteDraft != currentNoteBaseline
    var showCollaboration by rememberSaveable { mutableStateOf(false) }
    var showReminderSettings by rememberSaveable { mutableStateOf(false) }
    var showEditor by rememberSaveable { mutableStateOf(false) }
    val unsavedChangesGuard = LocalUnsavedChangesGuard.current
    val returnFromDetails = remember(navController, widgetReturnDate, unsavedChangesGuard) {
        {
            unsavedChangesGuard.requestLeave {
                navigateBackFromEventDetail(navController, widgetReturnDate)
            }
        }
    }
    EventDetailSystemBackHandler(widgetReturnDate, returnFromDetails)
    LaunchedEffect(
        privateNoteDirty,
        privateNote?.saving,
        privateNote?.error,
        privateNote?.saveRevision,
        currentNoteBaseline,
        showEditor,
        showReminderSettings,
        showCollaboration,
    ) {
        if (!showEditor && !showReminderSettings && !showCollaboration) {
            unsavedChangesGuard.register(
                isDirty = privateNoteDirty,
                saving = privateNote?.saving == true,
                discard = { privateNoteDraft = currentNoteBaseline.orEmpty() },
                save = { viewModel.savePrivateNote(privateNoteDraft) },
                failed = privateNote?.error == true,
                leaveWhenDone = true,
            )
        }
    }
    DisposableEffect(unsavedChangesGuard) {
        onDispose { unsavedChangesGuard.unregister() }
    }
    LaunchedEffect(event?.id, eventLoading, occurrenceVerified, occurrenceUnavailable, notificationId, notificationOwner) {
        if (notificationId != null && notificationOwner != null && shouldMarkNotificationOpened(
                event,
                eventId,
                eventLoading,
                occurrenceVerified,
                occurrenceUnavailable,
                notificationId,
                notificationOwner,
                SessionStore.userId(context),
            )) {
            onNotificationOpened(notificationId, notificationOwner)
        }
    }
    val actionError = stringResource(R.string.event_action_error)
    val eventDeleteSuccess = stringResource(R.string.event_delete_success)
    val eventDeletePending = stringResource(R.string.event_delete_pending)
    val fileDownloadError = stringResource(R.string.event_file_download_error)
    val attachmentSaveError = stringResource(R.string.event_file_offline_save_error)
    val calendars by remember(context) { context.uiDeps().calendarDao().getAllCalendars() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val commentListState = rememberLazyListState()
    var commentInputOpenedRevision by remember { mutableIntStateOf(0) }
    var editingEventId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingEventSnapshot by remember { mutableStateOf<Event?>(null) }
    val editingEvent = editingEventSnapshot ?: event?.takeIf { it.id == editingEventId }
    var downloadingAttachment by remember { mutableStateOf<String?>(null) }
    var deleteAttachment by remember { mutableStateOf<EventAttachmentDto?>(null) }
    fun externalAction(action: () -> Unit) {
        try { action() } catch (_: Exception) {
            scope.launch { snackbar.showSnackbar(actionError) }
        }
    }
    fun openAttachment(attachment: EventAttachmentDto, share: Boolean) {
        if (downloadingAttachment != null || deletingAttachment != null || attachmentOperationId != null) return
        downloadingAttachment = attachment.id
        scope.launch {
            try {
                val repository = context.uiDeps().eventAttachmentRepository()
                val file = eventFileForAction(context, context.uiDeps().api(), repository, attachment)
                externalAction { launchEventFile(context, file, share) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                snackbar.showSnackbar(fileDownloadError)
            } finally {
                downloadingAttachment = null
            }
        }
    }
    LaunchedEffect(attachmentActionError) {
        if (attachmentActionError) {
            snackbar.showSnackbar(attachmentSaveError)
            viewModel.clearAttachmentActionError()
        }
    }
    val editorEventDate = editingEvent?.let {
        it.startAt.atZone(if (it.allDay) java.time.ZoneOffset.UTC else LocalUserPreferences.current.displayZone()).toLocalDate()
    }
    val displayedEventDate = event?.let {
        it.startAt.atZone(if (it.allDay) java.time.ZoneOffset.UTC else LocalUserPreferences.current.displayZone()).toLocalDate()
    }
    var permissionRetryDate by remember { mutableStateOf<LocalDate?>(null) }
    LaunchedEffect(viewModel) {
        viewModel.permissionRetryCompleted.collect {
            navigateToCalendarAfterEventDelete(
                navController,
                permissionRetryDate ?: displayedEventDate ?: LocalDate.now(),
                message = null,
            )
        }
    }
    if (showEditor && editingEvent?.canEdit == true) EventEditorDialog(
        initialDate = editorEventDate ?: LocalDate.now(),
        existingEvent = editingEvent,
        onDismiss = { showEditor = false; editingEventId = null; editingEventSnapshot = null },
        onPermissionDenied = {
            showEditor = false
            editingEventId = null
            editingEventSnapshot = null
            viewModel.reload()
            scope.launch {
                snackbar.showSnackbar(
                    resources.getString(R.string.event_permission_denied, editingEvent.title),
                )
            }
        },
        onSaved = {
            showEditor = false
            editingEventId = null
            editingEventSnapshot = null
            viewModel.reload()
        },
        onDeleted = { result ->
            showEditor = false
            editingEventId = null
            editingEventSnapshot = null
            val eventDate = editorEventDate ?: LocalDate.now()
            val message = if (result == EventDeleteResult.PENDING_SYNC) eventDeletePending else eventDeleteSuccess
            navigateToCalendarAfterEventDelete(navController, eventDate, message)
        },
    )
    deleteAttachment?.let { attachment ->
        AlertDialog(
            onDismissRequest = { deleteAttachment = null },
            title = { Text(stringResource(R.string.event_file_delete)) },
            text = { Text(stringResource(R.string.event_file_delete_confirm, attachment.originalName)) },
            confirmButton = { TextButton(onClick = {
                deleteAttachment = null
                scope.launch {
                    try { viewModel.removeAttachment(attachment) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { snackbar.showSnackbar(context.userFacingErrorMessage(failure)) }
                }
            }) { Text(stringResource(R.string.event_file_delete), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleteAttachment = null }) { Text(stringResource(R.string.event_cancel)) } },
        )
    }
    if (showReminderSettings && event?.visibility == "full") CalendarRemindersDialog(eventId = eventId, onDismiss = {
        showReminderSettings = false
        viewModel.reload()
    })
    if (event?.visibility == "full") reactionPeople?.let { people ->
        ReactionPeopleSheet(people, viewModel::dismissReactionPeople, viewModel::loadReactionPeople)
    }
    if (showCollaboration && event?.visibility == "full") EventCollaborationDialog(eventId = eventId, onDismiss = {
        showCollaboration = false
        viewModel.reload()
    })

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
                        text = stringResource(R.string.event_detail_title),
                        maxLines = 1,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = returnFromDetails) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.event_detail_back),
                        )
                    }
                },
                actions = {
                    event?.takeIf { it.canEdit }?.let { editableEvent ->
                        IconButton(onClick = {
                            unsavedChangesGuard.requestLeave {
                                editingEventSnapshot = editableEvent
                                editingEventId = editableEvent.id
                                showEditor = true
                            }
                        }) {
                            Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.event_edit))
                        }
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
            if (event?.visibility == "full") CommentInputBar(
                enabled = currentUserId != null,
                sending = commentComposer.sending,
                text = commentComposer.draft,
                error = commentComposer.error,
                onTextChange = viewModel::updateCommentDraft,
                onInputOpened = { commentInputOpenedRevision++ },
                onSend = { viewModel.send(it) },
            )
        },
    ) { padding ->
        EventDetailContent(
            event = event,
            attachments = attachments,
            attachmentsLoading = attachmentsLoading,
            comments = comments,
            commentReactions = commentReactions,
            onLoadCommentReactions = { viewModel.loadCommentReactions(it) },
            onRetryCommentReactions = { viewModel.loadCommentReactions(it, retry = true) },
            onToggleCommentReaction = viewModel::toggleCommentReaction,
            onShowReactionPeople = viewModel::showReactionPeople,
            currentUserId = currentUserId,
            commentAuthorNames = commentAuthorNames + listOfNotNull(
                currentUserId?.let { id -> currentUserDisplayName?.let { id to it } },
            ).toMap(),
            commentAuthorAvatarUrls = commentAuthorAvatarUrls + listOfNotNull(
                currentUserId?.let { id -> currentUserAvatarUrl?.let { id to it } },
            ).toMap(),
            hasMore = state.hasMore,
            loading = state.loading,
            onLoadMore = viewModel::loadOlder,
            onEditComment = viewModel::edit,
            onDeleteComment = viewModel::delete,
            eventLoading = eventLoading,
            notificationNotice = when {
                occurrenceUnavailable -> notificationTargetMessage
                seriesFallback -> occurrenceFallbackMessage
                else -> null
            },
            offline = offline,
            privateNote = privateNote,
            privateNoteDraft = privateNoteDraft,
            onPrivateNoteDraftChange = { privateNoteDraft = it },
            onSavePrivateNote = { viewModel.savePrivateNote(it) },
            onRetryEvent = viewModel::reload,
            permissionBlocked = permissionBlocked,
            onRetryPermission = {
                permissionRetryDate = displayedEventDate ?: LocalDate.now()
                viewModel.retryPermissionBlockedEvent()
            },
            attachmentsError = attachmentsError,
            onRetryAttachments = viewModel::refreshAttachments,
            savedAttachmentIds = savedAttachmentIds,
            busyAttachmentId = downloadingAttachment ?: attachmentOperationId ?: deletingAttachment,
            canDeleteAttachment = { it.uploadedBy == currentUserId || currentUserId in attachmentOwners },
            onOpenAttachment = { openAttachment(it, false) },
            onShareAttachment = { openAttachment(it, true) },
            onSaveAttachmentOffline = viewModel::saveAttachmentOffline,
            onRemoveLocalAttachmentCopy = viewModel::removeLocalAttachmentCopy,
            onDeleteAttachment = { deleteAttachment = it },
            onOpenLocation = { externalAction { openEventLocation(context, it) } },
            onOpenLink = { externalAction { openEventLink(context, it) } },
            calendarName = calendars.firstOrNull { it.id == event?.calendarId && !it.isDeleted }?.name,
            calendarColor = calendars.firstOrNull { it.id == event?.calendarId && !it.isDeleted }?.color,
            attendees = attendees,
            manageablePeople = manageablePeople,
            attendeesLoading = attendeesLoading,
            attendeesError = attendeesError,
            attendeesCached = attendeesCached,
            attendeeSyncPending = attendeeSyncState.pending,
            attendeeSyncError = attendeeSyncState.errorCode,
            onRetryAttendees = viewModel::refreshAttendees,
            onRespond = viewModel::respond,
            onOpenCollaboration = { unsavedChangesGuard.requestLeave { showCollaboration = true } },
            onOpenReminders = { unsavedChangesGuard.requestLeave { showReminderSettings = true } },
            modifier = Modifier.padding(padding),
            eventActions = {
                if (event?.visibility == "full") {
                    ReactionsBar(
                        aggregates = reactionsState.aggregates,
                        enabled = currentUserId != null,
                        onToggle = viewModel::toggleReaction,
                        onShowPeople = { viewModel.showReactionPeople(null, it) },
                    )
                    ReactionFeedback(reactionsState, viewModel::retryReactions)
                }
            },
            listState = commentListState,
            commentInputOpenedRevision = commentInputOpenedRevision,
            commentSendSuccessRevision = commentComposer.successfulSends,
        )
    }
}

@Composable
internal fun EventDetailContent(
    event: Event?,
    attachments: List<EventAttachmentDto>,
    attachmentsLoading: Boolean,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    commentInputOpenedRevision: Int = 0,
    commentSendSuccessRevision: Int = 0,
    comments: List<EventComment> = emptyList(),
    commentReactions: Map<String, ReactionsRepository.State> = emptyMap(),
    onLoadCommentReactions: (String) -> Unit = {},
    onRetryCommentReactions: (String) -> Unit = {},
    onToggleCommentReaction: (String, String) -> Unit = { _, _ -> },
    onShowReactionPeople: (String?, String) -> Unit = { _, _ -> },
    currentUserId: String? = null,
    commentAuthorNames: Map<String, String> = emptyMap(),
    commentAuthorAvatarUrls: Map<String, String> = emptyMap(),
    notificationNotice: String? = null,
    hasMore: Boolean = false,
    loading: Boolean = false,
    onLoadMore: () -> Unit = {},
    onEditComment: (String, String) -> Unit = { _, _ -> },
    onDeleteComment: (String) -> Unit = {},
    eventLoading: Boolean = false,
    offline: Boolean = false,
    onRetryEvent: () -> Unit = {},
    permissionBlocked: Boolean = false,
    onRetryPermission: () -> Unit = {},
    attachmentsError: Boolean = false,
    onRetryAttachments: () -> Unit = {},
    busyAttachmentId: String? = null,
    savedAttachmentIds: Set<String> = emptySet(),
    canDeleteAttachment: (EventAttachmentDto) -> Boolean = { false },
    onOpenAttachment: (EventAttachmentDto) -> Unit = {},
    onShareAttachment: (EventAttachmentDto) -> Unit = {},
    onSaveAttachmentOffline: (EventAttachmentDto) -> Unit = {},
    onRemoveLocalAttachmentCopy: (EventAttachmentDto) -> Unit = {},
    onDeleteAttachment: (EventAttachmentDto) -> Unit = {},
    onOpenLocation: (String) -> Unit = {},
    onOpenLink: (String) -> Unit = {},
    calendarName: String? = null,
    calendarColor: String? = null,
    attendees: List<EventAttendeeDto> = emptyList(),
    manageablePeople: Set<String> = emptySet(),
    attendeesLoading: Boolean = false,
    attendeesError: Boolean = false,
    attendeesCached: Boolean = false,
    attendeeSyncPending: Boolean = false,
    attendeeSyncError: String? = null,
    onRetryAttendees: () -> Unit = {},
    onRespond: (String, String) -> Unit = { _, _ -> },
    onOpenCollaboration: () -> Unit = {},
    onOpenReminders: () -> Unit = {},
    eventActions: @Composable () -> Unit = {},
    privateNote: EventDetailViewModel.PrivateNoteState? = null,
    privateNoteDraft: String? = null,
    onPrivateNoteDraftChange: (String) -> Unit = {},
    onSavePrivateNote: (String) -> Unit = {},
) {
    val visibleNote = privateNote?.takeIf {
        event?.visibility == "full" && !offline && !eventLoading && it.ownerId == currentUserId
    }
    var localNoteDraft by remember(event?.id, visibleNote?.ownerId, visibleNote?.note) {
        mutableStateOf(visibleNote?.note.orEmpty())
    }
    val noteDraft = privateNoteDraft ?: localNoteDraft
    val sortedComments = remember(comments) { comments.sortedBy { it.createdAt } }
    EventCommentScrollEffects(
        listState = listState,
        inputOpenedRevision = commentInputOpenedRevision,
        sendSuccessRevision = commentSendSuccessRevision,
    )
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().testTag("event_detail_list"),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        notificationNotice?.let { notice ->
            item("notification_target_notice") {
                Text(
                    notice,
                    color = if (notice == stringResource(R.string.notification_target_unavailable))
                        MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        eventDetails(event, eventLoading, onRetryEvent, onOpenLocation, onOpenLink,
            calendarName, calendarColor, onOpenCollaboration, onOpenReminders, offline,
            attendees, manageablePeople, attendeesLoading, attendeesError,
            attendeesCached, attendeeSyncPending, attendeeSyncError, onRetryAttendees, onRespond,
            permissionBlocked, onRetryPermission, visibleNote, noteDraft, {
                if (privateNoteDraft != null) onPrivateNoteDraftChange(it) else localNoteDraft = it
            }, onSavePrivateNote)
        if (event?.visibility == "full" && (attachments.isNotEmpty() || attachmentsLoading || attachmentsError)) {
            item("files_heading") {
                HorizontalDivider()
                Text(stringResource(R.string.event_files), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
            }
            if (attachmentsError) item("files_error") {
                Text(stringResource(R.string.event_files_error), color = MaterialTheme.colorScheme.error)
                TextButton(onClick = onRetryAttachments) { Text(stringResource(R.string.event_file_retry)) }
            }
            if (attachmentsLoading) item("files_loading") { CircularProgressIndicator(Modifier.size(24.dp)) }
            items(attachments, key = { "file-${it.id}" }) { attachment ->
                AttachmentRow(
                    attachment = attachment,
                    disabled = busyAttachmentId != null,
                    busy = busyAttachmentId == attachment.id,
                    canDelete = canDeleteAttachment(attachment),
                    savedOffline = attachment.id in savedAttachmentIds,
                    onOpen = { onOpenAttachment(attachment) },
                    onShare = { onShareAttachment(attachment) },
                    onSaveOffline = { onSaveAttachmentOffline(attachment) },
                    onRemoveLocalCopy = { onRemoveLocalAttachmentCopy(attachment) },
                    onDelete = { onDeleteAttachment(attachment) },
                )
            }
        }
        if (event?.visibility == "full") {
            item("actions") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider()
                    Text(stringResource(R.string.event_detail_section_reactions), style = MaterialTheme.typography.titleMedium)
                    eventActions()
                }
            }
            item("discussion") {
                HorizontalDivider()
                Text(stringResource(R.string.event_detail_section_comments), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
            }
            if (hasMore) item("load_more") {
                TextButton(onClick = onLoadMore, enabled = !loading) { Text(stringResource(R.string.comment_load_more)) }
            }
            if (comments.isEmpty() && !loading) item("comments_empty") {
                Text(stringResource(R.string.comment_empty), color = TextMid)
            }
            items(sortedComments, key = { "comment-${it.id}" }) { comment ->
                LaunchedEffect(comment.id) { onLoadCommentReactions(comment.id) }
                val reactionVisibility = remember(comment.id) { BringIntoViewRequester() }
                val revealScope = rememberCoroutineScope()
                CommentRow(
                    comment,
                    comment.authorId == currentUserId,
                    authorDisplayName = commentAuthorNames[comment.authorId],
                    authorAvatarUrl = commentAuthorAvatarUrls[comment.authorId],
                    onEdit = { onEditComment(comment.id, it) },
                    onDelete = { onDeleteComment(comment.id) },
                ) {
                    val reactions = commentReactions[comment.id] ?: ReactionsRepository.State(loading = true)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .bringIntoViewRequester(reactionVisibility),
                    ) {
                        ReactionsBar(reactions.aggregates,
                            !reactions.loading && !reactions.pending && reactions.error == null,
                            onToggle = { emoji ->
                                onToggleCommentReaction(comment.id, emoji)
                                revealScope.launch {
                                    androidx.compose.runtime.withFrameNanos { }
                                    reactionVisibility.bringIntoView()
                                }
                            },
                            onShowPeople = { onShowReactionPeople(comment.id, it) },
                            tagPrefix = "comment_${comment.id}_",
                            alignEnd = comment.authorId == currentUserId,
                        )
                        ReactionFeedback(reactions) { onRetryCommentReactions(comment.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun EventCommentScrollEffects(
    listState: LazyListState,
    inputOpenedRevision: Int,
    sendSuccessRevision: Int,
) {
    var wasAtEnd by remember(listState) { mutableStateOf(false) }

    LaunchedEffect(listState, inputOpenedRevision) {
        if (inputOpenedRevision > 0) {
            androidx.compose.runtime.withFrameNanos { }
            scrollCommentsToEnd(listState)
            wasAtEnd = true
        }
    }

    LaunchedEffect(listState, sendSuccessRevision) {
        if (sendSuccessRevision > 0) {
            androidx.compose.runtime.withFrameNanos { }
            scrollCommentsToEnd(listState)
            wasAtEnd = true
        }
    }

    LaunchedEffect(listState) {
        var previousViewportHeight: Int? = null
        snapshotFlow {
            Triple(
                listState.layoutInfo.viewportSize.height,
                !listState.canScrollForward,
                listState.isScrollInProgress,
            )
        }.collect { (viewportHeight, atEnd, scrolling) ->
            val resized = previousViewportHeight != null &&
                viewportHeight > 0 &&
                viewportHeight != previousViewportHeight
            if (resized && wasAtEnd) {
                scrollCommentsToEnd(listState)
                wasAtEnd = true
            } else if (!scrolling) {
                wasAtEnd = atEnd
            }
            previousViewportHeight = viewportHeight
        }
    }
}

private suspend fun scrollCommentsToEnd(listState: LazyListState) {
    val itemCount = listState.layoutInfo.totalItemsCount
    if (itemCount == 0) return
    listState.scrollToItem(itemCount - 1)
    listState.scrollBy(1_000_000f)
}

private fun LazyListScope.eventDetails(
    event: Event?,
    loading: Boolean,
    onRetry: () -> Unit,
    onOpenLocation: (String) -> Unit,
    onOpenLink: (String) -> Unit,
    calendarName: String?,
    calendarColor: String?,
    onOpenCollaboration: () -> Unit,
    onOpenReminders: () -> Unit,
    offline: Boolean,
    attendees: List<EventAttendeeDto>,
    manageablePeople: Set<String>,
    attendeesLoading: Boolean,
    attendeesError: Boolean,
    attendeesCached: Boolean,
    attendeeSyncPending: Boolean,
    attendeeSyncError: String?,
    onRetryAttendees: () -> Unit,
    onRespond: (String, String) -> Unit,
    permissionBlocked: Boolean,
    onRetryPermission: () -> Unit,
    privateNote: EventDetailViewModel.PrivateNoteState?,
    noteDraft: String,
    onNoteDraftChange: (String) -> Unit,
    onSavePrivateNote: (String) -> Unit,
) {
    if (event == null) {
        item {
            Text(stringResource(if (loading) R.string.event_detail_loading else if (offline) R.string.event_offline else R.string.event_detail_not_found), color = TextMid)
            if (loading) CircularProgressIndicator(Modifier.padding(top = 12.dp).size(24.dp))
            else TextButton(onClick = onRetry) { Text(stringResource(R.string.event_file_retry)) }
        }
        return
    }
    item("title") {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (event.visibility == "full" && event.labelColor != null) {
                    Box(
                        Modifier.size(10.dp).clip(CircleShape)
                            .background(parseHexColor(event.labelColor, MaterialTheme.colorScheme.primary))
                            .testTag("event-detail-label-color"),
                    )
                }
                Text(
                    if (event.visibility == "busy" || event.visibility == "none") stringResource(R.string.event_visibility_busy) else event.title,
                    style = MaterialTheme.typography.headlineLarge, color = TextHigh,
                    modifier = Modifier.weight(1f).testTag("event_detail_heading"),
                )
            }
            if (event.visibility == "full" && event.status == EventStatus.CANCELLED) {
                Text(
                    stringResource(R.string.event_status_cancelled),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("event_cancelled"),
                )
            }
        }
    }
    item("schedule") { EventSchedule(event) }
    item("status") {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (offline) {
                Text(stringResource(R.string.event_offline), style = MaterialTheme.typography.bodyMedium, color = TextMid)
                TextButton(onClick = onRetry, enabled = !loading) { Text(stringResource(R.string.event_file_retry)) }
            }
            if (permissionBlocked) {
                Text(
                    stringResource(R.string.event_local_draft_permission_denied, event.title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(
                    onClick = onRetryPermission,
                    enabled = !loading,
                    modifier = Modifier.testTag("event_permission_retry"),
                ) { Text(stringResource(R.string.event_file_retry)) }
            }
            if (event.isDirty) Text(stringResource(R.string.event_pending), style = MaterialTheme.typography.bodyMedium, color = TextMid)
            if (!event.canEdit) Text(stringResource(R.string.event_read_only), style = MaterialTheme.typography.bodyMedium, color = TextMid)
            if (event.visibility != "full") Text(stringResource(R.string.event_visibility_limited), color = TextMid)
        }
    }
    // Never render cached private fields when the server restricts visibility.
    if (event.visibility != "full") return
    event.description?.takeIf { it.isNotBlank() }?.let { description ->
        item("description") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.event_description), style = MaterialTheme.typography.titleSmall, color = TextMid)
                Text(description, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.testTag("event_detail_description"))
            }
        }
    }
    if (!calendarName.isNullOrBlank() || !event.recurrenceRule.isNullOrBlank()) item("metadata") {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
            Column {
                calendarName?.takeIf { it.isNotBlank() }?.let {
                    EventMetadataRow(
                        Icons.Default.CalendarToday,
                        stringResource(R.string.event_calendar),
                        it,
                        calendarColor = calendarColor,
                        tag = "event_detail_calendar",
                        valueTag = "event_detail_calendar_name",
                        valueMaxLines = 2,
                        valueOverflow = TextOverflow.Ellipsis,
                    )
                }
                event.recurrenceRule?.takeIf { it.isNotBlank() }?.let {
                    HorizontalDivider(Modifier.padding(start = 52.dp))
                    EventMetadataRow(Icons.Default.Repeat, stringResource(R.string.event_recurrence),
                        recurrenceSummary(event), tag = "event_detail_recurrence")
                }
            }
        }
    }
    event.location?.takeIf { it.isNotBlank() }?.let { location ->
        item("location") {
            EventMetadataRow(Icons.Default.LocationOn, stringResource(R.string.event_location), location,
                onClick = { onOpenLocation(location) }, tag = "event_detail_location")
        }
    }
    event.url?.takeIf { it.isNotBlank() }?.let { url ->
        item("link") {
            EventMetadataRow(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.event_detail_open_link), url,
                onClick = { onOpenLink(url) }, tag = "event_detail_link")
        }
    }
    if (!offline && !loading && privateNote != null) item("private_note-${event.id}") {
        PrivateNoteEditor(privateNote, noteDraft, onNoteDraftChange, onSavePrivateNote)
    }
    item("attendees") {
        EventAttendees(attendees, manageablePeople, attendeesLoading, attendeesError,
            onRetryAttendees, onRespond, onOpenCollaboration, event.canEdit,
            attendeesCached, attendeeSyncPending, attendeeSyncError)
    }
    item("settings") {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider()
            val reminder = event.effectiveReminder
            EventMetadataRow(
                Icons.Default.NotificationsNone,
                stringResource(R.string.event_detail_reminders_menu),
                onClick = onOpenReminders,
                tag = "event_detail_reminders",
            )
            if (reminder?.subscriptionEnabled == false) {
                Text(
                    stringResource(R.string.event_reminder_subscription_off),
                    modifier = Modifier.padding(start = 52.dp, end = 16.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            HorizontalDivider(Modifier.padding(start = 52.dp))
            EventMetadataRow(Icons.Default.Lock, stringResource(R.string.event_privacy),
                onClick = onOpenCollaboration, tag = "event_detail_participation")
        }
    }
}

private fun detailDateFormatter(preference: String, locale: Locale = Locale.getDefault()): DateTimeFormatter =
    when (preference) {
        "iso" -> DateTimeFormatter.ofPattern("yyyy-MM-dd", locale)
        "eu_dot" -> DateTimeFormatter.ofPattern("dd.MM.yyyy", locale)
        "eu_slash" -> DateTimeFormatter.ofPattern("dd/MM/yyyy", locale)
        "us_slash" -> DateTimeFormatter.ofPattern("MM/dd/yyyy", locale)
        "long" -> DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale)
        else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    }

@Composable
private fun EventAttendees(
    attendees: List<EventAttendeeDto>,
    manageablePeople: Set<String>,
    loading: Boolean,
    error: Boolean,
    onRetry: () -> Unit,
    onRespond: (String, String) -> Unit,
    onManage: () -> Unit,
    canEdit: Boolean,
    cached: Boolean,
    pending: Boolean,
    syncError: String?,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val responses = listOf("accepted" to R.string.event_rsvp_accepted,
        "pending" to R.string.event_rsvp_pending, "tentative" to R.string.event_status_tentative,
        "declined" to R.string.event_rsvp_declined)
    Column(Modifier.fillMaxWidth().testTag("event_attendees"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.event_attendees), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (canEdit) IconButton(
                onClick = onManage,
                modifier = Modifier.testTag("event_attendees_manage"),
            ) {
                Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.event_attendees_manage))
            }
            if (pending && syncError == null) Text(
                stringResource(R.string.event_attendee_sync_pending),
                style = MaterialTheme.typography.bodySmall,
                color = TextMid,
            )
            if (syncError != null) Text(
                stringResource(R.string.event_attendee_sync_failed),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (attendees.isNotEmpty()) Text(responses.mapNotNull { (status, label) ->
            val count = attendees.count { (it.responseStatus ?: "pending") == status }
            if (count == 0) null else "$count ${stringResource(label)}"
        }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = TextMid)
        if (loading) CircularProgressIndicator(Modifier.size(24.dp))
        if (error) {
            Text(stringResource(R.string.event_collaboration_error), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = onRetry, enabled = !loading) { Text(stringResource(R.string.event_file_retry)) }
        } else if (!loading && attendees.isEmpty()) Text(stringResource(R.string.event_attendees_empty), color = TextMid)
        (if (expanded) attendees else attendees.take(5)).forEach { attendee ->
            androidx.compose.runtime.key(attendee.userId) {
                EventDetailAttendeeRow(
                    attendee = attendee,
                    manageable = attendee.userId in manageablePeople,
                    enabled = !loading,
                    onRespond = onRespond,
                )
            }
        }
        if (attendees.size > 5) TextButton(onClick = { expanded = !expanded }) {
            Text(stringResource(if (expanded) R.string.event_attendees_less else R.string.event_attendees_all, attendees.size))
        }
    }
}

@Composable
private fun EventDetailAttendeeRow(
    attendee: EventAttendeeDto,
    manageable: Boolean,
    enabled: Boolean,
    onRespond: (String, String) -> Unit,
) {
    var menu by remember(attendee.userId) { mutableStateOf(false) }
    val responses = listOf(
        "accepted" to R.string.event_rsvp_accepted,
        "tentative" to R.string.event_status_tentative,
        "declined" to R.string.event_rsvp_declined,
    )
    val label = stringResource(
        responses.firstOrNull { it.first == attendee.responseStatus }?.second ?: R.string.event_rsvp_pending,
    )
    Box(Modifier.fillMaxWidth().testTag("attendee_${attendee.userId}")) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .then(
                    if (manageable) Modifier.clickable(
                        enabled = enabled,
                        onClickLabel = stringResource(R.string.event_response),
                        role = androidx.compose.ui.semantics.Role.Button,
                    ) { menu = true } else Modifier,
                )
                .padding(vertical = 6.dp)
                .testTag("attendee_response_${attendee.userId}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AvatarCircle(
                seed = attendee.displayName ?: stringResource(R.string.event_participant),
                size = 28.dp,
                tag = "attendee_avatar_${attendee.userId}",
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    attendee.displayName ?: stringResource(R.string.event_participant),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.testTag("attendee_name_${attendee.userId}"),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        label,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMid,
                        modifier = Modifier.testTag("attendee_response_label_${attendee.userId}"),
                    )
                    if (manageable) Icon(
                        Icons.Filled.ArrowDropDown,
                        contentDescription = null,
                        modifier = Modifier.padding(start = 2.dp).size(18.dp),
                        tint = TextMid,
                    )
                    if (attendee.isOptional) Text(
                        " · ${stringResource(R.string.event_optional)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMid,
                    )
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            responses.forEach { (status, resource) ->
                DropdownMenuItem(
                    text = { Text(stringResource(resource)) },
                    onClick = {
                        menu = false
                        onRespond(attendee.userId, status)
                    },
                )
            }
        }
    }
}

@Composable
internal fun AttendeeResponse(
    attendee: EventAttendeeDto,
    manageable: Boolean,
    enabled: Boolean,
    onRespond: (String, String) -> Unit,
) {
    var menu by remember(attendee.userId) { mutableStateOf(false) }
    val responses = listOf("accepted" to R.string.event_rsvp_accepted,
        "tentative" to R.string.event_status_tentative, "declined" to R.string.event_rsvp_declined)
    val label = stringResource(responses.firstOrNull { it.first == attendee.responseStatus }?.second ?: R.string.event_rsvp_pending)
    Box {
        if (manageable) Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clickable(
                    enabled = enabled,
                    onClickLabel = stringResource(R.string.event_response),
                    role = androidx.compose.ui.semantics.Role.Button,
                ) { menu = true }
                .padding(horizontal = 4.dp)
                .testTag("attendee_response_${attendee.userId}"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = TextMid,
                modifier = Modifier.testTag("attendee_response_label_${attendee.userId}"))
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null,
                modifier = Modifier.padding(start = 4.dp).size(20.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                responses.forEach { (status, resource) ->
                    DropdownMenuItem(text = { Text(stringResource(resource)) }, onClick = {
                        menu = false
                        onRespond(attendee.userId, status)
                    })
                }
            }
        } else Row(
            modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 8.dp)
                .testTag("attendee_response_${attendee.userId}"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = TextMid,
                modifier = Modifier.testTag("attendee_response_label_${attendee.userId}"))
        }
    }
}

@Composable
private fun PrivateNoteEditor(
    state: EventDetailViewModel.PrivateNoteState,
    draft: String,
    onDraftChange: (String) -> Unit,
    onSave: (String) -> Unit,
) {
    val dirty = draft != state.note
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().testTag("event_private_note"),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.event_private_note), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.event_private_note_hint), style = MaterialTheme.typography.bodySmall, color = TextMid)
            OutlinedTextField(
                value = draft,
                onValueChange = { if (it.length <= 4000) onDraftChange(it) },
                enabled = !state.saving,
                singleLine = false,
                minLines = 3,
                maxLines = 7,
                modifier = Modifier.fillMaxWidth().testTag("event_private_note_input"),
            )
            if (state.error) Text(
                stringResource(R.string.event_collaboration_error),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
            if (dirty) Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = { onDraftChange(state.note) },
                    enabled = !state.saving,
                    modifier = Modifier.testTag("event_private_note_reset"),
                ) { Text(stringResource(R.string.event_private_note_reset)) }
                Button(
                    onClick = { onSave(draft) },
                    enabled = !state.saving,
                    modifier = Modifier.testTag("event_private_note_save"),
                ) {
                    if (state.saving) CircularProgressIndicator(
                        Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                    else Text(stringResource(R.string.event_save))
                }
            }
        }
    }
}

/** API all-day boundaries are UTC dates and the end date is exclusive. */
@Composable
private fun EventSchedule(event: Event) {
    val prefs = LocalUserPreferences.current
    val locale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
    val dateFormat = detailDateFormatter(prefs.dateFormat, locale)
    val timeFormat = when (prefs.timeFormat) {
        "h24" -> DateTimeFormatter.ofPattern("HH:mm", locale)
        "h12" -> DateTimeFormatter.ofPattern("h:mm a", locale)
        else -> DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
    }
    val zone = if (event.allDay) java.time.ZoneOffset.UTC else prefs.displayZone()
    val start = event.startAt.atZone(zone)
    val end = if (event.allDay) event.endAt.atZone(zone).toLocalDate().minusDays(1)
        .coerceAtLeast(start.toLocalDate()) else event.endAt.atZone(zone).toLocalDate()
    val sameDay = start.toLocalDate() == end
    Surface(color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer, shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (sameDay) Text(start.toLocalDate().format(dateFormat), style = MaterialTheme.typography.titleMedium)
            if (!sameDay || !event.allDay) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(1f).testTag("event_schedule_start"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.event_start), style = MaterialTheme.typography.labelMedium)
                    if (!sameDay) Text(start.toLocalDate().format(dateFormat), style = MaterialTheme.typography.titleMedium)
                    if (!event.allDay) Text(start.format(timeFormat), style = MaterialTheme.typography.titleLarge)
                }
                Column(Modifier.weight(1f).testTag("event_schedule_end"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.event_end), style = MaterialTheme.typography.labelMedium)
                    if (!sameDay) Text(end.format(dateFormat), style = MaterialTheme.typography.titleMedium)
                    if (!event.allDay) Text(event.endAt.atZone(zone).format(timeFormat), style = MaterialTheme.typography.titleLarge)
                }
            }
            Text(if (event.allDay) stringResource(R.string.event_all_day) else zone.id, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun EventMetadataRow(
    icon: ImageVector,
    label: String,
    value: String? = null,
    onClick: (() -> Unit)? = null,
    tag: String = "",
    calendarColor: String? = null,
    valueTag: String = "",
    valueMaxLines: Int = Int.MAX_VALUE,
    valueOverflow: TextOverflow = TextOverflow.Clip,
) {
    Row(
        Modifier.fillMaxWidth().testTag(tag)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick, role = androidx.compose.ui.semantics.Role.Button) else Modifier)
            .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = TimeTreeGreen, modifier = Modifier.size(24.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (value == null) Text(label, style = MaterialTheme.typography.bodyLarge, color = TextHigh)
            else {
                Text(label, style = MaterialTheme.typography.labelMedium, color = TextMid)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    calendarColor?.let {
                        Box(
                            Modifier.size(10.dp).clip(CircleShape)
                                .background(parseHexColor(it, MaterialTheme.colorScheme.primary))
                                .testTag("event-detail-calendar-color"),
                        )
                    }
                    Text(
                        value,
                        modifier = Modifier.then(
                            if (valueTag.isNotEmpty()) Modifier.testTag(valueTag) else Modifier,
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                        color = TextHigh,
                        maxLines = valueMaxLines,
                        overflow = valueOverflow,
                    )
                }
            }
        }
        if (onClick != null) Icon(Icons.Default.ChevronRight, contentDescription = null, tint = TextMid)
    }
}

@Composable
internal fun recurrenceSummary(event: Event): String {
    val raw = event.recurrenceRule.orEmpty()
    val parsed = runCatching { RecurrenceRule.parseOrNull(raw) }.getOrNull()
    val canonicalParts = parsed?.toRRuleString()?.split(';')?.toSet().orEmpty()
    val additionalConstraints = raw.removePrefix("RRULE:").split(';').any { part ->
        val normalized = part.uppercase(Locale.ROOT)
        normalized != "INTERVAL=1" && normalized !in canonicalParts
    }
    val prefs = LocalUserPreferences.current
    val locale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
    val zone = if (event.allDay) java.time.ZoneOffset.UTC else prefs.displayZone()
    val start = event.startAt.atZone(zone)
    val parts = mutableListOf<String>()
    if (parsed == null || additionalConstraints) {
        parts += stringResource(R.string.event_recurrence_custom)
    } else {
        val frequencyLabel = when (parsed.frequency) {
            RecurrenceRule.Frequency.DAILY -> if (parsed.interval == 1) R.string.event_recurrence_daily else R.plurals.event_recurrence_days
            RecurrenceRule.Frequency.WEEKLY -> if (parsed.interval == 1) R.string.event_recurrence_weekly else R.plurals.event_recurrence_weeks
            RecurrenceRule.Frequency.MONTHLY -> if (parsed.interval == 1) R.string.event_recurrence_monthly else R.plurals.event_recurrence_months
            RecurrenceRule.Frequency.YEARLY -> if (parsed.interval == 1) R.string.event_recurrence_yearly else R.plurals.event_recurrence_years
        }
        parts += if (parsed.interval == 1) {
            stringResource(frequencyLabel)
        } else {
            pluralStringResource(frequencyLabel, parsed.interval, parsed.interval)
        }
        val days = parsed.byDay.ifEmpty {
            if (parsed.frequency == RecurrenceRule.Frequency.WEEKLY) listOf(RecurrenceRule.Weekday.fromJava(start.dayOfWeek)) else emptyList()
        }.map { it.javaDay.getDisplayName(java.time.format.TextStyle.FULL, locale) }
        if (days.isNotEmpty()) {
            val weekdays = if (days.size == 1) days.first() else stringResource(R.string.event_recurrence_join_days,
                days.dropLast(1).joinToString(", "), days.last())
            val ordinal = when (parsed.bySetPos) {
                1 -> R.string.event_recurrence_first
                2 -> R.string.event_recurrence_second
                3 -> R.string.event_recurrence_third
                4 -> R.string.event_recurrence_fourth
                5 -> R.string.event_recurrence_fifth
                -1 -> R.string.event_recurrence_last
                else -> null
            }
            parts += when {
                ordinal != null -> stringResource(R.string.event_recurrence_ordinal_day, stringResource(ordinal), weekdays)
                parsed.bySetPos != null -> stringResource(R.string.event_recurrence_from_end, -parsed.bySetPos, weekdays)
                else -> stringResource(R.string.event_recurrence_on_days, weekdays)
            }
        } else if (parsed.frequency == RecurrenceRule.Frequency.MONTHLY || parsed.frequency == RecurrenceRule.Frequency.YEARLY) {
            parts += stringResource(R.string.event_recurrence_month_day, parsed.byMonthDay ?: start.dayOfMonth)
        }
        if (parsed.frequency == RecurrenceRule.Frequency.YEARLY) {
            parts += stringResource(R.string.event_recurrence_in_month,
                java.time.Month.of(parsed.byMonth ?: start.monthValue).getDisplayName(java.time.format.TextStyle.FULL, locale))
        }
        parsed.count?.let { parts += pluralStringResource(R.plurals.event_recurrence_occurrences, it, it) }
    }
    (parsed?.until ?: event.recurrenceUntil)?.let { until ->
        parts += stringResource(R.string.event_recurrence_until, detailDateFormatter(prefs.dateFormat).format(until.atZone(zone)))
    }
    return parts.joinToString(" · ")
}

@Composable
internal fun AttachmentRow(
    attachment: EventAttachmentDto,
    disabled: Boolean,
    busy: Boolean,
    canDelete: Boolean,
    savedOffline: Boolean,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onSaveOffline: () -> Unit,
    onRemoveLocalCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = !disabled, onClickLabel = stringResource(R.string.event_file_open), onClick = onOpen)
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
            Icon(Icons.Default.AttachFile, contentDescription = null, tint = TimeTreeGreen)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = attachment.originalName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextHigh,
                )
                Text(
                    text = "${attachment.mimeType} · ${formatBytes(attachment.sizeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMid,
                )
                if (savedOffline) {
                    Text(
                        text = stringResource(R.string.event_file_offline_available),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            Box {
                IconButton(onClick = { menuOpen = true }, enabled = !disabled) {
                    Icon(Icons.Default.MoreVert, contentDescription = attachment.originalName)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.event_file_open)) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, null) }, onClick = { menuOpen = false; onOpen() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.event_file_share)) },
                        leadingIcon = { Icon(Icons.Default.Share, null) }, onClick = { menuOpen = false; onShare() })
                    if (savedOffline) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.event_file_remove_local_copy)) },
                            leadingIcon = { Icon(Icons.Default.DeleteOutline, null) },
                            onClick = { menuOpen = false; onRemoveLocalCopy() },
                        )
                    } else {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.event_file_save_offline)) },
                            leadingIcon = { Icon(Icons.Default.FileDownload, null) },
                            onClick = { menuOpen = false; onSaveOffline() },
                        )
                    }
                    if (canDelete) DropdownMenuItem(text = { Text(stringResource(R.string.event_file_delete), color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Default.DeleteOutline, null) }, onClick = { menuOpen = false; onDelete() })
                }
            }
        }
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
private fun CommentRow(
    comment: EventComment,
    isOwn: Boolean,
    authorDisplayName: String?,
    authorAvatarUrl: String?,
    onEdit: (String) -> Unit,
    onDelete: () -> Unit,
    reactionContent: @Composable () -> Unit = {},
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
            CommentAvatar(authorDisplayName, authorAvatarUrl, tag = "comment_avatar_${comment.id}")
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
                    .testTag("comment_bubble_${comment.id}")
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (editing) {
                        OutlinedTextField(
                            value = editValue,
                            onValueChange = { editValue = it },
                            modifier = Modifier.widthIn(min = 200.dp),
                            singleLine = false,
                            maxLines = 6,
                        )
                    } else {
                        Text(text = comment.body, color = textColor, style = MaterialTheme.typography.bodyMedium)
                    }
                    Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = formatTimestamp(comment.createdAt),
                            color = TextMid,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.testTag("comment_timestamp_${comment.id}"),
                        )
                        if (comment.updatedAt != comment.createdAt) {
                            Text(
                                text = " · ${stringResource(R.string.comment_edited_marker)}",
                                color = TextMid,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
            if (!editing) Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) { reactionContent() }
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
            CommentAvatar(authorDisplayName, authorAvatarUrl, color = TimeTreeGreen, tag = "comment_avatar_${comment.id}")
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
private fun AvatarCircle(
    seed: String,
    color: Color = MaterialTheme.colorScheme.secondaryContainer,
    size: androidx.compose.ui.unit.Dp = 32.dp,
    tag: String = "",
) {
    val initial = seed.firstOrNull()?.uppercaseChar()?.toString().orEmpty()
    val fontSize = if (size <= 28.dp) 12.sp else 13.sp
    val lineHeight = if (size <= 28.dp) 14.sp else 16.sp
    val scaledSize = with(LocalDensity.current) { maxOf(size, lineHeight.toDp() + 8.dp) }
    Box(
        modifier = Modifier
            .size(scaledSize)
            .clip(CircleShape)
            .background(color)
            .then(if (tag.isEmpty()) Modifier else Modifier.testTag(tag)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            color = if (color.luminance() > 0.5f) Color(0xFF18251D) else Color.White,
            fontSize = fontSize,
            lineHeight = lineHeight,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun CommentAvatar(
    displayName: String?,
    avatarUrl: String?,
    color: Color = MaterialTheme.colorScheme.secondaryContainer,
    tag: String,
) {
    AccountAvatar(
        avatarUrl = avatarUrl,
        displayName = displayName,
        size = 32.dp,
        color = color,
        tag = tag,
    )
}

@Composable
internal fun CommentInputBar(
    enabled: Boolean,
    onSend: (String) -> Unit,
    sending: Boolean = false,
    text: String? = null,
    error: Boolean = false,
    onTextChange: (String) -> Unit = {},
    onInputOpened: () -> Unit = {},
) {
    var localText by rememberSaveable { mutableStateOf("") }
    var focused by remember { mutableStateOf(false) }
    var previousFocused by remember { mutableStateOf(false) }
    var openedForCurrentInput by remember { mutableStateOf(false) }
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var previousImeVisible by remember { mutableStateOf(false) }
    val displayedText = text ?: localText

    LaunchedEffect(focused, imeVisible) {
        val focusedNow = focused && !previousFocused
        val keyboardOpened = imeVisible && !previousImeVisible
        if ((focusedNow || keyboardOpened) && !openedForCurrentInput) {
            onInputOpened()
            openedForCurrentInput = true
        }
        if (!focused || (previousImeVisible && !imeVisible)) {
            openedForCurrentInput = false
        }
        previousFocused = focused
        previousImeVisible = imeVisible
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .imePadding()
            .testTag("comment_input_bar"),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextField(
                    value = displayedText,
                    onValueChange = { value ->
                        if (text == null) localText = value
                        onTextChange(value)
                    },
                    placeholder = { Text(stringResource(R.string.comment_input_hint), color = TextMid) },
                    modifier = Modifier
                        .weight(1f)
                        .onFocusEvent { focused = it.isFocused }
                        .testTag("comment_input"),
                    singleLine = false,
                    maxLines = 4,
                    enabled = enabled && !sending,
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
                val canSend = enabled && !sending && displayedText.isNotBlank()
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
                                onSend(displayedText)
                                if (text == null) localText = ""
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
            if (error) Text(
                text = stringResource(R.string.comment_send_error),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .testTag("comment_send_error"),
            )
        }
    }
}

// ---- formatters ---------------------------------------------------------

@Composable
private fun formatTimestamp(at: Instant): String {
    val locale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
    val (timeFormatter, dateFormatter) = remember(locale) {
        DateTimeFormatter.ofPattern("HH:mm", locale) to DateTimeFormatter.ofPattern("dd.MM. HH:mm", locale)
    }
    val zone = LocalUserPreferences.current.displayZone()
    val zoned = at.atZone(zone)
    val today = Instant.now().atZone(zone).toLocalDate()
    return if (zoned.toLocalDate() == today) timeFormatter.format(zoned) else dateFormatter.format(zoned)
}

// ---- T-D2: reactions bar -------------------------------------------------

/** Curated default emoji set shown in the picker bottom-sheet. Ordered to
 *  match the TimeTree app's reaction set. */
private val DEFAULT_REACTION_EMOJIS = listOf("👍", "❤️", "😂", "😮", "😢", "🎉", "🙏", "🔥")

@Composable
internal fun ReactionFeedback(state: ReactionsRepository.State, onRetry: () -> Unit) {
    if (state.error != null) {
        Text(stringResource(R.string.reaction_error), color = MaterialTheme.colorScheme.error)
        TextButton(onClick = onRetry, enabled = !state.loading) { Text(stringResource(R.string.event_file_retry)) }
    }
}

/** Horizontal chip row rendered under the event-details section. Renders
 *  one chip per distinct emoji (`{emoji} {count}`) plus an "Add" chip at
 *  the end that opens the [ReactionPickerSheet]. */
@Composable
internal fun ReactionsBar(
    aggregates: List<ReactionsRepository.Aggregate>,
    enabled: Boolean,
    onToggle: (String) -> Unit,
    onShowPeople: (String) -> Unit = {},
    tagPrefix: String = "",
    alignEnd: Boolean? = null,
) {
    var showSheet by remember { mutableStateOf(false) }
    val scrollState = androidx.compose.foundation.rememberScrollState()
    if (alignEnd == null) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(scrollState).testTag("${tagPrefix}reactions_bar"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (aggregate in aggregates) {
                ReactionChip(aggregate, enabled, onClick = { onToggle(aggregate.emoji) },
                    onShowPeople = { onShowPeople(aggregate.emoji) }, tagPrefix = tagPrefix)
            }
            AddReactionChip(enabled = enabled, onClick = { showSheet = true }, tagPrefix = tagPrefix)
        }
    } else {
        Box(
            modifier = Modifier.fillMaxWidth().testTag("${tagPrefix}reactions_bar"),
            contentAlignment = if (alignEnd) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Row(
                modifier = Modifier.wrapContentWidth().horizontalScroll(scrollState),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (aggregate in aggregates) {
                    ReactionChip(aggregate, enabled, onClick = { onToggle(aggregate.emoji) },
                        onShowPeople = { onShowPeople(aggregate.emoji) }, tagPrefix = tagPrefix)
                }
                AddReactionChip(enabled = enabled, onClick = { showSheet = true }, tagPrefix = tagPrefix, compactVisual = true)
            }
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
    onShowPeople: () -> Unit,
    tagPrefix: String,
) {
    val mine = aggregate.reactedByMe
    val container = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
    val border = if (mine) TimeTreeGreen else Divider
    val textColor = if (mine) TimeTreeGreen else TextHigh
    val peopleActionLabel = stringResource(R.string.reaction_people_title)
    val cd = pluralStringResource(
        R.plurals.reaction_chip_cd,
        aggregate.count,
        aggregate.emoji,
        aggregate.count,
    )
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .testTag("${tagPrefix}reaction_chip_${aggregate.emoji}")
            .combinedClickable(
                enabled = enabled,
                role = androidx.compose.ui.semantics.Role.Button,
                onLongClickLabel = peopleActionLabel,
                onLongClick = onShowPeople,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = cd
                selected = mine
                customActions = listOf(
                    CustomAccessibilityAction(peopleActionLabel) {
                        onShowPeople()
                        true
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 36.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(container)
                .border(width = if (mine) 1.5.dp else 1.dp, color = border, shape = RoundedCornerShape(8.dp))
                .padding(horizontal = 6.dp)
                .testTag("${tagPrefix}reaction_visual_${aggregate.emoji}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = aggregate.emoji,
                fontSize = 18.sp,
                lineHeight = 22.sp,
                overflow = TextOverflow.Visible,
                modifier = Modifier.testTag("${tagPrefix}reaction_emoji_${aggregate.emoji}"),
            )
            Text(
                text = aggregate.count.toString(),
                style = MaterialTheme.typography.labelLarge,
                color = textColor,
                overflow = TextOverflow.Visible,
                modifier = Modifier.testTag("${tagPrefix}reaction_count_${aggregate.emoji}"),
                fontWeight = if (mine) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }
}

@Composable
private fun AddReactionChip(enabled: Boolean, onClick: () -> Unit, tagPrefix: String = "", compactVisual: Boolean = false) {
    val cd = stringResource(R.string.reaction_add_cd)
    Box(
        modifier = Modifier
            .size(48.dp)
            .clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button) { onClick() }
            .testTag("${tagPrefix}reaction_add")
            .semantics { contentDescription = cd },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.then(if (compactVisual) Modifier.size(32.dp) else Modifier.fillMaxSize())
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(1.dp, Divider, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.AddReaction,
                contentDescription = null,
                tint = TextMid,
                modifier = Modifier.size(if (compactVisual) 16.dp else 18.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReactionPeopleSheet(
    people: EventDetailViewModel.ReactionPeopleState,
    onDismiss: () -> Unit,
    onLoadMore: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)
            .testTag("reaction_people_sheet")) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(people.emoji, style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.event_detail_section_reactions), style = MaterialTheme.typography.titleLarge)
            }
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(people.people, key = { it.id }) { person ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(person.displayName, style = MaterialTheme.typography.bodyLarge)
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 8.dp))
                }
                if (people.error) item {
                    Column {
                        Text(stringResource(R.string.reaction_error), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = onLoadMore) { Text(stringResource(R.string.event_file_retry)) }
                    }
                }
                if (!people.loading && !people.error && people.people.isEmpty()) {
                    item { Text(stringResource(R.string.reaction_people_empty), Modifier.padding(12.dp)) }
                }
                if (!people.loading && !people.error && people.cursor != null) {
                    item {
                        TextButton(onClick = onLoadMore, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.reaction_people_more))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReactionPickerSheet(
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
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
