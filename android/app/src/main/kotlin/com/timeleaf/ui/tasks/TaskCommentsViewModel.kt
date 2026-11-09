package com.timeleaf.ui.tasks

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.TaskCommentDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.ui.util.userFacingErrorMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

private const val TAG = "TaskCommentsViewModel"

data class CommentsUiState(
    val comments: List<TaskCommentDto> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null,
    val currentUserId: String? = null,
)

@HiltViewModel
class TaskCommentsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: TimeLeafApi,
) : ViewModel() {

    private val _state = MutableStateFlow(CommentsUiState())
    val state: StateFlow<CommentsUiState> = _state

    init {
        _state.value = _state.value.copy(currentUserId = SessionStore.userId(context))
    }

    fun loadComments(taskId: String) {
        viewModelScope.launch {
            _state.value = _state.value.copy(isLoading = true, error = null)
            runCatching {
                withContext(Dispatchers.IO) { api.getTaskComments(taskId) }
            }.onSuccess { response ->
                _state.value = _state.value.copy(
                    comments = response.data?.comments.orEmpty(),
                    isLoading = false,
                )
            }.onFailure { e ->
                Log.e(TAG, "loadComments failed", e)
                _state.value = _state.value.copy(
                    error = context.userFacingErrorMessage(e),
                    isLoading = false,
                )
            }
        }
    }

    fun postComment(taskId: String, body: String, onSuccess: () -> Unit = {}) {
        if (body.isBlank()) return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    api.createTaskComment(taskId, mapOf("body" to body))
                }
            }.onSuccess { response ->
                if (response.data != null) {
                    _state.value = _state.value.copy(
                        comments = _state.value.comments + response.data,
                    )
                    onSuccess()
                }
            }.onFailure { e ->
                Log.e(TAG, "postComment failed", e)
                _state.value = _state.value.copy(error = context.userFacingErrorMessage(e))
            }
        }
    }

    fun editComment(taskId: String, commentId: String, body: String) {
        if (body.isBlank()) return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    api.updateTaskComment(taskId, commentId, mapOf("body" to body))
                }
            }.onSuccess { response ->
                if (response.data != null) {
                    _state.value = _state.value.copy(
                        comments = _state.value.comments.map {
                            if (it.id == commentId) response.data else it
                        },
                    )
                }
            }.onFailure { e ->
                Log.e(TAG, "editComment failed", e)
                _state.value = _state.value.copy(error = context.userFacingErrorMessage(e))
            }
        }
    }

    fun deleteComment(taskId: String, commentId: String) {
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    api.deleteTaskComment(taskId, commentId)
                }
            }.onSuccess {
                _state.value = _state.value.copy(
                    comments = _state.value.comments.filter { it.id != commentId },
                )
            }.onFailure { e ->
                Log.e(TAG, "deleteComment failed", e)
                _state.value = _state.value.copy(error = context.userFacingErrorMessage(e))
            }
        }
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }
}
