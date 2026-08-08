package com.timeleaf.ui.keep

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.db.entity.CalendarEntity
import com.timeleaf.data.repository.MemosRepository
import com.timeleaf.domain.model.Memo
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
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
    val error: String? = null,
)

@HiltViewModel
class KeepViewModel @Inject constructor(
    private val memosRepository: MemosRepository,
    calendarDao: CalendarDao,
) : ViewModel() {

    /** Calendars observed from the local DB (populated by the calendar refresh). */
    val calendars: StateFlow<List<CalendarEntity>> = calendarDao.getAllCalendars()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _ui = MutableStateFlow(KeepUiState())
    val uiState: StateFlow<KeepUiState> = _ui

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
                    error = e.message ?: "Failed to load memos",
                )
            }
        }
    }

    fun addMemo(body: String) {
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
            }.onFailure { e ->
                _ui.value = _ui.value.copy(
                    isSending = false,
                    error = e.message ?: "Failed to add memo",
                )
            }
        }
    }

    fun updateMemo(id: String, body: String) {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { memosRepository.update(id, trimmed) }
            }.onSuccess { updated ->
                _ui.value = _ui.value.copy(
                    memos = _ui.value.memos.map { if (it.id == id) updated else it },
                )
            }.onFailure { e ->
                _ui.value = _ui.value.copy(error = e.message ?: "Failed to update memo")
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
                _ui.value = _ui.value.copy(error = e.message ?: "Failed to delete memo")
            }
        }
    }

    fun clearError() {
        _ui.value = _ui.value.copy(error = null)
    }
}
