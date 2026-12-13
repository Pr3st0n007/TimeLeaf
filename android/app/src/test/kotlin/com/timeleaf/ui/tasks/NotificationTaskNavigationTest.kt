package com.timeleaf.ui.tasks

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.repository.CachedOptions
import com.timeleaf.data.repository.CalendarOptionsRepository
import com.timeleaf.data.repository.SubtaskRepository
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import com.timeleaf.ui.Screen
import com.timeleaf.ui.screenType
import com.timeleaf.ui.UiEntryPoint
import com.timeleaf.ui.finishNotificationTaskNavigation
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.shared.UnsavedChangesGuard
import com.timeleaf.ui.shared.UnsavedChangesGuardDialog
import com.timeleaf.ui.theme.TimeLeafTheme
import com.timeleaf.ui.uiDeps
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotificationTaskNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navigation: NavHostController
    private val deps = mockk<UiEntryPoint>()
    private val calendarOptions = mockk<CalendarOptionsRepository>()
    private val subtasks = mockk<SubtaskRepository>(relaxed = true)

    private val task = Task(
        id = "task-1",
        calendarId = "calendar-1",
        createdBy = "owner-1",
        assignedTo = null,
        title = "Notification task",
        description = null,
        priority = TaskPriority.MEDIUM,
        dueDate = null,
        status = TaskStatus.OPEN,
        version = 1,
    )

    @Before
    fun setUp() {
        mockkStatic("com.timeleaf.ui.UiEntryPointKt")
        mockkObject(SessionStore)
        every { any<Context>().uiDeps() } returns deps
        every { SessionStore.userId(any()) } returns task.createdBy
        every { SessionStore.defaultEventCalendarId(any()) } returns task.calendarId
        every { SessionStore.defaultTaskCalendarId(any()) } returns task.calendarId
        every { deps.calendarOptionsRepository() } returns calendarOptions
        every { deps.subtaskRepository() } returns subtasks
        every { deps.api() } returns mockk {
            coEvery { getMe() } returns ApiResponse(null, null)
        }
        val calendar = CalendarDto(
            id = task.calendarId,
            ownerId = task.createdBy,
            name = "Calendar",
            color = "#227766",
            description = null,
            isDefault = true,
            createdAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-01-01T00:00:00Z",
        )
        coEvery { calendarOptions.calendars() } returns CachedOptions(listOf(calendar), false)
        coEvery { calendarOptions.invitees(task.calendarId) } returns CachedOptions(emptyList(), false)
        coEvery { subtasks.fetchAndSync(task.id) } returns Unit
        every { subtasks.getSubtasks(task.id) } returns flowOf(emptyList())
    }

    @After
    fun tearDown() {
        unmockkObject(SessionStore)
        unmockkStatic("com.timeleaf.ui.UiEntryPointKt")
    }

    private fun showEditor(fromNotification: Boolean) {
        val comments = mockk<TaskCommentsViewModel>(relaxed = true)
        every { comments.state } returns MutableStateFlow(CommentsUiState())
        compose.setContent {
            TimeLeafTheme(darkTheme = false) {
                val guard = remember { UnsavedChangesGuard() }
                CompositionLocalProvider(LocalUnsavedChangesGuard provides guard) {
                    val controller = rememberNavController()
                    navigation = controller
                    NavHost(controller, startDestination = Screen.Calendar) {
                        composable<Screen.Calendar> { Text("Calendar root") }
                        composable<Screen.Notifications> {
                            TextButton(onClick = { controller.navigate(Screen.Task(task.id)) }) {
                                Text("Open notification task")
                            }
                        }
                        composable<Screen.Task> {
                            var visible by remember { mutableStateOf(true) }
                            val finish = {
                                finishTaskEditor(
                                    closeEditor = { visible = false },
                                    onNotificationTaskFinished = if (fromNotification) {
                                        { finishNotificationTaskNavigation(controller) }
                                    } else {
                                        null
                                    },
                                )
                            }
                            Text("Task board")
                            if (visible) {
                                TaskEditorDialog(
                                    existingTask = task,
                                    onDismiss = finish,
                                    onSave = { _, _, _, _, _, _, _, _, _, _ -> finish() },
                                    onDelete = { finish() },
                                    commentsViewModelOverride = comments,
                                )
                            }
                        }
                    }
                    UnsavedChangesGuardDialog(guard)
                }
            }
        }
        compose.runOnIdle {
            if (fromNotification) {
                navigation.navigate(Screen.Notifications)
            } else {
                navigation.navigate(Screen.Task(task.id))
            }
        }
        if (fromNotification) {
            compose.onNodeWithText("Open notification task").performClick()
        }
        compose.onNodeWithText(task.title).assertIsDisplayed()
        compose.waitUntil {
            runCatching { compose.onNodeWithText("Save").assertIsEnabled() }.isSuccess
        }
    }

    @Test
    fun systemAndAppBackReturnNotificationTaskDirectlyToInbox() {
        showEditor(fromNotification = true)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertAtInbox()

        compose.onNodeWithText("Open notification task").performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertAtInbox()
    }

    @Test
    fun cancelledUnsavedChangesKeepNotificationTaskOpen() {
        showEditor(fromNotification = true)
        compose.onNodeWithText(task.title).performTextReplacement("Changed notification task")
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Continue editing").performClick()

        compose.onNodeWithText("Changed notification task").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(Screen.Task::class, navigation.currentDestination?.screenType())
        }

        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Discard changes").performClick()
        assertAtInbox()
    }

    @Test
    fun saveAndConfirmedDeleteReturnNotificationTaskDirectlyToInbox() {
        showEditor(fromNotification = true)
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        assertAtInbox()

        compose.onNodeWithText("Open notification task").performClick()
        compose.onNodeWithText("Delete task").performClick()
        compose.onNodeWithText("Delete").performClick()
        assertAtInbox()
    }

    @Test
    fun regularTaskEditorStillClosesToTaskBoard() {
        showEditor(fromNotification = false)
        compose.onNodeWithText("Cancel").performClick()

        compose.onNodeWithText("Task board").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(Screen.Task::class, navigation.currentDestination?.screenType())
        }
    }

    private fun assertAtInbox() {
        compose.onNodeWithText("Open notification task").assertIsDisplayed()
        compose.onNodeWithText("Task board").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(Screen.Notifications::class, navigation.currentDestination?.screenType())
        }
    }
}
