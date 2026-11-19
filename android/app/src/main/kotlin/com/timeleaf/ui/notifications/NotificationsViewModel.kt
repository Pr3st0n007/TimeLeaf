package com.timeleaf.ui.notifications

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.timeleaf.ui.util.userFacingErrorResource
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
    val errorResource: Int? = null,
    val actionPending: Boolean = false,
    val pendingReadCount: Int = 0,
    val readSyncError: Boolean = false,
    val retryingReadSync: Boolean = false,
)

@HiltViewModel
class NotificationsViewModel @Inject constructor(
    private val repository: NotificationRepository,
) : ViewModel() {

    val items: StateFlow<List<Notification>> = repository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _ui = MutableStateFlow(NotificationsUiState())
    val uiState: StateFlow<NotificationsUiState> = _ui

    init {
        viewModelScope.launch {
            repository.observePendingReadCount().collect { count ->
                _ui.value = _ui.value.copy(pendingReadCount = count, readSyncError = count > 0)
            }
        }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _ui.value = _ui.value.copy(isRefreshing = true, errorResource = null)
            runCatching { repository.sync() }
                .onFailure { _ui.value = _ui.value.copy(errorResource = userFacingErrorResource(it)) }
            _ui.value = _ui.value.copy(
                isRefreshing = false,
                readSyncError = repository.hasPendingReads(),
            )
        }
    }

    fun markRead(id: String) {
        viewModelScope.launch {
            val synced = repository.markRead(id)
            _ui.value = _ui.value.copy(readSyncError = !synced && repository.hasPendingReads())
        }
    }

    fun retryPendingReads() {
        if (_ui.value.retryingReadSync) return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(retryingReadSync = true)
            repository.flushPendingReads()
            val pending = repository.hasPendingReads()
            _ui.value = _ui.value.copy(retryingReadSync = false, readSyncError = pending)
        }
    }

    fun markAllRead() {
        viewModelScope.launch { repository.markAllRead() }
    }

    fun reminderAction(id: String, minutes: Long? = null) {
        if (_ui.value.actionPending) return
        viewModelScope.launch {
            _ui.value = _ui.value.copy(actionPending = true, errorResource = null)
            runCatching {
                if (minutes == null) repository.confirm(id)
                else repository.snooze(id, Instant.now().plusSeconds(minutes * 60))
            }.onFailure { _ui.value = _ui.value.copy(errorResource = userFacingErrorResource(it)) }
            _ui.value = _ui.value.copy(actionPending = false)
        }
    }
}
