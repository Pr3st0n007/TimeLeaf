package com.timeleaf.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.timeleaf.R
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.network.PendingInviteDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.repository.InvitesListResult
import com.timeleaf.data.repository.InvitesRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** TimeTree-inspired dark palette used across the settings screens. */
internal val TimeTreeBg = Color(0xFF1A1A1A)
internal val TimeTreeSurface = Color(0xFF2A2A2A)
internal val TimeTreeGreen = Color(0xFF2E6F40)
internal val TimeTreeOrange = Color(0xFFE67E22)
internal val TimeTreeOnSurface = Color(0xFFEAEAEA)
internal val TimeTreeOnSurfaceVariant = Color(0xFF9E9E9E)

data class CalendarsUiState(
    val calendars: List<CalendarDto> = emptyList(),
    val pendingInvites: List<PendingInviteDto> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
)

@HiltViewModel
class CalendarsViewModel @Inject constructor(
    private val api: TimeLeafApi,
    private val invitesRepository: InvitesRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(CalendarsUiState())
    val state: StateFlow<CalendarsUiState> = _state.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val calsResp = api.getCalendars()
                val cals = calsResp.data ?: emptyList()
                val invitesResult = invitesRepository.listPending()
                val invites = (invitesResult as? InvitesListResult.Success)?.invites ?: emptyList()
                _state.value = CalendarsUiState(
                    calendars = cals,
                    pendingInvites = invites,
                    loading = false,
                    error = calsResp.error?.message,
                )
            } catch (t: Throwable) {
                _state.update { it.copy(loading = false, error = t.message) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarsScreen(navController: NavController) {
    val vm: CalendarsViewModel = hiltViewModel()
    val state by vm.state.collectAsState()
    var showInvites by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = TimeTreeBg,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.calendars_title), color = TimeTreeOnSurface) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = TimeTreeBg,
                    titleContentColor = TimeTreeOnSurface,
                ),
                actions = {
                    if (state.pendingInvites.isNotEmpty()) {
                        BadgedBox(
                            badge = {
                                Badge(containerColor = TimeTreeOrange) {
                                    Text(state.pendingInvites.size.toString())
                                }
                            },
                            modifier = Modifier.padding(end = 12.dp),
                        ) {
                            IconButton(onClick = { showInvites = true }) {
                                Icon(
                                    Icons.Default.Email,
                                    contentDescription = stringResource(R.string.calendars_pending_invites),
                                    tint = TimeTreeOnSurface,
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                state.loading -> CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = TimeTreeGreen,
                )
                state.calendars.isEmpty() -> Text(
                    stringResource(R.string.calendars_empty),
                    color = TimeTreeOnSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center),
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 8.dp),
                ) {
                    items(state.calendars, key = { it.id }) { cal ->
                        val hasPending = state.pendingInvites.any { it.calendar_id == cal.id }
                        CalendarRow(
                            calendar = cal,
                            hasPendingInvite = hasPending,
                            onClick = { navController.navigate("calendar_detail/${cal.id}") },
                        )
                        HorizontalDivider(color = TimeTreeSurface)
                    }
                }
            }

            if (showInvites) {
                ModalBottomSheet(
                    onDismissRequest = { showInvites = false },
                    containerColor = TimeTreeSurface,
                ) {
                    InvitesScreen(
                        onDone = {
                            showInvites = false
                            vm.refresh()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun CalendarRow(
    calendar: CalendarDto,
    hasPendingInvite: Boolean,
    onClick: () -> Unit,
) {
    val color = runCatching { Color(android.graphics.Color.parseColor(calendar.color)) }
        .getOrDefault(TimeTreeGreen)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(TimeTreeBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                calendar.name,
                color = TimeTreeOnSurface,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
            )
            calendar.description?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = TimeTreeOnSurfaceVariant, fontSize = 13.sp)
            }
        }
        if (hasPendingInvite) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(TimeTreeOrange),
            )
            Spacer(Modifier.width(6.dp))
        }
        Text("›", color = TimeTreeGreen, fontSize = 22.sp)
    }
}
