package com.timeleaf.ui.notifications

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.timeleaf.data.repository.Notification
import com.timeleaf.data.repository.NotificationRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import java.time.Instant

data class NotificationsUiState(
    val items: List<Notification> = emptyList(),
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val actionPending: Boolean = false,
)

@HiltViewModel
class NotificationsViewModel @Inject constructor(
    private val repository: NotificationRepository,
) : ViewModel() {

    val items: StateFlow<List<Notification>> = repository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val unreadCount: StateFlow<Int> = repository.observeUnreadCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val _ui = MutableStateFlow(NotificationsUiState())
    val uiState: StateFlow<NotificationsUiState> = _ui

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isRefreshing = true, errorMessage = null)
            runCatching { repository.sync() }
                .onFailure { _ui.value = _ui.value.copy(errorMessage = it.message) }
            _ui.value = _ui.value.copy(isRefreshing = false)
        }
    }

    fun markRead(id: String) {
        viewModelScope.launch { repository.markRead(id) }
    }

    fun markAllRead() {
        viewModelScope.launch { repository.markAllRead() }
    }

    fun reminderAction(id: String, minutes: Long? = null) {
        if (_ui.value.actionPending) return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(actionPending = true, errorMessage = null)
            runCatching {
                if (minutes == null) repository.confirm(id)
                else repository.snooze(id, Instant.now().plusSeconds(minutes * 60))
            }.onFailure { _ui.value = _ui.value.copy(errorMessage = it.message ?: "Request failed") }
            _ui.value = _ui.value.copy(actionPending = false)
        }
    }
}
