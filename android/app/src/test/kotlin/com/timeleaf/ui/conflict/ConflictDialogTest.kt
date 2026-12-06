package com.timeleaf.ui.conflict

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.timeleaf.R
import com.timeleaf.data.preferences.UserFormatPrefs
import com.timeleaf.ui.settings.LocalUserPreferences
import com.timeleaf.ui.theme.TimeLeafTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS")
class ConflictDialogTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun serverChoiceInvokesServerResolution() {
        var choice = ""
        compose.setContent {
            TimeLeafTheme {
                ConflictDialog(
                    entityType = ConflictEntityType.EVENT,
                    yourChanges = mapOf("title" to "Local"),
                    serverState = mapOf("title" to "Remote"),
                    onAcceptServer = { choice = "server" },
                    onKeepYours = { choice = "local" },
                    onDismiss = { choice = "later" },
                )
            }
        }
        compose.onNodeWithText(compose.activity.getString(R.string.conflict_accept_server)).performClick()
        compose.runOnIdle { assertEquals("server", choice) }
    }

    @Test
    fun localChoiceIsDisabledWhenServerSnapshotIsUnavailable() {
        compose.setContent {
            TimeLeafTheme {
                ConflictDialog(
                    entityType = ConflictEntityType.TASK,
                    yourChanges = emptyMap(),
                    serverState = emptyMap(),
                    onAcceptServer = {},
                    onKeepYours = {},
                    onDismiss = {},
                    canKeepYours = false,
                )
            }
        }
        compose.onNodeWithText(compose.activity.getString(R.string.conflict_keep_mine))
            .assertIsNotEnabled()
    }

    @Test
    fun eventConflictShowsOnlyDifferingHumanReadableFields() {
        compose.setContent {
            TimeLeafTheme {
                ConflictDialog(
                    entityType = ConflictEntityType.EVENT,
                    yourChanges = mapOf(
                        "id" to "550e8400-e29b-41d4-a716-446655440000",
                        "title" to "Local title",
                        "description" to "Same description",
                        "calendar_id" to "calendar-local-id",
                        "start_at" to "2026-06-01T10:00:00Z",
                        "scope" to "this",
                        "occurrence_start" to null,
                    ),
                    serverState = mapOf(
                        "id" to "550e8400-e29b-41d4-a716-446655440000",
                        "title" to "Server title",
                        "description" to "Same description",
                        "calendar_id" to "calendar-server-id",
                        "start_at" to "2026-06-01T10:00:00Z",
                    ),
                    calendarNames = mapOf(
                        "calendar-local-id" to "Family",
                        "calendar-server-id" to "Work",
                    ),
                    onAcceptServer = {},
                    onKeepYours = {},
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithText("Local title", substring = true).assertExists()
        compose.onNodeWithText("Server title", substring = true).assertExists()
        compose.onNodeWithText("Your changes: Family").assertExists()
        compose.onNodeWithText("Server state: Work").assertExists()
        compose.onNodeWithText(compose.activity.getString(R.string.event_start)).assertDoesNotExist()
        compose.onNodeWithText("Same description", substring = true).assertDoesNotExist()
        compose.onNodeWithText("550e8400-e29b-41d4-a716-446655440000", substring = true).assertDoesNotExist()
        compose.onNodeWithText("calendar-local-id", substring = true).assertDoesNotExist()
        compose.onNodeWithText("2026-06-01T10:00:00Z", substring = true).assertDoesNotExist()
        compose.onNodeWithText("scope", substring = true).assertDoesNotExist()
    }

    @Test
    fun taskConflictShowsLocalizedPriorityAndHumanReadableDueDate() {
        compose.setContent {
            TimeLeafTheme {
                ConflictDialog(
                    entityType = ConflictEntityType.TASK,
                    yourChanges = mapOf(
                        "title" to "Plan release",
                        "due_date" to "2026-06-01",
                        "priority" to "urgent",
                        "assigned_to" to "person-uuid",
                    ),
                    serverState = mapOf(
                        "title" to "Plan release",
                        "due_date" to "2026-06-02",
                        "priority" to "low",
                    ),
                    onAcceptServer = {},
                    onKeepYours = {},
                    onDismiss = {},
                )
            }
        }

        compose.onNodeWithText("Your changes: Urgent").assertExists()
        compose.onNodeWithText("Server state: Low").assertExists()
        compose.onNodeWithText("Your changes: Jun 1, 2026").assertExists()
        compose.onNodeWithText("Server state: Jun 2, 2026").assertExists()
        compose.onNodeWithText("2026-06-01", substring = true).assertDoesNotExist()
        compose.onNodeWithText("person-uuid", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Plan release", substring = true).assertDoesNotExist()
    }

    @Test
    fun eventDeletionConflictExplainsLocalDeletion() {
        compose.setContent {
            TimeLeafTheme {
                ConflictDialog(
                    entityType = ConflictEntityType.EVENT,
                    yourChanges = mapOf("delete" to true, "title" to "Planning"),
                    serverState = mapOf("deleted" to false, "title" to "Planning updated"),
                    onAcceptServer = {},
                    onKeepYours = {},
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithText(compose.activity.getString(R.string.conflict_event_deleted_locally)).assertExists()
        compose.onNodeWithText("delete: true", substring = true).assertDoesNotExist()
    }

    @Test
    fun eventDeletionConflictExplainsServerDeletion() {
        compose.setContent {
            TimeLeafTheme {
                ConflictDialog(
                    entityType = ConflictEntityType.EVENT,
                    yourChanges = mapOf("deleted" to false, "title" to "Local edit"),
                    serverState = mapOf("deleted" to true, "title" to "Old title"),
                    onAcceptServer = {},
                    onKeepYours = {},
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithText(compose.activity.getString(R.string.conflict_event_deleted)).assertExists()
    }

    @Test
    fun taskDeletionConflictExplainsLocalDeletion() {
        compose.setContent {
            TimeLeafTheme {
                ConflictDialog(
                    entityType = ConflictEntityType.TASK,
                    yourChanges = mapOf("delete" to true, "title" to "Planning"),
                    serverState = mapOf("deleted" to false, "title" to "Planning updated"),
                    onAcceptServer = {},
                    onKeepYours = {},
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithText(compose.activity.getString(R.string.conflict_task_deleted_locally)).assertExists()
    }

    @Test
    fun taskDeletionConflictExplainsServerDeletion() {
        compose.setContent {
            TimeLeafTheme {
                ConflictDialog(
                    entityType = ConflictEntityType.TASK,
                    yourChanges = mapOf("deleted" to false, "title" to "Local edit"),
                    serverState = mapOf("deleted" to true, "title" to "Old title"),
                    onAcceptServer = {},
                    onKeepYours = {},
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithText(compose.activity.getString(R.string.conflict_task_deleted)).assertExists()
        compose.onNodeWithText("true", substring = true).assertDoesNotExist()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "de-rDE")
class GermanConflictDialogTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun eventFieldsAndDatesUseGermanResources() {
        compose.setContent {
            CompositionLocalProvider(
                LocalUserPreferences provides UserFormatPrefs.DEFAULT.copy(
                    dateFormat = "eu_dot",
                    timeFormat = "h24",
                ),
            ) {
                TimeLeafTheme {
                    ConflictDialog(
                        entityType = ConflictEntityType.EVENT,
                        yourChanges = mapOf(
                            "title" to "Lokal",
                            "start_at" to "2026-06-01T10:00:00Z",
                        ),
                        serverState = mapOf(
                            "title" to "Server",
                            "start_at" to "2026-06-02T11:30:00Z",
                        ),
                        onAcceptServer = {},
                        onKeepYours = {},
                        onDismiss = {},
                    )
                }
            }
        }
        compose.onNodeWithText(compose.activity.getString(R.string.event_title)).assertExists()
        compose.onNodeWithText(compose.activity.getString(R.string.event_start)).assertExists()
        compose.onNodeWithText("Deine Änderungen: Lokal").assertExists()
        compose.onNodeWithText("Serverstand: Server").assertExists()
        compose.onNodeWithText("Deine Änderungen: 01.06.2026, 10:00").assertExists()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "es-rES")
class SpanishConflictDialogTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun taskDeletionExplanationUsesSpanishResources() {
        compose.setContent {
            TimeLeafTheme {
                ConflictDialog(
                    entityType = ConflictEntityType.TASK,
                    yourChanges = mapOf("delete" to true, "title" to "Local"),
                    serverState = mapOf("deleted" to false, "title" to "Servidor"),
                    onAcceptServer = {},
                    onKeepYours = {},
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithText(compose.activity.getString(R.string.conflict_task_deleted_locally)).assertExists()
    }

    @Test
    fun taskPriorityUsesSpanishResources() {
        compose.setContent {
            TimeLeafTheme {
                ConflictDialog(
                    entityType = ConflictEntityType.TASK,
                    yourChanges = mapOf("priority" to "urgent"),
                    serverState = mapOf("priority" to "low"),
                    onAcceptServer = {},
                    onKeepYours = {},
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithText("Tus cambios: Urgente").assertExists()
        compose.onNodeWithText("Estado del servidor: Baja").assertExists()
    }
}
