package com.timeleaf.ui.event

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.timeleaf.data.attachments.EventAttachmentRepository
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.network.ApiFailureException
import com.timeleaf.data.repository.CommentsRepository
import com.timeleaf.data.repository.ReactionsRepository
import com.timeleaf.data.repository.OfflineCollaborationRepository
import com.timeleaf.data.repository.OfflineCachedOptions
import com.timeleaf.data.sync.MutationQueue
import com.timeleaf.data.network.EventAttachmentDto
import com.timeleaf.data.network.EventAttendeeDto
import com.timeleaf.data.network.AddReactionRequest
import com.timeleaf.data.network.ReactionPersonDto
import com.timeleaf.ui.settings.requiredData
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventComment
import com.timeleaf.domain.model.EventStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import com.timeleaf.data.repository.toEntity
import retrofit2.HttpException

/**
 * State + actions for [EventDetailScreen]. Loads the event from local Room
 * cache (offline-first) and the current user id from the backend so the
 * UI can decide who may edit/delete which comment.
 */
@HiltViewModel
class EventDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val commentsRepository: CommentsRepository,
    private val reactionsRepository: ReactionsRepository,
    private val eventDao: EventDao,
    private val api: TimeLeafApi,
    private val mutationQueue: MutationQueue,
    private val attachmentRepository: EventAttachmentRepository,
    private val offlineCollaborationRepository: OfflineCollaborationRepository? = null,
) : ViewModel() {

    /** Route argument set in [com.timeleaf.ui.MainActivity]. */
    val eventId: String = savedStateHandle.get<String>("eventId").orEmpty()

    private val _event = MutableStateFlow<Event?>(null)
    val event: StateFlow<Event?> = _event.asStateFlow()
    private val _eventLoading = MutableStateFlow(true)
    val eventLoading = _eventLoading.asStateFlow()
    private val _offline = MutableStateFlow(false)
    /** Last event refresh failed for connectivity; cached details stay readable. */
    val offline = _offline.asStateFlow()
    private val _permissionBlocked = MutableStateFlow(false)
    val permissionBlocked = _permissionBlocked.asStateFlow()
    private val _permissionRetryCompleted = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val permissionRetryCompleted = _permissionRetryCompleted.asSharedFlow()

    private val _currentUserId = MutableStateFlow<String?>(null)
    val currentUserId: StateFlow<String?> = _currentUserId.asStateFlow()
    private val _currentUserDisplayName = MutableStateFlow<String?>(null)
    val currentUserDisplayName = _currentUserDisplayName.asStateFlow()
    private val _currentUserAvatarUrl = MutableStateFlow<String?>(null)
    val currentUserAvatarUrl = _currentUserAvatarUrl.asStateFlow()
    private val _commentAuthorNames = MutableStateFlow<Map<String, String>>(emptyMap())
    val commentAuthorNames = _commentAuthorNames.asStateFlow()
    private val _commentAuthorAvatarUrls = MutableStateFlow<Map<String, String>>(emptyMap())
    val commentAuthorAvatarUrls = _commentAuthorAvatarUrls.asStateFlow()

    data class PrivateNoteState(
        val ownerId: String,
        val note: String,
        val saving: Boolean = false,
        val error: Boolean = false,
        val saveRevision: Int = 0,
    )
    private val _privateNote = MutableStateFlow<PrivateNoteState?>(null)
    val privateNote = _privateNote.asStateFlow()
    private var noteGeneration = 0

    private val _attendees = MutableStateFlow<List<EventAttendeeDto>>(emptyList())
    val attendees = _attendees.asStateFlow()
    private val _manageablePeople = MutableStateFlow<Set<String>>(emptySet())
    val manageablePeople = _manageablePeople.asStateFlow()
    private val _attendeesLoading = MutableStateFlow(false)
    val attendeesLoading = _attendeesLoading.asStateFlow()
    private val _attendeesError = MutableStateFlow(false)
    val attendeesError = _attendeesError.asStateFlow()
    private val _attendeesCached = MutableStateFlow(false)
    val attendeesCached = _attendeesCached.asStateFlow()
    data class AttendeeSyncState(val pending: Boolean = false, val errorCode: String? = null)
    val attendeeSyncState: StateFlow<AttendeeSyncState> =
        combine(
            offlineCollaborationRepository?.observePendingAttendeeMutations()
                ?: kotlinx.coroutines.flow.emptyFlow<List<com.timeleaf.data.repository.PendingAttendeeMutation>>(),
            eventDao.observeEvent(eventId),
        ) { pending, entity ->
            val rosterId = entity?.parentEventId ?: eventId
            pending.firstOrNull { it.eventId == rosterId }?.let {
                    AttendeeSyncState(true, it.lastErrorCode)
                } ?: AttendeeSyncState()
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AttendeeSyncState())

    private val _commentReactions = MutableStateFlow<Map<String, ReactionsRepository.State>>(emptyMap())
    val commentReactions = _commentReactions.asStateFlow()
    private val commentReactionMutations = mutableSetOf<String>()
    data class ReactionPeopleState(
        val emoji: String,
        val commentId: String?,
        val people: List<ReactionPersonDto> = emptyList(),
        val cursor: String? = null,
        val loading: Boolean = false,
        val error: Boolean = false,
    )
    private val _reactionPeople = MutableStateFlow<ReactionPeopleState?>(null)
    val reactionPeople = _reactionPeople.asStateFlow()

    private val _attachments = MutableStateFlow<List<EventAttachmentDto>>(emptyList())
    val attachments: StateFlow<List<EventAttachmentDto>> = _attachments.asStateFlow()

    private val _attachmentsLoading = MutableStateFlow(false)
    val attachmentsLoading: StateFlow<Boolean> = _attachmentsLoading.asStateFlow()

    private val _attachmentsError = MutableStateFlow(false)
    val attachmentsError = _attachmentsError.asStateFlow()
    private val _savedAttachmentIds = MutableStateFlow<Set<String>>(emptySet())
    val savedAttachmentIds = _savedAttachmentIds.asStateFlow()
    private val _attachmentOperationId = MutableStateFlow<String?>(null)
    val attachmentOperationId = _attachmentOperationId.asStateFlow()
    private val _attachmentActionError = MutableStateFlow(false)
    val attachmentActionError = _attachmentActionError.asStateFlow()
    private val _attachmentOwners = MutableStateFlow<Set<String>>(emptySet())
    val attachmentOwners = _attachmentOwners.asStateFlow()
    private val _deletingAttachment = MutableStateFlow<String?>(null)
    val deletingAttachment = _deletingAttachment.asStateFlow()

    data class CommentComposerState(
        val draft: String = "",
        val sending: Boolean = false,
        val error: Boolean = false,
        val successfulSends: Int = 0,
    )
    private val _commentComposer = MutableStateFlow(CommentComposerState())
    val commentComposer = _commentComposer.asStateFlow()

    val comments: StateFlow<List<EventComment>> = commentsRepository.observe(eventId)
        .map { it.comments }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val state: StateFlow<CommentsRepository.State> = commentsRepository.observe(eventId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CommentsRepository.State())

    val reactionsState: StateFlow<ReactionsRepository.State> = reactionsRepository.observe(eventId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReactionsRepository.State())

    init {
        if (eventId.isNotBlank()) {
            viewModelScope.launch {
                loadEvent()
                if (_event.value?.visibility == "full" && _event.value?.syncedAt != null) {
                    loadAttendees()
                    loadAttachments()
                    _event.value?.calendarId?.let { loadCalendarMembers(it) }
                    commentsRepository.loadInitial(eventId)
                    reactionsRepository.loadInitial(eventId)
                }
            }
            viewModelScope.launch {
                eventDao.observeEvent(eventId).collect { entity ->
                    if (_privateNote.value != null && (entity == null || entity.isDeleted || entity.visibility != "full")) {
                        noteGeneration++
                        _privateNote.value = null
                    }
                    if (entity == null || entity.isDeleted || entity.visibility != "full") {
                        _commentAuthorNames.value = emptyMap()
                        _commentAuthorAvatarUrls.value = emptyMap()
                    }
                    _event.value = entity?.toDomain()
                    _permissionBlocked.value = entity?.permissionBlocked == true
                }
            }
        }
    }

    private suspend fun loadEvent() {
        val generation = ++noteGeneration
        _commentAuthorNames.value = emptyMap()
        _commentAuthorAvatarUrls.value = emptyMap()
        _eventLoading.value = true
        try {
            loadMe()
            val localDraft = eventDao.getEventById(eventId)?.takeIf {
                it.isDirty && it.syncedAt == null && !it.isDeleted
            }
            if (localDraft != null) {
                _offline.value = false
                _event.value = localDraft.toDomain()
                _permissionBlocked.value = localDraft.permissionBlocked
                return
            }
            val response = api.getEvent(eventId)
            if (response.error?.code?.let { it in ACCESS_REMOVED_ERROR_CODES } == true) {
                attachmentRepository.removeEventCopies(eventId)
                _attachments.value = emptyList()
                _savedAttachmentIds.value = emptySet()
                offlineCollaborationRepository?.retainAfterAuthorizationFailure(eventId)
                eventDao.delete(eventId)
                _event.value = null
                _privateNote.value = null
                _permissionBlocked.value = false
                return
            }
            _offline.value = false
            response.data?.let {
                eventDao.upsert(it.toEntity())
                if ((it.visibility ?: "full") != "full") {
                    _privateNote.value = null
                    attachmentRepository.removeEventCopies(eventId)
                    _attachments.value = emptyList()
                    _savedAttachmentIds.value = emptySet()
                }
                if (generation == noteGeneration && (it.visibility ?: "full") == "full") {
                    _currentUserId.value?.let { owner ->
                        _privateNote.value = PrivateNoteState(owner, it.privateNote.orEmpty())
                    }
                }
            }
        } catch (failure: HttpException) {
            _offline.value = false
            if (failure.code() == 404 || failure.code() == 403) {
                attachmentRepository.removeEventCopies(eventId)
                _attachments.value = emptyList()
                _savedAttachmentIds.value = emptySet()
                offlineCollaborationRepository?.retainAfterAuthorizationFailure(eventId)
                val localDraft = eventDao.getEventById(eventId)?.takeIf {
                    it.isDirty && it.syncedAt == null && !it.isDeleted
                }
                if (localDraft != null) {
                    _event.value = localDraft.toDomain()
                    _permissionBlocked.value = localDraft.permissionBlocked
                } else {
                    eventDao.delete(eventId)
                    _event.value = null
                    _privateNote.value = null
                    _permissionBlocked.value = false
                }
                return
            }
        } catch (_: java.io.IOException) {
            _privateNote.value = null
            _offline.value = true
        } finally {
            _eventLoading.value = false
        }
        runCatching { eventDao.getEventById(eventId) }.getOrNull()?.let { entity ->
            _event.value = entity.toDomain()
            _permissionBlocked.value = entity.permissionBlocked
        }
    }

    private suspend fun loadMe() {
        val profile = runCatching { api.getMe().data }
        if (profile.isSuccess) {
            val user = profile.getOrNull()
            _currentUserId.value = user?.id
            _currentUserDisplayName.value = user?.displayName?.takeIf { it.isNotBlank() }
            _currentUserAvatarUrl.value = user?.avatarUrl
        }
    }

    private suspend fun loadCalendarMembers(calendarId: String) {
        runCatching { api.getCalendarMembers(calendarId).data?.members }
            .getOrNull()?.let { members ->
                _attachmentOwners.value = members.filter { it.role == "owner" && it.acceptedAt != null }
                    .map { it.userId }.toSet()
                _commentAuthorNames.value = members.mapNotNull { member ->
                    member.displayName?.takeIf { it.isNotBlank() }?.let { member.userId to it }
                }.toMap()
                _commentAuthorAvatarUrls.value = members.mapNotNull { member ->
                    member.avatarUrl?.takeIf { it.isNotBlank() }?.let { member.userId to it }
                }.toMap()
            }
    }

    fun savePrivateNote(note: String): Boolean {
        val snapshot = _privateNote.value ?: return false
        if (note.length > 4000 || snapshot.saving || _eventLoading.value ||
            _offline.value || _event.value?.visibility != "full" ||
            snapshot.ownerId != _currentUserId.value) return false
        val generation = noteGeneration
        val saveRevision = snapshot.saveRevision + 1
        _privateNote.value = snapshot.copy(saving = true, error = false, saveRevision = saveRevision)
        viewModelScope.launch {
            try {
                val owner = api.getMe().requiredData().id
                val fresh = api.getEvent(eventId).requiredData()
                if (owner != snapshot.ownerId || (fresh.visibility ?: "full") != "full") {
                    if (generation == noteGeneration) {
                        _privateNote.value = null
                        eventDao.upsert(fresh.toEntity())
                    }
                    return@launch
                }
                if (generation != noteGeneration || _event.value?.visibility != "full") return@launch
                api.setEventNote(eventId, mapOf("private_note" to note)).requiredData()
                if (generation == noteGeneration) _privateNote.value = snapshot.copy(
                    note = note,
                    saving = false,
                    error = false,
                    saveRevision = saveRevision,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (generation == noteGeneration) {
                    if (failure is HttpException && failure.code() in setOf(401, 403, 404)) {
                        _privateNote.value = null
                    } else _privateNote.value = snapshot.copy(error = true, saveRevision = saveRevision)
                }
            }
        }
        return true
    }

    private suspend fun loadAttendees() {
        _attendeesLoading.value = true
        _attendeesError.value = false
        try {
            val people = offlineCollaborationRepository?.people()
                ?: OfflineCachedOptions(api.getPeople().requiredData(), false, null)
            val attendees = offlineCollaborationRepository?.eventAttendees(eventId)
                ?: OfflineCachedOptions(api.getEventAttendees(eventId).requiredData(), false, null)
            _manageablePeople.value = if (people.isCached || attendees.isCached) {
                emptySet()
            } else {
                people.values.filter { it.canManage }.map { it.id }.toSet()
            }
            _attendees.value = attendees.values.map { attendee ->
                attendee.copy(displayName = people.values.firstOrNull { it.id == attendee.userId }?.displayName ?: attendee.displayName)
            }
            _attendeesCached.value = people.isCached || attendees.isCached
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            _attendeesError.value = true
            _attendeesCached.value = false
        } finally {
            _attendeesLoading.value = false
        }
    }

    fun refreshAttendees() {
        if (_event.value?.visibility != "full") return
        viewModelScope.launch { loadAttendees() }
    }

    fun respond(personId: String, response: String) {
        if (_event.value?.visibility != "full" || personId !in _manageablePeople.value || _attendeesLoading.value) return
        if (response !in setOf("accepted", "tentative", "declined")) return
        viewModelScope.launch {
            _attendeesLoading.value = true
            _attendeesError.value = false
            try {
                api.respondEvent(eventId, personId, mapOf("response_status" to response)).requiredData()
                loadAttendees()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _attendeesError.value = true
            } finally {
                _attendeesLoading.value = false
            }
        }
    }

    private suspend fun loadAttachments() {
        _attachmentsLoading.value = true
        _attachmentsError.value = false
        try {
            val res = api.getEventAttachments(eventId)
            if (res.error != null) {
                _attachmentsError.value = true
                if (res.error.code in ACCESS_REMOVED_ERROR_CODES) {
                    attachmentRepository.removeEventCopies(eventId)
                    _attachments.value = emptyList()
                    _savedAttachmentIds.value = emptySet()
                } else {
                    loadSavedAttachments()
                }
            } else if (res.data != null) {
                attachmentRepository.reconcile(eventId, res.data)
                _attachments.value = res.data
                _savedAttachmentIds.value = attachmentRepository.savedCopies(eventId)
                    .map { it.attachment.id }.toSet()
            } else {
                _attachmentsError.value = true
                loadSavedAttachments()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            _attachmentsError.value = true
            if (failure is HttpException && failure.code() in setOf(403, 404)) {
                attachmentRepository.removeEventCopies(eventId)
                _attachments.value = emptyList()
                _savedAttachmentIds.value = emptySet()
            } else {
                loadSavedAttachments()
            }
        } finally {
            _attachmentsLoading.value = false
        }
    }

    private suspend fun loadSavedAttachments() {
        val saved = attachmentRepository.savedCopies(eventId)
        _attachments.value = saved.map { it.attachment }
        _savedAttachmentIds.value = saved.map { it.attachment.id }.toSet()
    }

    fun saveAttachmentOffline(attachment: EventAttachmentDto) {
        if (_event.value?.visibility != "full" || attachment.eventId != eventId ||
            _attachmentOperationId.value != null || attachment.id in _savedAttachmentIds.value
        ) return
        viewModelScope.launch {
            _attachmentActionError.value = false
            _attachmentOperationId.value = attachment.id
            try {
                attachmentRepository.saveOffline(attachment)
                _savedAttachmentIds.value += attachment.id
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _attachmentActionError.value = true
            } finally {
                _attachmentOperationId.value = null
            }
        }
    }

    fun removeLocalAttachmentCopy(attachment: EventAttachmentDto) {
        if (attachment.eventId != eventId || _attachmentOperationId.value != null) return
        viewModelScope.launch {
            _attachmentActionError.value = false
            _attachmentOperationId.value = attachment.id
            try {
                attachmentRepository.removeLocalCopy(eventId, attachment.id)
                _savedAttachmentIds.value -= attachment.id
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _attachmentActionError.value = true
            } finally {
                _attachmentOperationId.value = null
            }
        }
    }

    fun clearAttachmentActionError() {
        _attachmentActionError.value = false
    }

    fun refresh() {
        viewModelScope.launch { commentsRepository.loadInitial(eventId) }
    }

    fun reload() {
        if (_privateNote.value?.saving == true) return
        noteGeneration++
        viewModelScope.launch {
            loadEvent()
            if (_event.value?.visibility == "full" && _event.value?.syncedAt != null) {
                loadAttendees()
                loadAttachments()
                _event.value?.calendarId?.let { loadCalendarMembers(it) }
                commentsRepository.loadInitial(eventId)
                reactionsRepository.loadInitial(eventId)
            }
        }
    }

    fun retryPermissionBlockedEvent() {
        viewModelScope.launch {
            if (mutationQueue.retryPermissionBlockedEvent(eventId)) {
                _permissionRetryCompleted.emit(Unit)
            }
        }
    }

    fun loadOlder() {
        viewModelScope.launch { commentsRepository.loadOlder(eventId) }
    }

    fun updateCommentDraft(body: String) {
        if (_commentComposer.value.sending) return
        _commentComposer.value = _commentComposer.value.copy(draft = body)
    }

    fun send(body: String) {
        if (_event.value?.visibility != "full") return
        val author = _currentUserId.value ?: return
        val trimmed = body.trim()
        if (trimmed.isEmpty() || _commentComposer.value.sending) return
        val composer = _commentComposer.value.copy(
            draft = body,
            sending = true,
            error = false,
        )
        _commentComposer.value = composer
        viewModelScope.launch {
            val result = try {
                commentsRepository.create(eventId, author, trimmed)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Result.failure(failure)
            }
            if (result.isSuccess) {
                _commentComposer.value = composer.copy(
                    draft = "",
                    sending = false,
                    error = false,
                    successfulSends = composer.successfulSends + 1,
                )
            } else {
                commentsRepository.clearError(eventId)
                _commentComposer.value = composer.copy(
                    sending = false,
                    error = true,
                )
            }
        }
    }

    fun edit(commentId: String, body: String) {
        if (_event.value?.visibility != "full") return
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { commentsRepository.update(eventId, commentId, trimmed) }
    }

    fun delete(commentId: String) {
        viewModelScope.launch { commentsRepository.delete(eventId, commentId) }
        reactionsRepository.clearError(eventId)
    }

    /**
     * Toggles the caller's reaction with [emoji] on the current event.
     * No-op while the current user id has not been resolved yet so we never
     * issue a request without an author.
     */
    fun toggleReaction(emoji: String) {
        if (_event.value?.visibility != "full") return
        val viewer = _currentUserId.value ?: return
        val trimmed = emoji.trim()
        if (trimmed.isEmpty() || trimmed.length > 16) return
        viewModelScope.launch { reactionsRepository.toggle(eventId, trimmed, viewer) }
    }

    fun clearError() {
        commentsRepository.clearError(eventId)
    }

    fun loadCommentReactions(commentId: String, retry: Boolean = false) {
        if (_event.value?.visibility != "full") return
        val current = _commentReactions.value[commentId]
        if (current?.loading == true || current?.pending == true || (current != null && !retry)) return
        _commentReactions.value += (commentId to (current ?: ReactionsRepository.State()).copy(loading = true, error = null))
        viewModelScope.launch {
            try {
                val data = api.getCommentReactions(eventId, commentId).requiredData()
                _commentReactions.value += (commentId to ReactionsRepository.State(
                    aggregates = data.map { ReactionsRepository.Aggregate(it.emoji, it.count, it.reactedByMe, it.users) }))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _commentReactions.value += (commentId to (current ?: ReactionsRepository.State()).copy(error = "load_failed"))
            }
        }
    }

    fun toggleCommentReaction(commentId: String, emoji: String) {
        val viewer = _currentUserId.value ?: return
        if (_event.value?.visibility != "full" || emoji.isBlank() || emoji.length > 16 ||
            commentId in commentReactionMutations) return
        val snapshot = _commentReactions.value[commentId] ?: return
        if (snapshot.loading) return
        val willAdd = snapshot.aggregates.none { it.emoji == emoji && it.reactedByMe }
        commentReactionMutations += commentId
        _commentReactions.value += (commentId to snapshot.copy(
            aggregates = ReactionsRepository.applyOptimistic(snapshot.aggregates, emoji, viewer, willAdd),
            pending = true,
            error = null,
        ))
        viewModelScope.launch {
            try {
                val data = if (!willAdd) {
                    api.removeCommentReaction(eventId, commentId, emoji).requiredData()
                } else api.addCommentReaction(eventId, commentId, AddReactionRequest(emoji)).requiredData()
                _commentReactions.value += (commentId to ReactionsRepository.State(
                    aggregates = data.map { ReactionsRepository.Aggregate(it.emoji, it.count, it.reactedByMe, it.users) }))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _commentReactions.value += (commentId to snapshot.copy(error = "toggle_failed"))
            } finally {
                commentReactionMutations -= commentId
            }
        }
    }

    fun showReactionPeople(commentId: String?, emoji: String) {
        if (_event.value?.visibility != "full") return
        _reactionPeople.value = ReactionPeopleState(emoji, commentId)
        loadReactionPeople()
    }

    fun dismissReactionPeople() { _reactionPeople.value = null }

    fun loadReactionPeople() {
        val snapshot = _reactionPeople.value ?: return
        if (snapshot.loading || _event.value?.visibility != "full") return
        val loading = snapshot.copy(loading = true, error = false)
        _reactionPeople.value = loading
        viewModelScope.launch {
            try {
                val page = if (snapshot.commentId == null) api.getEventReactionPeople(eventId, snapshot.emoji, snapshot.cursor).requiredData()
                    else api.getCommentReactionPeople(eventId, snapshot.commentId, snapshot.emoji, snapshot.cursor).requiredData()
                if (_reactionPeople.value === loading) _reactionPeople.value = snapshot.copy(
                    people = (snapshot.people + page.people).distinctBy { it.id }, cursor = page.nextCursor)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (_reactionPeople.value === loading) _reactionPeople.value = snapshot.copy(error = true)
            }
        }
    }

    fun retryReactions() {
        if (_event.value?.visibility != "full") return
        viewModelScope.launch { reactionsRepository.loadInitial(eventId) }
    }

    fun refreshAttachments() {
        viewModelScope.launch { loadAttachments() }
    }

    suspend fun removeAttachment(attachment: EventAttachmentDto) {
        check(_event.value?.visibility == "full")
        check(attachment.uploadedBy == _currentUserId.value || _currentUserId.value in _attachmentOwners.value)
        _deletingAttachment.value = attachment.id
        try {
            val response = api.deleteEventAttachment(eventId, attachment.id)
            response.error?.let { throw ApiFailureException(it.code) }
            _attachments.value = _attachments.value.filterNot { it.id == attachment.id }
            attachmentRepository.removeLocalCopy(eventId, attachment.id)
            _savedAttachmentIds.value -= attachment.id
        } finally {
            _deletingAttachment.value = null
        }
    }
}

private val ACCESS_REMOVED_ERROR_CODES = setOf("FORBIDDEN", "RESOURCE_NOT_FOUND")

private fun com.timeleaf.data.db.entity.EventEntity.toDomain(): Event = Event(
    id = id,
    calendarId = calendarId,
    createdBy = createdBy,
    title = title,
    description = description,
    startAt = startAt,
    endAt = endAt,
    allDay = allDay,
    location = location,
    url = url,
    labelColor = labelColor,
    recurrenceRule = recurrenceRule,
    recurrenceUntil = recurrenceUntil,
    parentEventId = parentEventId,
    recurrenceSeriesId = recurrenceSeriesId,
    seriesVersion = seriesVersion,
    reminderOffsets = reminderOffsets,
    eventReminderDefault = eventReminderDefault,
    personalReminderOverride = personalReminderOverride,
    effectiveReminder = effectiveReminder,
    status = runCatching { EventStatus.valueOf(status.uppercase()) }.getOrDefault(EventStatus.CONFIRMED),
    version = version,
    syncedAt = syncedAt,
    isDirty = isDirty,
    pinned = pinned,
    occurrenceStartAt = occurrenceStart,
    canEdit = canEdit,
    visibility = visibility,
)
