package com.timeleaf.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.ui.uiDeps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val PRESET_COLORS = listOf(
    "#2E6F40", "#3B82F6", "#EF4444", "#F59E0B",
    "#8B5CF6", "#EC4899", "#14B8A6", "#6B7280",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarsScreen(navController: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var calendars by remember { mutableStateOf<List<CalendarDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var showCreate by remember { mutableStateOf(false) }

    suspend fun reload() {
        try {
            val resp = withContext(Dispatchers.IO) { context.uiDeps().api().getCalendars() }
            calendars = resp.data.orEmpty()
            error = resp.error?.message
        } catch (e: Exception) {
            error = e.message ?: "Failed to load calendars"
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { reload() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Calendars") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreate = true }) {
                Icon(Icons.Default.Add, contentDescription = "New calendar")
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp)) }
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(calendars) { cal ->
                    ListItem(
                        headlineContent = { Text(cal.name) },
                        supportingContent = {
                            if (cal.is_default) Text("Default", style = MaterialTheme.typography.labelSmall)
                        },
                        leadingContent = {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(parseColor(cal.color))
                            )
                        },
                    )
                    HorizontalDivider()
                }
                if (!loading && calendars.isEmpty() && error == null) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                            Text("No calendars yet. Tap + to create one.")
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        var name by remember { mutableStateOf("") }
        var color by remember { mutableStateOf(PRESET_COLORS[0]) }
        var saving by remember { mutableStateOf(false) }
        var createError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { if (!saving) showCreate = false },
            title = { Text("New calendar") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("Color", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PRESET_COLORS.forEach { hex ->
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(parseColor(hex))
                                    .then(
                                        if (hex == color) Modifier.padding(2.dp) else Modifier
                                    ),
                            ) {
                                Surface(
                                    onClick = { color = hex },
                                    color = Color.Transparent,
                                    modifier = Modifier.fillMaxSize(),
                                ) {}
                            }
                        }
                    }
                    createError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !saving && name.isNotBlank(),
                    onClick = {
                        saving = true
                        createError = null
                        scope.launch {
                            try {
                                val resp = withContext(Dispatchers.IO) {
                                    context.uiDeps().api().createCalendar(
                                        mapOf("name" to name.trim(), "color" to color)
                                    )
                                }
                                if (resp.data != null) {
                                    showCreate = false
                                    reload()
                                } else {
                                    createError = resp.error?.message ?: "Failed to create"
                                }
                            } catch (e: Exception) {
                                createError = e.message ?: "Failed to create"
                            } finally {
                                saving = false
                            }
                        }
                    },
                ) { Text(if (saving) "Saving…" else "Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreate = false }, enabled = !saving) { Text("Cancel") }
            },
        )
    }
}

private fun parseColor(hex: String): Color = runCatching {
    val cleaned = hex.removePrefix("#")
    val value = cleaned.toLong(16)
    val argb = if (cleaned.length == 6) 0xFF000000 or value else value
    Color(argb.toInt())
}.getOrDefault(Color(0xFF2E6F40))
