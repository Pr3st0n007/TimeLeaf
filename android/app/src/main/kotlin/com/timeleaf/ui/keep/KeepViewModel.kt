package com.timeleaf.ui.keep

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.db.entity.CalendarEntity
import com.timeleaf.data.repository.MemosRepository
import com.timeleaf.domain.model.Memo
import com.timeleaf.domain.model.MemoComment
import com.timeleaf.domain.model.MemoReaction
import com.timeleaf.data.repository.MemoInteractionsRepository
import com.timeleaf.ui.util.userFacingErrorMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class KeepUiState(
    val memos: List<Memo> = emptyList(),
    val selectedCalendarId: String? = null,
    val isLoading: Boolean = false,
    val isSending: Boolean = false,
    val isUpdating: Boolean = false,
    val error: String? = null,
)

data class MemoDiscussionState(
    val memoId: String? = null,
    val comments: List<MemoComment> = emptyList(),
    val reactions: List<MemoReaction> = emptyList(),
    val reactionsInProgress: Set<String> = emptySet(),
    val isLoading: Boolean = false,
    val isSending: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class KeepViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val memosRepository: MemosRepository,
    private val interactionsRepository: MemoInteractionsRepository,
    calendarDao: CalendarDao,
) : ViewModel() {

    /** Calendars observed from the local DB (populated by the calendar refresh). */
    val calendars: StateFlow<List<CalendarEntity>> = calendarDao.getAllCalendars()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _ui = MutableStateFlow(KeepUiState())
    val uiState: StateFlow<KeepUiState> = _ui
    private val _discussion = MutableStateFlow(MemoDiscussionState())
    val discussion: StateFlow<MemoDiscussionState> = _discussion

    init {
        // Auto-select the default calendar once the calendar list arrives.
        viewModelScope.launch {
            calendars.collect { list ->
                if (_ui.value.selectedCalendarId == null && list.isNotEmpty()) {
                    val initial = list.firstOrNull { it.isDefault } ?: list.first()
                    selectCalendar(initial.id)
                }
            }
        }
    }

    fun selectCalendar(calendarId: String) {
        if (_ui.value.selectedCalendarId == calendarId) return
        _ui.value = _ui.value.copy(selectedCalendarId = calendarId, memos = emptyList())
        refresh()
    }

    fun refresh() {
        val calendarId = _ui.value.selectedCalendarId ?: return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isLoading = true, error = null)
            runCatching {
                withContext(Dispatchers.IO) { memosRepository.list(calendarId) }
            }.onSuccess { memos ->
                // Only apply if the selection hasn't changed while loading.
                if (_ui.value.selectedCalendarId == calendarId) {
                    _ui.value = _ui.value.copy(
                        memos = memos.sortedByDescending { it.createdAt },
                        isLoading = false,
                    )
                }
            }.onFailure { e ->
                _ui.value = _ui.value.copy(
                    isLoading = false,
                    error = context.userFacingErrorMessage(e),
                )
            }
        }
    }

    fun addMemo(body: String, onAdded: () -> Unit = {}) {
        val calendarId = _ui.value.selectedCalendarId ?: return
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isSending = true, error = null)
            runCatching {
                withContext(Dispatchers.IO) { memosRepository.create(calendarId, trimmed) }
            }.onSuccess { memo ->
                _ui.value = _ui.value.copy(
                    memos = listOf(memo) + _ui.value.memos,
                    isSending = false,
                )
                onAdded()
            }.onFailure { e ->
                _ui.value = _ui.value.copy(
                    isSending = false,
                    error = context.userFacingErrorMessage(e),
                )
            }
        }
    }

    fun updateMemo(id: String, body: String, onComplete: (Boolean) -> Unit = {}) {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isUpdating = true, error = null)
            runCatching {
                withContext(Dispatchers.IO) { memosRepository.update(id, trimmed) }
            }.onSuccess { updated ->
                _ui.value = _ui.value.copy(
                    memos = _ui.value.memos.map { if (it.id == id) updated else it },
                    isUpdating = false,
                )
                onComplete(true)
            }.onFailure { e ->
                _ui.value = _ui.value.copy(isUpdating = false, error = context.userFacingErrorMessage(e))
                onComplete(false)
            }
        }
    }

    fun deleteMemo(id: String) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { memosRepository.delete(id) }
            }.onSuccess {
                _ui.value = _ui.value.copy(memos = _ui.value.memos.filterNot { it.id == id })
            }.onFailure { e ->
                _ui.value = _ui.value.copy(error = context.userFacingErrorMessage(e))
            }
        }
    }

    fun clearError() {
        _ui.value = _ui.value.copy(error = null)
    }

    fun loadDiscussion(memoId: String) {
        _discussion.value = MemoDiscussionState(memoId = memoId, isLoading = true)
        viewModelScope.launch {
            runCatching {
                coroutineScope {
                    val comments = async(Dispatchers.IO) {
                        interactionsRepository.listComments(memoId)
                    }
                    val reactions = async(Dispatchers.IO) {
                        interactionsRepository.listReactions(memoId)
                    }
                    comments.await() to reactions.await()
                }
            }.onSuccess { (comments, reactions) ->
                if (_discussion.value.memoId == memoId) {
                    _discussion.value = MemoDiscussionState(
                        memoId = memoId,
                        comments = comments,
                        reactions = reactions,
                    )
                }
            }.onFailure { error ->
                if (_discussion.value.memoId == memoId) {
                    _discussion.value = _discussion.value.copy(
                        isLoading = false,
                        error = context.userFacingErrorMessage(error),
                    )
                }
            }
        }
    }

    fun addComment(body: String, onAdded: () -> Unit = {}) {
        val memoId = _discussion.value.memoId ?: return
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            _discussion.value = _discussion.value.copy(isSending = true, error = null)
            runCatching {
                withContext(Dispatchers.IO) { interactionsRepository.createComment(memoId, trimmed) }
            }.onSuccess { comment ->
                if (_discussion.value.memoId == memoId) {
                    _discussion.value = _discussion.value.copy(
                        comments = listOf(comment) + _discussion.value.comments,
                        isSending = false,
                    )
                    _ui.value = _ui.value.copy(
                        memos = _ui.value.memos.map {
                            if (it.id == memoId) it.copy(commentsCount = it.commentsCount + 1) else it
                        },
                    )
                    onAdded()
                }
            }.onFailure { error ->
                if (_discussion.value.memoId == memoId) {
                    _discussion.value = _discussion.value.copy(
                        isSending = false,
                        error = context.userFacingErrorMessage(error),
                    )
                }
            }
        }
    }

    fun toggleReaction(emoji: String) {
        val discussion = _discussion.value
        val memoId = discussion.memoId ?: return
        if (emoji in discussion.reactionsInProgress) return
        val reactedByMe = discussion.reactions.firstOrNull { it.emoji == emoji }?.reactedByMe == true
        _discussion.value = discussion.copy(reactionsInProgress = discussion.reactionsInProgress + emoji)
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    interactionsRepository.toggleReaction(memoId, emoji, reactedByMe)
                }
            }.onSuccess { reactions ->
                if (_discussion.value.memoId == memoId) {
                    _discussion.value = _discussion.value.copy(
                        reactions = reactions,
                        reactionsInProgress = _discussion.value.reactionsInProgress - emoji,
                        error = null,
                    )
                }
            }.onFailure { error ->
                if (_discussion.value.memoId == memoId) {
                    _discussion.value = _discussion.value.copy(
                        reactionsInProgress = _discussion.value.reactionsInProgress - emoji,
                        error = context.userFacingErrorMessage(error),
                    )
                }
            }
        }
    }

    fun clearDiscussion() {
        _discussion.value = MemoDiscussionState()
    }
}
