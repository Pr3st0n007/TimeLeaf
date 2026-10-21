package com.timeleaf.ui.design

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.compose.rememberNavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.preferences.MonthDensity
import com.timeleaf.data.preferences.UserFormatPrefs
import com.timeleaf.data.preferences.UserPreferencesRepository
import com.timeleaf.ui.settings.LocalUserPreferences
import com.timeleaf.ui.settings.SettingsScreen
import com.timeleaf.data.auth.ThemeMode
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import com.timeleaf.data.db.entity.CalendarEntity
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventStatus
import com.timeleaf.domain.model.Memo
import com.timeleaf.domain.model.MemoComment
import com.timeleaf.domain.model.MemoReaction
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import com.timeleaf.ui.BottomNavigationBar
import com.timeleaf.ui.Screen
import com.timeleaf.ui.appContentModifier
import com.timeleaf.ui.shared.CompactTopAppBar
import com.timeleaf.ui.auth.LoginScreen
import com.timeleaf.ui.calendar.MonthView
import com.timeleaf.ui.calendar.WeekView
import com.timeleaf.ui.calendar.CalendarFilterRow
import com.timeleaf.ui.calendar.CalendarSelectionPanel
import com.timeleaf.ui.calendar.CalendarFilterPrefs
import com.timeleaf.ui.calendar.CalendarViewMenu
import com.timeleaf.ui.calendar.ViewMode
import com.timeleaf.ui.tasks.TaskCard
import com.timeleaf.ui.tasks.TaskDueDateFilter
import com.timeleaf.ui.tasks.TaskFilterRows
import com.timeleaf.ui.tasks.TaskRecurrenceFields
import com.timeleaf.ui.keep.MemoCard
import com.timeleaf.ui.keep.MemoComposer
import com.timeleaf.ui.keep.MemoDiscussionSheet
import com.timeleaf.ui.keep.MemoDiscussionState
import com.timeleaf.ui.theme.TimeLeafTheme
import com.timeleaf.ui.event.EventDetailContent
import com.timeleaf.ui.widgets.MonthWidgetContent
import com.timeleaf.ui.widgets.MonthWidgetContentPicker
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DesignRenderingTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setUp() {
        mockkObject(SessionStore)
        every { SessionStore.serverBaseUrl(any(), any()) } returns "https://example.invalid/"
        compose.runOnUiThread {
            val window = compose.activity.window
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowInsetsControllerCompat(window, window.decorView)
                .hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    @After
    fun tearDown() {
        unmockkObject(SessionStore)
    }

    @Test
    fun compactHeaders360Light() = compactHeaders(false, 360, 800, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun compactHeaders360Dark() = compactHeaders(true, 360, 800, 1f)

    @Test
    fun compactHeaders360LightLargeText() = compactHeaders(false, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun compactHeaders360DarkLargeText() = compactHeaders(true, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun compactHeaders480Light() = compactHeaders(false, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun compactHeaders480Dark() = compactHeaders(true, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun compactHeaders480LightLargeText() = compactHeaders(false, 480, 900, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun compactHeaders480DarkLargeText() = compactHeaders(true, 480, 900, 1.3f)

    private fun compactHeaders(dark: Boolean, width: Int, height: Int, fontScale: Float) {
        val titles = listOf(
            compose.activity.getString(R.string.tasks_title),
            "Keep",
            compose.activity.getString(R.string.reminder_notifications),
            "Settings",
        )
        val routes = listOf(Screen.Tasks.route, Screen.Keep.route, Screen.Notifications.route, Screen.Settings.route)
        val readAll = compose.activity.getString(R.string.reminder_read_all)
        var selected by mutableStateOf(0)
        var clicks = 0
        content(dark, fontScale) {
            // Use deterministic status-bar insets even though the rendering host hides system bars.
            val insets = WindowInsets(top = 24.dp)
            Scaffold(
                contentWindowInsets = insets,
                bottomBar = { BottomNavigationBar(rememberNavController(), routes[selected]) },
            ) { outerPadding ->
                NavHost(
                    navController = rememberNavController(),
                    startDestination = "headers",
                    modifier = Modifier.appContentModifier(outerPadding, routes[selected]),
                ) {
                    composable("headers") {
                        Scaffold(
                            contentWindowInsets = insets,
                            topBar = {
                                CompactTopAppBar(
                                    modifier = Modifier.testTag("compact-header"),
                                    windowInsets = insets,
                                    title = {
                                        Row {
                                            Text(titles[selected], Modifier.testTag("header-title"))
                                            if (selected == 0) {
                                                Text(
                                                    "12",
                                                    modifier = Modifier.padding(start = 12.dp),
                                                    style = MaterialTheme.typography.labelLarge,
                                                )
                                            }
                                        }
                                    },
                                    actions = {
                                        if (selected != 3) {
                                            IconButton(onClick = { clicks++ }, modifier = Modifier.testTag("header-action")) {
                                                Icon(
                                                    if (selected == 0) Icons.Default.Search else Icons.Default.Refresh,
                                                    contentDescription = "Header action",
                                                )
                                            }
                                        }
                                        if (selected == 2) {
                                            TextButton(onClick = { clicks++ }, modifier = Modifier.testTag("header-read-all")) {
                                                Text(readAll)
                                            }
                                        }
                                    },
                                )
                            },
                        ) { innerPadding ->
                            Box(Modifier.fillMaxSize().padding(innerPadding)) {
                                Text("Screen content", Modifier.testTag("header-content"))
                            }
                        }
                    }
                }
            }
        }
        titles.indices.forEach { index ->
            compose.runOnIdle { selected = index }
            val header = compose.onNodeWithTag("compact-header").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val title = compose.onNodeWithTag("header-title").assertIsDisplayed()
            val titleBounds = title.fetchSemanticsNode().boundsInRoot
            compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Heading, Unit)).assertExists()
            val layouts = mutableListOf<TextLayoutResult>()
            title.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertTrue("Title must not clip at $width dp / font $fontScale", layouts.isNotEmpty() && layouts.none { it.hasVisualOverflow })
            assertEquals("Status-bar space is applied once", 24f, header.top, 0.5f)
            assertEquals("Only text or the 48dp target may determine row height", maxOf(48f, titleBounds.height), header.height, 0.5f)
            assertTrue("Title stays within the header", titleBounds.top >= header.top && titleBounds.bottom <= header.bottom)
            assertEquals("Content starts immediately after the header", header.bottom, compose.onNodeWithTag("header-content").fetchSemanticsNode().boundsInRoot.top, 0.5f)
            val actionTags = when (index) {
                3 -> emptyList()
                2 -> listOf("header-action", "header-read-all")
                else -> listOf("header-action")
            }
            var previousRight = titleBounds.right
            actionTags.forEach { tag ->
                val action = compose.onNodeWithTag(tag).assertIsDisplayed().assertHasClickAction()
                val bounds = action.fetchSemanticsNode().boundsInRoot
                assertTrue("Controls keep a 48dp target", bounds.width >= 48f && bounds.height >= 48f)
                assertTrue("Title and actions must not overlap", bounds.left >= previousRight)
                assertTrue("Controls stay inside the header", bounds.top >= header.top && bounds.bottom <= header.bottom && bounds.right <= width)
                previousRight = bounds.right
                val before = clicks
                action.performClick()
                compose.runOnIdle { assertEquals("Header action reaches its caller", before + 1, clicks) }
            }
            if (index == 2) {
                val actionLayouts = mutableListOf<TextLayoutResult>()
                compose.onNodeWithText(readAll, useUnmergedTree = true)
                    .assertIsDisplayed()
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(actionLayouts) }
                assertTrue("Read-all label must not clip", actionLayouts.isNotEmpty() && actionLayouts.none { it.hasVisualOverflow })
            }
            screenshot("compact-header-$index", dark, width, height, fontScale)
        }
    }

    @Test
    fun compactLightLogin() = login(dark = false, width = 360, height = 800)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun compactDarkLogin() = login(dark = true, width = 360, height = 800)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun largeLightLoginWithLargeText() = login(dark = false, width = 480, height = 900, fontScale = 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun largeDarkLoginWithLargeText() = login(dark = true, width = 480, height = 900, fontScale = 1.3f)

    @Test
    fun compactLightTaskAndNavigation() = tasks(dark = false, width = 360, height = 800)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun compactDarkTaskAndNavigation() = tasks(dark = true, width = 360, height = 800)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun largeLightTaskAndNavigationWithLargeText() = tasks(dark = false, width = 480, height = 900, fontScale = 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun largeDarkTaskAndNavigationWithLargeText() = tasks(dark = true, width = 480, height = 900, fontScale = 1.3f)

    @Test
    fun compactLightTaskRecurrenceFields() = taskRecurrenceFields(dark = false, width = 360, height = 800)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun compactDarkTaskRecurrenceFields() = taskRecurrenceFields(dark = true, width = 360, height = 800)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun largeLightTaskRecurrenceFields() =
        taskRecurrenceFields(dark = false, width = 480, height = 900, fontScale = 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun largeDarkTaskRecurrenceFields() =
        taskRecurrenceFields(dark = true, width = 480, height = 900, fontScale = 1.3f)

    @Test
    fun unsupportedTaskRecurrenceRuleIsPreserved() {
        val originalRule = "FREQ=HOURLY;INTERVAL=2"
        var currentRule by mutableStateOf<String?>(originalRule)
        var callbacks = 0
        content(false, 1f) {
            TaskRecurrenceFields(
                startDate = LocalDate.of(2026, 10, 20),
                initialRule = currentRule,
                onRuleChange = {
                    callbacks++
                    currentRule = it
                },
            )
        }

        compose.onNodeWithText(
            "This recurrence format can’t be edited here. Turn repetition off to remove it.",
        ).assertIsDisplayed()
        compose.onNodeWithText("Weekly").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(originalRule, currentRule)
            assertEquals(0, callbacks)
        }
    }

    @Test
    fun existingTaskRecurrenceRuleIsPreservedUntilEdited() {
        val originalRule = "COUNT=7;BYDAY=TU,FR;INTERVAL=2;FREQ=WEEKLY"
        var currentRule by mutableStateOf<String?>(originalRule)
        var callbacks = 0
        content(false, 1f) {
            Column {
                TaskRecurrenceFields(
                    startDate = LocalDate.of(2026, 10, 20),
                    initialRule = currentRule,
                    onRuleChange = {
                        callbacks++
                        currentRule = it
                    },
                )
            }
        }

        compose.onNodeWithText("Weekly").assertIsDisplayed()
        compose.onNodeWithText("After").assertIsSelected()
        compose.onNodeWithText("Fri").assertIsSelected()
        compose.runOnIdle {
            assertEquals(originalRule, currentRule)
            assertEquals(0, callbacks)
        }
        compose.onNodeWithText("Weekly").performClick()
        compose.onNodeWithText("Daily").performClick()
        compose.onNodeWithText("Daily").assertIsDisplayed()
        compose.onNodeWithText("After").assertIsSelected()
        compose.runOnIdle { assertEquals("FREQ=DAILY;INTERVAL=2;COUNT=7", currentRule) }
    }

    @Test
    fun compactLightCalendar() = calendar(dark = false, width = 360, height = 800)

    @Test
    fun compactLightEventDetails() {
        val start = LocalDate.of(2026, 10, 20).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant()
        content(false, 1f) {
            EventDetailContent(
                event = Event("event", "family", "alex", "Family weekend with a very long event title that needs room to wrap",
                    "Meet at the entrance. Bring lunch and comfortable shoes.", start, start.plusSeconds(3600),
                    false, "Botanical garden, main entrance", recurrenceRule = null, status = EventStatus.CONFIRMED,
                    version = 1, syncedAt = null, isDirty = false),
                attachments = emptyList(), attachmentsLoading = false,
            )
        }
        compose.onNodeWithText("Family weekend with a very long event title that needs room to wrap").assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.event_detail_section_comments)).performScrollTo().assertIsDisplayed()
        screenshot("event-details", false, 360, 800, 1f)
    }

    @Test
    fun compactLightSpanningCalendars() = spanningCalendars(false, 360, 800)

    @Test
    fun compactLightSpanningCalendarsWithLargeText() = spanningCalendars(false, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun compactDarkSpanningCalendarsWithLargeText() = spanningCalendars(true, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun largeLightSpanningCalendarsWithNormalText() = spanningCalendars(false, 480, 900)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun largeDarkSpanningCalendarsWithNormalText() = spanningCalendars(true, 480, 900)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun compactDarkSpanningCalendars() = spanningCalendars(true, 360, 800)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun largeLightSpanningCalendars() = spanningCalendars(false, 480, 900, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun largeDarkSpanningCalendars() = spanningCalendars(true, 480, 900, 1.3f)

    @Test
    fun spanningWeekOverflowOpensHiddenEvents() {
        val day = LocalDate.of(2026, 10, 19)
        val zone = ZoneId.systemDefault()
        val events = (1..4).map { index ->
            Event("holiday-$index", "family", "alex", "Holiday $index", null,
                day.atTime(18, 0).atZone(zone).toInstant(), day.plusDays(3).atTime(10, 0).atZone(zone).toInstant(),
                false, null, recurrenceRule = null, status = EventStatus.CONFIRMED, version = 1, syncedAt = null, isDirty = false)
        }
        var clicked: Event? = null
        content(false, 1f) {
            WeekView(day, { events }, emptyList(), emptyMap(), MaterialTheme.colorScheme.primary,
                {}, { clicked = it }, {}, { _, _ -> })
        }
        compose.onNodeWithText("Holiday 4", useUnmergedTree = true).assertDoesNotExist()
        compose.onAllNodesWithText("+1 more").onFirst().performClick()
        compose.onNodeWithText("Holiday 4", useUnmergedTree = true).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("holiday-4", clicked?.id) }
    }

    private fun spanningCalendars(dark: Boolean, width: Int, height: Int, fontScale: Float = 1f) {
        val firstDay = LocalDate.of(2026, 10, 16)
        val zone = ZoneId.systemDefault()
        val trip = Event("trip", "family", "alex", "Family trip", null,
            firstDay.atTime(18, 0).atZone(zone).toInstant(), firstDay.plusDays(5).atTime(10, 0).atZone(zone).toInstant(),
            false, null, recurrenceRule = null, status = EventStatus.CONFIRMED, version = 1, syncedAt = null, isDirty = false)
        val events = listOf(trip, trip.copy(id = "second", title = "Overlapping holiday with a long title", pinned = true,
            startAt = firstDay.plusDays(1).atStartOfDay(zone).toInstant()),
            trip.copy(id = "single", title = "Coffee", startAt = firstDay.atTime(12, 0).atZone(zone).toInstant(),
                endAt = firstDay.atTime(13, 0).atZone(zone).toInstant()))
        var week by mutableStateOf(false)
        var selected: LocalDate? = null
        var clicked: Event? = null
        content(dark, fontScale) {
            Column {
                TextButton(onClick = { week = !week }) { Text(if (week) "Month" else "Week") }
                Box(modifier = Modifier.weight(1f)) {
                    if (week) WeekView(firstDay, { events }, emptyList(), emptyMap(), MaterialTheme.colorScheme.primary,
                        {}, { clicked = it }, {}, { _, _ -> })
                    else MonthView(YearMonth.from(firstDay), events, emptyList(), emptyMap(), MaterialTheme.colorScheme.primary,
                        onDateClick = { selected = it })
                }
            }
        }
        val monthBars = compose.onAllNodesWithText("Family trip", substring = true, useUnmergedTree = true)
        monthBars.assertCountEquals(2)
        fun assertCenteredTitle() {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onAllNodesWithText("Family trip", substring = true, useUnmergedTree = true).onFirst()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> action(layouts) }
            val layout = layouts.single()
            assertEquals(TextAlign.Center, layout.layoutInput.style.textAlign)
            assertEquals("Title glyphs must be centered within their text box", layout.size.width / 2f,
                (layout.getLineLeft(0) + layout.getLineRight(0)) / 2f, 1f)
            assertEquals(1, layout.lineCount)
            val longLayouts = mutableListOf<TextLayoutResult>()
            compose.onAllNodesWithText("Overlapping holiday with a long title", substring = true, useUnmergedTree = true).onFirst()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> action(longLayouts) }
            val longLayout = longLayouts.single()
            assertEquals("Long spanning titles must clip without ellipsis", androidx.compose.ui.text.style.TextOverflow.Clip,
                longLayout.layoutInput.overflow)
            assertEquals(false, longLayout.layoutInput.softWrap)
            assertEquals(1, longLayout.lineCount)
        }
        assertCenteredTitle()
        for (date in listOf(firstDay, firstDay.minusDays(2))) {
            val cell = compose.onNodeWithContentDescription(date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)))
                .fetchSemanticsNode().boundsInRoot
            val number = compose.onNodeWithText(date.dayOfMonth.toString(), useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
            assertTrue("Date numbers stay near the start regardless of events", number.center.x - cell.left < cell.width * 0.4f)
        }
        val clickableBars = compose.onAllNodesWithContentDescription("Family trip", substring = true)
        val bounds = clickableBars.fetchSemanticsNodes().first().boundsInRoot
        assertTrue("A multi-day bar must be wider than one date cell", bounds.width > width / 7f * 2)
        clickableBars.onFirst().performClick()
        compose.runOnIdle { assertEquals(firstDay.plusDays(1), selected) }
        screenshot("month-spanning", dark, width, height, fontScale)
        compose.onNodeWithText("Week", useUnmergedTree = true).performClick()
        assertCenteredTitle()
        compose.onAllNodesWithText("Family trip", substring = true, useUnmergedTree = true).onFirst()
            .assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(trip, clicked) }
        screenshot("week-spanning", dark, width, height, fontScale)
    }

    @Test
    fun compactLightCalendarTaskFilter() = calendarTaskFilter(false, 360, 800)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun compactDarkCalendarTaskFilter() = calendarTaskFilter(true, 360, 800)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun largeLightCalendarTaskFilter() = calendarTaskFilter(false, 480, 900)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun largeDarkCalendarTaskFilter() = calendarTaskFilter(true, 480, 900)

    @Test
    fun calendarSelectionPanelRestoresCollapsedState() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            TimeLeafTheme {
                CalendarSelectionPanel { Text("Panel selections") }
            }
        }
        val show = compose.activity.getString(R.string.calendar_filters_show)
        val hide = compose.activity.getString(R.string.calendar_filters_hide)
        compose.onNodeWithContentDescription(hide).performClick()
        compose.onNodeWithText("Panel selections").assertDoesNotExist()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithContentDescription(show).assertIsDisplayed().performClick()
        compose.onNodeWithText("Panel selections").assertIsDisplayed()
    }

    @Test
    fun compactLightWidgetContentPicker() = widgetContentPicker(false, 360, 800)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun compactDarkWidgetContentPicker() = widgetContentPicker(true, 360, 800)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun largeLightWidgetContentPicker() = widgetContentPicker(false, 480, 900)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun largeDarkWidgetContentPicker() = widgetContentPicker(true, 480, 900)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun compactDarkCalendar() = calendar(dark = true, width = 360, height = 800)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun largeLightCalendarWithLargeText() = calendar(dark = false, width = 480, height = 900, fontScale = 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun largeDarkCalendarWithLargeText() = calendar(dark = true, width = 480, height = 900, fontScale = 1.3f)

    @Test
    fun calendarViewMenuSelectsAndDismisses() {
        content(dark = false, fontScale = 1f) {
            var mode by remember { mutableStateOf(ViewMode.MONTH) }
            CalendarViewMenu(mode, onViewModeChange = { mode = it })
        }
        compose.onNodeWithText("Month").assertDoesNotExist()
        compose.onNodeWithContentDescription("Calendar view: month").performClick()
        compose.onNodeWithText("Month").assertIsSelected()
        compose.onNodeWithText("Week").performClick()
        compose.onNodeWithText("Week").assertDoesNotExist()
        compose.onNodeWithContentDescription("Calendar view: week").performClick()
        compose.onNodeWithText("Week").assertIsSelected()
        compose.onNodeWithText("Day").performClick()
        compose.onNodeWithContentDescription("Calendar view: day").performClick()
        compose.onNodeWithText("Day").assertIsSelected()
        compose.onNodeWithText("Month").performClick()
        compose.onNodeWithContentDescription("Calendar view: month").assertIsDisplayed()
        compose.onNodeWithText("Month").assertDoesNotExist()
    }

    @Test
    fun fiveWeekCalendarUsesTallerCells() = crowdedMonth(YearMonth.of(2026, 10), visibleEvents = 5)

    @Test
    fun sixWeekCalendarFitsWithoutScrolling() = crowdedMonth(YearMonth.of(2026, 3), visibleEvents = 4)

    @Test
    fun sixWeekCalendarReservesOverflowWithLargeText() =
        crowdedMonth(YearMonth.of(2026, 3), visibleEvents = 2, fontScale = 1.3f)

    @Test
    fun densityMonth360Light() = densityMonth(false, 360, 800, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun densityMonth360Dark() = densityMonth(true, 360, 800, 1f)

    @Test
    fun densityMonth360LightLargeFont() = densityMonth(false, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun densityMonth360DarkLargeFont() = densityMonth(true, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun densityMonth480Light() = densityMonth(false, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun densityMonth480Dark() = densityMonth(true, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun densityMonth480LightLargeFont() = densityMonth(false, 480, 900, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun densityMonth480DarkLargeFont() = densityMonth(true, 480, 900, 1.3f)

    private fun densityMonth(dark: Boolean, width: Int, height: Int, fontScale: Float) {
        val day = LocalDate.of(2026, 10, 18)
        val start = day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant()
        val event = Event("density", "family", "alex", "Density item 1 with a long title", null,
            start, start.plusSeconds(3600), false, null, recurrenceRule = null,
            status = EventStatus.CONFIRMED, version = 1, syncedAt = null, isDirty = false)
        val events = (1..12).map { event.copy(id = "density-$it", title = "Density item $it with a long title") } +
            (1..2).map { event.copy(id = "trip-$it", title = "Density trip $it", startAt = start.minusSeconds(86400),
                endAt = start.plusSeconds(2 * 86400), allDay = true) }
        var density by mutableStateOf(MonthDensity.STANDARD)
        var selected: LocalDate? = null
        content(dark, fontScale) {
            CompositionLocalProvider(LocalUserPreferences provides UserFormatPrefs.DEFAULT.copy(monthDensity = density)) {
                Column {
                    TextButton(onClick = { density = MonthDensity.COMPACT }) { Text("Compact density") }
                    Box(Modifier.weight(1f)) {
                        MonthView(YearMonth.from(day), events, emptyList(), emptyMap(), MaterialTheme.colorScheme.primary,
                            onDateClick = { selected = it })
                    }
                }
            }
        }
        fun verifyAndCapture(): Int {
            val visible = compose.onAllNodesWithText("Density item ", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().size
            assertTrue(visible in 1..11)
            val overflow = compose.onNodeWithText("+${12 - visible} more", useUnmergedTree = true)
            overflow.assertIsDisplayed()
            val cell = compose.onNodeWithContentDescription(day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)))
            assertTrue(overflow.fetchSemanticsNode().boundsInRoot.bottom <= cell.fetchSemanticsNode().boundsInRoot.bottom)
            overflow.performClick()
            compose.runOnIdle { assertEquals(day, selected) }
            for (title in listOf("Density item ", "Density trip ")) {
                val layouts = mutableListOf<TextLayoutResult>()
                compose.onAllNodesWithText(title, substring = true, useUnmergedTree = true).onFirst()
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                assertEquals(1, layouts.single().lineCount)
                assertTrue("Text must fit vertically", layouts.single().getLineBottom(0) <= layouts.single().size.height + 1f)
            }
            screenshot("month-density-${density.name.lowercase()}", dark, width, height, fontScale)
            return visible
        }
        val standardCount = verifyAndCapture()
        compose.onNodeWithText("Compact density").performClick()
        assertTrue("Compact should fit more events", verifyAndCapture() > standardCount)
    }

    @Test
    fun settingsDensitySelectionPersistsAndUpdatesReactively() {
        val repository = UserPreferencesRepository(compose.activity.applicationContext)
        runBlocking { repository.setMonthDensity(MonthDensity.STANDARD) }
        every { SessionStore.displayName(any()) } returns "Alex"
        every { SessionStore.email(any()) } returns "alex@example.invalid"
        try {
            content(false, 1f) {
                val preferences by repository.prefsFlow.collectAsState(UserFormatPrefs.DEFAULT)
                CompositionLocalProvider(LocalUserPreferences provides preferences) {
                    SettingsScreen(rememberNavController(), ThemeMode.SYSTEM, {})
                }
            }
            compose.onNodeWithText("Month event density").performScrollTo().performClick()
            compose.onNodeWithText("Standard").assertIsSelected()
            compose.onNodeWithText("Compact").performClick()
            compose.waitUntil(5_000) {
                runBlocking { repository.prefsFlow.first().monthDensity == MonthDensity.COMPACT }
            }
            compose.onNodeWithText("Compact · App and all month widgets").assertIsDisplayed()
            compose.onNodeWithText("Month event density").performClick()
            compose.onNodeWithText("Compact").assertIsSelected()
            compose.onNodeWithText("Standard").performClick()
            compose.waitUntil(5_000) {
                runBlocking { repository.prefsFlow.first().monthDensity == MonthDensity.STANDARD }
            }
        } finally {
            runBlocking { repository.setMonthDensity(MonthDensity.STANDARD) }
        }
    }

    private fun crowdedMonth(month: YearMonth, visibleEvents: Int, fontScale: Float = 1f) {
        val day = month.atDay(18)
        val start = day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant()
        var selected: LocalDate? = null
        content(dark = false, fontScale = fontScale) {
            Box(Modifier.height(780.dp)) {
                MonthView(
                    month = month,
                    events = (1..12).map { index ->
                        Event(
                            id = "event-$index", calendarId = "family", createdBy = "alex", title = "Event $index",
                            description = null, startAt = start.plusSeconds(index.toLong()), endAt = start.plusSeconds(3600),
                            allDay = false, location = null, recurrenceRule = null,
                            status = EventStatus.CONFIRMED, version = 1, syncedAt = null, isDirty = false,
                        )
                    },
                    tasks = emptyList(),
                    calendarsById = emptyMap(),
                    fallbackColor = MaterialTheme.colorScheme.primary,
                    onDateClick = { selected = it },
                )
            }
        }
        val first = month.atDay(1).let { it.minusDays((it.dayOfWeek.value - 1).toLong()) }
        val last = month.atEndOfMonth().let { it.plusDays((7 - it.dayOfWeek.value).toLong()) }
        listOf(first, last).forEach { date ->
            compose.onNodeWithContentDescription(date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)))
                .assertIsDisplayed()
        }
        compose.onNodeWithText("Event $visibleEvents", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText("Event ${visibleEvents + 1}", useUnmergedTree = true).assertDoesNotExist()
        val cell = compose.onNodeWithContentDescription(day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)))
        val overflow = compose.onNodeWithText("+${12 - visibleEvents} more", useUnmergedTree = true)
        overflow.assertIsDisplayed()
        assertTrue("Overflow must remain inside its date cell", overflow.fetchSemanticsNode().boundsInRoot.bottom <= cell.fetchSemanticsNode().boundsInRoot.bottom)
        overflow.performClick()
        compose.runOnIdle { assertEquals(day, selected) }
    }

    @Test
    fun tabSwitchingRestoresNestedSettingsAndKeepsBackStackBounded() {
        lateinit var navigation: androidx.navigation.NavHostController
        content(dark = false, fontScale = 1f) {
            val controller = rememberNavController()
            navigation = controller
            val entry by controller.currentBackStackEntryAsState()
            Scaffold(bottomBar = { BottomNavigationBar(controller, entry?.destination?.route) }) { padding ->
                NavHost(controller, startDestination = Screen.Calendar.route, modifier = Modifier.padding(padding)) {
                    composable(Screen.Calendar.route) { Text("Calendar content") }
                    composable(Screen.Tasks.route) { Text("Task content") }
                    composable(Screen.Settings.route) {
                        TextButton(onClick = { controller.navigate(Screen.Profile.route) }) { Text("Open profile") }
                    }
                    composable(Screen.Profile.route) { Text("Profile content") }
                }
            }
        }
        compose.onNode(hasText("Settings") and hasClickAction()).performClick()
        compose.onNodeWithText("Open profile").performClick()
        compose.onNodeWithText("Profile content").assertIsDisplayed()
        compose.onNode(hasText("Settings") and hasClickAction()).assertIsSelected()
        compose.onNode(hasText("Tasks") and hasClickAction()).performClick()
        compose.onNodeWithText("Task content").assertIsDisplayed()
        compose.onNode(hasText("Settings") and hasClickAction()).performClick()
        compose.onNodeWithText("Profile content").assertIsDisplayed()
        compose.runOnIdle { assertTrue(navigation.popBackStack()) }
        compose.onNodeWithText("Open profile").assertIsDisplayed()
        compose.runOnIdle { assertTrue(navigation.popBackStack()) }
        compose.onNodeWithText("Calendar content").assertIsDisplayed()
        compose.runOnIdle { assertEquals(Screen.Calendar.route, navigation.currentDestination?.route) }
    }

    @Test
    fun compactLightTaskDueDateFilters() = taskDueDateFilters(dark = false, width = 360, height = 800)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun compactDarkTaskDueDateFilters() = taskDueDateFilters(dark = true, width = 360, height = 800)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun largeLightTaskDueDateFilters() = taskDueDateFilters(dark = false, width = 480, height = 900, fontScale = 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun largeDarkTaskDueDateFilters() = taskDueDateFilters(dark = true, width = 480, height = 900, fontScale = 1.3f)

    @Test
    fun compactLightMemoDiscussion() = memoDiscussion(dark = false, width = 360, height = 800, fontScale = 1f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun compactDarkMemoDiscussion() = memoDiscussion(dark = true, width = 360, height = 800, fontScale = 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun largeLightMemoDiscussion() = memoDiscussion(dark = false, width = 480, height = 900, fontScale = 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun largeDarkMemoDiscussion() = memoDiscussion(dark = true, width = 480, height = 900, fontScale = 1.3f)

    @Test
    fun memoCardShowsCompactDiscussionAction() {
        var opened = false
        content(dark = false, fontScale = 1f) {
            MemoCard(
                memo = sampleMemo(),
                isOwn = true,
                onEdit = {},
                onDelete = {},
                onDiscussion = { opened = true },
            )
        }
        compose.onNodeWithText("2 comments").assertIsDisplayed().performClick()
        compose.runOnIdle { assertTrue("Discussion action opens the memo thread", opened) }
    }

    @Test
    fun memoComposerKeepsEnteredTextVisibleAndSubmits() {
        var text by mutableStateOf("")
        var submitted: String? = null
        content(dark = true, fontScale = 1f) {
            Scaffold(
                bottomBar = {
                    MemoComposer(
                        text = text,
                        onTextChange = { text = it },
                        enabled = true,
                        isSending = false,
                        onAdd = { submitted = text },
                        focusRequester = FocusRequester(),
                    )
                },
            ) {}
        }

        compose.onNodeWithText("Add a memo…").performTextInput("Keep this note")
        compose.onNodeWithText("Keep this note").assertIsDisplayed()
        compose.onNodeWithContentDescription("Add memo").performClick()
        compose.runOnIdle { assertEquals("Keep this note", submitted) }
    }

    private fun memoDiscussion(dark: Boolean, width: Int, height: Int, fontScale: Float) {
        var selectedReaction: String? = null
        var postedComment: String? = null
        val memo = sampleMemo()
        content(dark = dark, fontScale = fontScale) {
            MemoDiscussionSheet(
                memo = memo,
                state = MemoDiscussionState(
                    memoId = memo.id,
                    comments = listOf(
                        MemoComment(
                            id = "comment-1",
                            memoId = memo.id,
                            authorId = "alex",
                            authorName = "Alex",
                            body = "Helpful context for everyone.",
                            createdAt = Instant.parse("2026-10-18T10:00:00Z"),
                            updatedAt = Instant.parse("2026-10-18T10:00:00Z"),
                        ),
                    ),
                    reactions = listOf(MemoReaction("👍", 2, reactedByMe = false)),
                ),
                onDismiss = {},
                onAddComment = { body, onAdded -> postedComment = body; onAdded() },
                onToggleReaction = { selectedReaction = it },
                onRetry = {},
            )
        }

        compose.onNodeWithText("Discussion").assertIsDisplayed()
        compose.onNodeWithText("Helpful context for everyone.").assertIsDisplayed()
        compose.onNodeWithText("👍 2").assertIsDisplayed().performClick()
        compose.onNodeWithText("Add a comment…").performTextInput("Thanks for the update")
        compose.onNodeWithContentDescription("Post comment").performClick()
        compose.runOnIdle {
            assertEquals("👍", selectedReaction)
            assertEquals("Thanks for the update", postedComment)
        }
        screenshot("memo-discussion", dark, width, height, fontScale)
    }

    private fun sampleMemo() = Memo(
        id = "memo-1",
        calendarId = "family",
        authorId = "alex",
        authorName = "Alex",
        body = "Remember to bring the printed calendar to dinner this weekend.",
        createdAt = Instant.parse("2026-10-18T09:00:00Z"),
        updatedAt = Instant.parse("2026-10-18T09:00:00Z"),
        commentsCount = 2,
    )

    private fun content(dark: Boolean, fontScale: Float, body: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                TimeLeafTheme(darkTheme = dark) {
                    Surface(modifier = Modifier.fillMaxSize().testTag("design-root")) {
                        body()
                    }
                }
            }
        }
    }

    private fun taskDueDateFilters(dark: Boolean, width: Int, height: Int, fontScale: Float = 1f) {
        content(dark = dark, fontScale = fontScale) {
            var dueDateFilter by remember { mutableStateOf(TaskDueDateFilter.ALL) }
            TaskFilterRows(
                filter = setOf(TaskStatus.OPEN),
                dueDateFilter = dueDateFilter,
                onStatusToggle = {},
                onDueDateFilterChange = { dueDateFilter = it },
            )
        }

        compose.onNodeWithText("To Do").assertIsSelected()
        compose.onNodeWithText("All due dates").assertIsSelected()
        screenshot("task-due-date-filters", dark, width, height, fontScale)
        listOf("Today", "Next 7 days", "Overdue", "No due date").forEach { label ->
            compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithText("Today").performScrollTo().performClick()
        compose.onNodeWithText("Today").assertIsSelected()
        compose.onNodeWithText("No due date").performScrollTo().performClick()
        compose.onNodeWithText("No due date").assertIsSelected()
    }

    private fun login(dark: Boolean, width: Int, height: Int, fontScale: Float = 1f) {
        content(dark, fontScale) {
            LoginScreen(rememberNavController())
        }
        compose.onNodeWithText("Benutzername oder E-Mail").assertIsDisplayed()
        compose.onNodeWithText("Passwort").assertIsDisplayed()
        compose.onNodeWithText("Konto erstellen").performScrollTo()
            .assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithContentDescription("Passwort anzeigen")
            .performScrollTo().performClick()
        compose.onNodeWithContentDescription("Passwort verbergen")
            .assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Passwort anzeigen").assertIsDisplayed()
        screenshot("login", dark, width, height, fontScale)

        compose.onNode(hasText("Anmelden") and hasClickAction())
            .performScrollTo().assertIsEnabled().performClick()
        compose.onNodeWithText("Bitte Benutzername oder E-Mail und Passwort eingeben.")
            .performScrollTo().assertIsDisplayed()
        screenshot("login-validation", dark, width, height, fontScale)
    }

    private fun tasks(dark: Boolean, width: Int, height: Int, fontScale: Float = 1f) {
        var edits = 0
        content(dark, fontScale) {
            var task by remember { mutableStateOf(sampleTask()) }
            Scaffold(
                bottomBar = { BottomNavigationBar(rememberNavController(), Screen.Tasks.route) },
            ) { padding ->
                Box(modifier = Modifier.padding(padding).padding(16.dp)) {
                    TaskCard(
                        task = task,
                        onStatusChange = { task = task.copy(status = it) },
                        onEdit = { edits += 1 },
                    )
                }
            }
        }
        compose.onNodeWithText("Wochenplan").assertIsDisplayed()
        compose.onNodeWithText("Essen gemeinsam planen").assertIsDisplayed()
        val dueLabel = compose.activity.getString(R.string.tasks_due_prefix, "2026-10-20")
        compose.onNodeWithText(dueLabel).assertIsDisplayed()
        val editLabel = compose.activity.getString(R.string.tasks_edit)
        val statusLabel = compose.activity.getString(R.string.tasks_field_status)
        compose.onNodeWithContentDescription("$editLabel / $statusLabel: Wochenplan")
            .assertIsDisplayed().performClick()
        compose.onNodeWithText(editLabel).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("Edit must reach the caller", 1, edits) }

        val checkbox = compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox),
        )
        checkbox.assertIsOff()
        for (label in listOf("Calendar", "Tasks", "Notes", "Inbox", "Settings")) {
            val destination = compose.onNode(hasText(label) and hasClickAction())
            destination.assertIsDisplayed().assertHasClickAction()
            if (label == "Tasks") destination.assertIsSelected() else destination.assertIsNotSelected()
        }
        screenshot("task-navigation", dark, width, height, fontScale)
        checkbox.performClick().assertIsOn()
        screenshot("task-done-navigation", dark, width, height, fontScale)
        checkbox.performClick().assertIsOff()
    }

    private fun taskRecurrenceFields(
        dark: Boolean,
        width: Int,
        height: Int,
        fontScale: Float = 1f,
    ) {
        var currentRule by mutableStateOf<String?>(null)
        content(dark, fontScale) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            ) {
                TaskRecurrenceFields(
                    startDate = LocalDate.of(2026, 10, 20),
                    initialRule = currentRule,
                    onRuleChange = { currentRule = it },
                )
            }
        }

        compose.runOnIdle { assertEquals("FREQ=WEEKLY;BYDAY=TU", currentRule) }
        compose.onNodeWithText(
            "This recurrence format can’t be edited here. Turn repetition off to remove it.",
        ).assertDoesNotExist()
        compose.onNodeWithText("Weekly").assertIsDisplayed().performClick()
        compose.onNodeWithText("Daily").performClick()
        compose.onNodeWithText("Daily").assertIsDisplayed()
        compose.runOnIdle { assertEquals("FREQ=DAILY", currentRule) }

        compose.onNodeWithText("Daily").performClick()
        compose.onNodeWithText("Weekly").performClick()
        compose.onNodeWithText("Fri").performClick()
        compose.runOnIdle { assertEquals("FREQ=WEEKLY;BYDAY=TU,FR", currentRule) }

        compose.onNodeWithText("After").performClick()
        compose.onNodeWithText("Occurrences").assertIsDisplayed()
        screenshot("task-recurrence-fields", dark, width, height, fontScale)
    }

    private fun widgetContentPicker(dark: Boolean, width: Int, height: Int) {
        content(dark, 1f) {
            var selected by remember { mutableStateOf(MonthWidgetContent.EVENTS) }
            var fontScale by remember { mutableStateOf(1f) }
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                Column(Modifier.fillMaxSize().padding(24.dp)) {
                    Text("Monatswidget", style = MaterialTheme.typography.headlineSmall)
                    MonthWidgetContentPicker(selected) { selected = it }
                    TextButton(onClick = { fontScale = 1.3f }) { Text("Larger text") }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = {}, modifier = Modifier.fillMaxWidth()) { Text("Übernehmen") }
                }
            }
        }
        val tasks = compose.onNodeWithText("Aufgaben anzeigen")
        tasks.assertIsOff().assertIsDisplayed().performClick().assertIsOn()
        screenshot("widget-content-picker", dark, width, height, 1f)
        compose.onNodeWithText("Larger text").performClick()
        tasks.assertIsDisplayed().assertIsOn().performClick().assertIsOff()
        screenshot("widget-content-picker", dark, width, height, 1.3f)
    }

    private fun calendarTaskFilter(dark: Boolean, width: Int, height: Int) {
        val context = compose.activity
        var hasCalendars by mutableStateOf(true)
        context.getSharedPreferences("timeleaf_calendar_filter", 0).edit().clear().commit()
        assertTrue(CalendarFilterPrefs.getShowTasks(context))
        content(dark, 1f) {
            var showTasks by remember { mutableStateOf(CalendarFilterPrefs.getShowTasks(context)) }
            var selectedPerson by remember { mutableStateOf(false) }
            var hiddenCalendars by remember { mutableStateOf(emptySet<String>()) }
            var fontScale by remember { mutableStateOf(1f) }
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                Column(Modifier.fillMaxSize()) {
                    CalendarSelectionPanel(
                        collapsedSummary = context.getString(
                            R.string.calendar_filters_summary,
                            if (selectedPerson) 1 else 0,
                            hiddenCalendars.size,
                            context.getString(if (showTasks) R.string.calendar_filter_enabled else R.string.calendar_filter_disabled),
                        ),
                    ) {
                        FilterChip(
                            selected = selectedPerson, onClick = { selectedPerson = !selectedPerson },
                            label = { Text("People: Alex with a long display name") },
                        )
                        CalendarFilterRow(
                            if (hasCalendars) listOf(CalendarEntity("family", "alex", "Family", "#276749", null, false,
                                null, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH)) else emptyList(),
                            hiddenCalendars, MaterialTheme.colorScheme.primary,
                            showTasks, { showTasks = it; CalendarFilterPrefs.setShowTasks(context, it) },
                            { id -> hiddenCalendars = if (id in hiddenCalendars) hiddenCalendars - id else hiddenCalendars + id },
                        )
                    }
                    MonthView(
                        month = YearMonth.of(2026, 10), events = emptyList(),
                        tasks = if (showTasks) listOf(sampleTask()) else emptyList(),
                        calendarsById = emptyMap(), fallbackColor = MaterialTheme.colorScheme.primary,
                        onDateClick = {}, modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { fontScale = if (fontScale == 1f) 1.3f else 1f }) { Text("Larger text") }
                }
            }
        }
        val filter = compose.onNodeWithContentDescription(context.getString(R.string.calendar_show_tasks))
        val calendar = compose.onNodeWithText("Family")
        val person = compose.onNodeWithText("People: Alex with a long display name")
        fun assertCompactRow(withCalendar: Boolean = true) {
            compose.onAllNodesWithText(context.getString(R.string.calendar_filters_tasks)).assertCountEquals(1)
            val taskBounds = filter.assertIsDisplayed().assertHasClickAction().fetchSemanticsNode().boundsInRoot
            assertTrue("Task chip keeps a 48dp semantic target", taskBounds.width >= 48f && taskBounds.height >= 48f)
            assertTrue("Task target stays within the viewport", taskBounds.left >= 0f && taskBounds.right <= width)
            assertTrue("People and task targets do not overlap", person.fetchSemanticsNode().boundsInRoot.bottom <= taskBounds.top)
            if (withCalendar) {
                val calendarBounds = calendar.assertIsDisplayed().assertHasClickAction().fetchSemanticsNode().boundsInRoot
                assertTrue("Calendar chip keeps a 48dp semantic target", calendarBounds.width >= 48f && calendarBounds.height >= 48f)
                assertEquals("Task and first calendar align in one row", taskBounds.center.y, calendarBounds.center.y, 0.5f)
                assertTrue("Task comes first without overlapping the calendar target", taskBounds.right <= calendarBounds.left)
                assertTrue("First calendar stays within the viewport", calendarBounds.right <= width)
            }
            val labels = if (withCalendar) listOf(context.getString(R.string.calendar_filters_tasks), "Family")
                else listOf(context.getString(R.string.calendar_filters_tasks))
            labels.forEach { label ->
                val layouts = mutableListOf<TextLayoutResult>()
                compose.onNodeWithText(label, useUnmergedTree = true)
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                assertTrue("Filter label must not clip: $label", layouts.isNotEmpty() && layouts.none { it.hasVisualOverflow })
            }
        }
        filter.assertIsSelected().assertIsDisplayed()
        compose.onNodeWithText("Wochenplan", substring = true, useUnmergedTree = true).assertIsDisplayed()
        assertCompactRow()
        screenshot("calendar-task-filter", dark, width, height, 1f)
        filter.performClick().assertIsNotSelected()
        compose.onNodeWithText("Wochenplan", substring = true, useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle { assertEquals(false, CalendarFilterPrefs.getShowTasks(context)) }
        filter.performClick().assertIsSelected()
        compose.onNodeWithText("Larger text").performClick()
        filter.assertIsDisplayed().assertIsSelected()
        assertCompactRow()
        screenshot("calendar-task-filter", dark, width, height, 1.3f)
        val hide = context.getString(R.string.calendar_filters_hide)
        val show = context.getString(R.string.calendar_filters_show)
        person.performClick().assertIsSelected()
        calendar.performScrollTo().performClick().assertIsNotSelected()
        for (scale in listOf(1.3f, 1f)) {
            // Reuse the existing density toggle to exercise both text sizes.
            if (scale == 1f) compose.onNodeWithText("Larger text").performClick()
            filter.assertIsDisplayed().assertIsSelected()
            person.assertIsSelected()
            calendar.assertIsNotSelected()
            compose.onNodeWithContentDescription(hide).performClick()
            filter.assertDoesNotExist()
            person.assertDoesNotExist()
            compose.onNodeWithText(
                context.getString(
                    R.string.calendar_filters_summary,
                    1,
                    1,
                    context.getString(R.string.calendar_filter_enabled),
                ),
            ).assertIsDisplayed()
            compose.onNodeWithText("Wochenplan", substring = true, useUnmergedTree = true).assertIsDisplayed()
            screenshot("calendar-filters-collapsed", dark, width, height, scale)
            compose.onNodeWithContentDescription(show).performClick()
            filter.assertIsDisplayed().assertIsSelected()
            person.assertIsSelected()
            calendar.assertIsNotSelected()
            assertCompactRow()
            screenshot("calendar-filters-expanded", dark, width, height, scale)
        }
        compose.runOnIdle { hasCalendars = false }
        for (scale in listOf(1f, 1.3f)) {
            if (scale == 1.3f) compose.onNodeWithText("Larger text").performClick()
            calendar.assertDoesNotExist()
            compose.onNodeWithText(context.getString(R.string.calendar_filters_calendars)).assertDoesNotExist()
            filter.assertIsSelected().performClick().assertIsNotSelected()
            compose.runOnIdle { assertEquals(false, CalendarFilterPrefs.getShowTasks(context)) }
            assertCompactRow(withCalendar = false)
            screenshot("calendar-task-filter-empty", dark, width, height, scale)
            filter.performClick().assertIsSelected()
        }
        context.getSharedPreferences("timeleaf_calendar_filter", 0).edit().clear().commit()
    }

    private fun calendar(dark: Boolean, width: Int, height: Int, fontScale: Float = 1f) {
        val day = LocalDate.of(2026, 10, 20)
        val start = day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant()
        var selected: LocalDate? = null
        content(dark, fontScale) {
            Scaffold(bottomBar = { BottomNavigationBar(rememberNavController(), Screen.Calendar.route) }) { padding ->
                MonthView(
                    month = YearMonth.from(day),
                    events = listOf(Event(
                        id = "lunch", calendarId = "family", createdBy = "alex", title = "Team lunch",
                        description = null, startAt = start, endAt = start.plusSeconds(3600),
                        allDay = false, location = null, recurrenceRule = null,
                        status = EventStatus.CONFIRMED, version = 1, syncedAt = null, isDirty = false,
                    )),
                    tasks = listOf(sampleTask()),
                    calendarsById = emptyMap(),
                    fallbackColor = MaterialTheme.colorScheme.primary,
                    onDateClick = { selected = it },
                    modifier = Modifier.padding(padding),
                )
            }
        }
        compose.onNodeWithText("Team lunch", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription(day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)))
            .assertHasClickAction().performClick()
        compose.runOnIdle { assertEquals("Day selection must preserve the absolute date", day, selected) }
        screenshot("month-calendar", dark, width, height, fontScale)
    }

    private fun screenshot(surface: String, dark: Boolean, width: Int, height: Int, fontScale: Float) {
        compose.waitForIdle()
        lateinit var bitmap: Bitmap
        compose.runOnIdle {
            val view = compose.activity.findViewById<View>(android.R.id.content)
            bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
        }
        assertEquals("Screenshot width", width, bitmap.width)
        assertEquals("Screenshot height", height, bitmap.height)
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        assertTrue("Compose capture must be opaque", pixels.all { (it ushr 24) == 255 })
        val background = pixels.first()
        assertTrue(
            "Compose capture must contain visible UI, not a blank surface",
            pixels.count { it != background } > pixels.size / 100,
        )
        val theme = if (dark) "dark" else "light"
        val output = File("build/reports/design/$surface-${width}x$height-$theme-font$fontScale.png")
        assertTrue("Create screenshot directory", output.parentFile!!.let { it.isDirectory || it.mkdirs() })
        output.outputStream().use { stream ->
            assertTrue("Encode screenshot PNG", bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }

    private fun sampleTask() = Task(
        id = "design-task",
        calendarId = "family",
        createdBy = "alex",
        assignedTo = "alex",
        title = "Wochenplan",
        description = "Essen gemeinsam planen",
        priority = TaskPriority.MEDIUM,
        dueDate = LocalDate.of(2026, 10, 20),
        status = TaskStatus.OPEN,
        version = 1,
    )
}