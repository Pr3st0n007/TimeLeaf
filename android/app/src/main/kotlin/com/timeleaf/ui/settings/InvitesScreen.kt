package com.timeleaf.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timeleaf.R
import com.timeleaf.data.network.PendingInviteDto
import com.timeleaf.data.repository.InviteRespondResult
import com.timeleaf.data.repository.InvitesListResult
import com.timeleaf.data.repository.InvitesRepository
import com.timeleaf.ui.util.apiErrorMessageResource
import com.timeleaf.ui.shared.parseCalendarColorOrNull
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.launch

/**
 * TimeTree-style pending-invites list, rendered in a bottom sheet from
 * [CalendarsScreen]. Loads invites on first composition and after every
 * accept/decline. When the list becomes empty it calls [onDone] so the host
 * can dismiss the sheet.
 */
@Composable
fun InvitesScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val resources = LocalResources.current
    val repository = remember {
        EntryPointAccessors.fromApplication(
            ctx.applicationContext,
            InvitesEntryPoint::class.java,
        ).invitesRepository()
    }
    val scope = rememberCoroutineScope()
    var invites by remember { mutableStateOf<List<PendingInviteDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun reload() {
        loading = true
        when (val r = repository.listPending()) {
            is InvitesListResult.Success -> {
                invites = r.invites
                error = null
            }
                is InvitesListResult.Failure -> error = resources.getString(apiErrorMessageResource(r.code))
        }
        loading = false
    }

    LaunchedEffect(Unit) { reload() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(20.dp),
    ) {
        Text(
            stringResource(R.string.invites_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(12.dp))
        when {
            loading -> CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            invites.isEmpty() -> Text(
                error ?: stringResource(R.string.invites_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> LazyColumn(modifier = Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(invites, key = { it.id }) { invite ->
                    InviteCard(
                        invite = invite,
                        onAccept = {
                            scope.launch {
                                val r = repository.respond(invite.calendar_id, invite.id, accept = true)
                                if (r is InviteRespondResult.Failure) error = resources.getString(apiErrorMessageResource(r.code))
                                reload()
                                if (invites.isEmpty()) onDone()
                            }
                        },
                        onDecline = {
                            scope.launch {
                                val r = repository.respond(invite.calendar_id, invite.id, accept = false)
                                if (r is InviteRespondResult.Failure) error = resources.getString(apiErrorMessageResource(r.code))
                                reload()
                                if (invites.isEmpty()) onDone()
                            }
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = onDone) {
            Text(stringResource(R.string.common_back), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        error?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        }
    }
}

@Composable
private fun InviteCard(
    invite: PendingInviteDto,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
) {
    val color = parseCalendarColorOrNull(invite.calendar_color) ?: MaterialTheme.colorScheme.primary
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(color),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    invite.calendar_name,
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onAccept,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.invites_accept)) }
                OutlinedButton(
                    onClick = onDecline,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                ) { Text(stringResource(R.string.invites_decline)) }
            }
        }
    }
}

/** Hilt entry point that lets non-ViewModel composables get singletons. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface InvitesEntryPoint {
    fun invitesRepository(): InvitesRepository
}
