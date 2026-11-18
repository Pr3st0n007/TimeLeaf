package com.timeleaf.ui.tasks

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import com.timeleaf.ui.theme.TimeLeafTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w320dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TaskFilterUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var applied = TaskFilters(query = "   ")

    private fun content() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.6f)) {
                TimeLeafTheme {
                    var filters by remember { mutableStateOf(applied) }
                    TaskFilterRows(
                        filter = filters.statuses,
                        dueDateFilter = filters.dueDate,
                        onStatusToggle = {
                            filters = filters.copy(statuses = if (it in filters.statuses) filters.statuses - it else filters.statuses + it)
                            applied = filters
                        },
                        onDueDateFilterChange = { filters = filters.copy(dueDate = it); applied = filters },
                        customRange = filters.customRange,
                        onCustomRangeApply = {
                            filters = filters.copy(dueDate = TaskDueDateFilter.CUSTOM, customRange = it)
                            applied = filters
                        },
                        priorityFilter = filters.priorities,
                        calendars = listOf(
                            TaskCalendarOption("a", "Family", "#112233"),
                            TaskCalendarOption("b", "Work", "#445566"),
                        ),
                        calendarFilter = filters.calendarIds,
                        onCalendarFilterChange = { filters = filters.copy(calendarIds = it); applied = filters },
                        hasActiveFilters = filters != TaskFilters(),
                        onClearFilters = { filters = TaskFilters(); applied = filters },
                        query = filters.query,
                        onApplyFilters = { filters = it; applied = it },
                    )
                }
            }
        }
    }

    @Test
    fun `compact controls remain on one scrollable row at large font and quick choices apply`() {
        content()
        val status = compose.onNodeWithText("Status: To Do")
        status.assertIsDisplayed()
        val top = status.fetchSemanticsNode().boundsInRoot.top
        compose.onNodeWithText("Calendar: All calendars").performScrollTo().assertIsDisplayed()
        assertEquals(top, compose.onNodeWithText("Calendar: All calendars").fetchSemanticsNode().boundsInRoot.top, 1f)
        compose.onNodeWithText("Due: All due dates").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Advanced filters").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Clear filters").performScrollTo().assertIsDisplayed()

        compose.onNodeWithText("Status: To Do").performScrollTo().performClick()
        compose.onNodeWithText("In Progress").performClick()
        compose.onNodeWithText("To Do").performClick()
        assertEquals(setOf(TaskStatus.IN_PROGRESS), applied.statuses)
        compose.onNodeWithText("In Progress").performClick()
        assertEquals(emptySet<TaskStatus>(), applied.statuses)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Calendar: All calendars").performScrollTo().performClick()
        compose.onNodeWithText("Family").performClick()
        assertEquals(setOf("a"), applied.calendarIds)
        compose.onNodeWithText("Calendar: Family").assertIsDisplayed()
        compose.onNodeWithText("Work").performClick()
        assertEquals(setOf("a", "b"), applied.calendarIds)
        compose.onNodeWithText("Calendar: 2 calendars").assertIsDisplayed()
        compose.onNodeWithText("All calendars").performClick()
        assertEquals(emptySet<String>(), applied.calendarIds)
        compose.onNodeWithText("Family").assertIsDisplayed()
        compose.onNodeWithText("Family").performClick()
        compose.onNodeWithText("Work").performClick()
        compose.onNodeWithText("Family").performClick()
        assertEquals(setOf("b"), applied.calendarIds)
        compose.onNodeWithText("Work").performClick()
        assertEquals(emptySet<String>(), applied.calendarIds)
        compose.onNodeWithText("Calendar: All calendars").assertIsDisplayed()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Due: All due dates").performScrollTo().performClick()
        compose.onNodeWithText("Next 7 days").performClick()
        assertEquals(TaskDueDateFilter.NEXT_7_DAYS, applied.dueDate)
        compose.onNodeWithText("Clear filters").performScrollTo().performClick()
        assertEquals(TaskFilters(), applied)
    }

    @Test
    fun `advanced edits and reset are drafts until apply`() {
        applied = TaskFilters(query = "   ", priorities = setOf(TaskPriority.HIGH))
        content()
        compose.onNodeWithText("Advanced filters · priority: 1").performScrollTo().performClick()
        compose.onNode(hasText("Clear filters") and hasAnyAncestor(isDialog())).performScrollTo().performClick()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(TaskFilters(query = "   ", priorities = setOf(TaskPriority.HIGH)), applied)

        compose.onNodeWithText("Advanced filters · priority: 1").performClick()
        compose.onNode(hasText("Clear filters") and hasAnyAncestor(isDialog())).performScrollTo().performClick()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(TaskFilters(query = "   ", priorities = setOf(TaskPriority.HIGH)), applied)

        compose.onNodeWithText("Advanced filters · priority: 1").performClick()
        compose.onNode(hasText("Clear filters") and hasAnyAncestor(isDialog())).performScrollTo().performClick()
        compose.onNodeWithText("Apply").performClick()
        assertEquals(TaskFilters(), applied)

        compose.onNodeWithText("Advanced filters").performClick()
        compose.onNodeWithText("Done").performScrollTo().performClick()
        compose.onNodeWithText("High").performScrollTo().performClick()
        compose.onNodeWithText("Urgent").performScrollTo().performClick()
        compose.onNodeWithText("High").assertIsSelected()
        compose.onNodeWithText("Apply").performClick()
        assertEquals(setOf(TaskStatus.OPEN, TaskStatus.DONE), applied.statuses)
        assertEquals(setOf(TaskPriority.HIGH, TaskPriority.URGENT), applied.priorities)
        compose.onNodeWithText("Advanced filters · priority: 2").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `advanced calendar selections remain a draft and show a count after apply`() {
        applied = TaskFilters()
        content()

        compose.onNodeWithText("Advanced filters").performScrollTo().performClick()
        compose.onNodeWithText("Family").performScrollTo().performClick()
        compose.onNodeWithText("Work").performScrollTo().performClick()
        compose.onNodeWithText("Family").assertIsSelected()
        compose.onNodeWithText("Work").assertIsSelected()
        assertEquals(emptySet<String>(), applied.calendarIds)

        compose.onNodeWithText("Apply").performClick()
        assertEquals(setOf("a", "b"), applied.calendarIds)
        compose.onNodeWithText("Calendar: 2 calendars").performScrollTo().assertIsDisplayed()

        compose.onNodeWithText("Advanced filters").performScrollTo().performClick()
        compose.onNodeWithText("Family").performScrollTo().performClick()
        compose.onNode(hasText("All calendars") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText("Apply").performClick()
        assertEquals(emptySet<String>(), applied.calendarIds)
    }
}
