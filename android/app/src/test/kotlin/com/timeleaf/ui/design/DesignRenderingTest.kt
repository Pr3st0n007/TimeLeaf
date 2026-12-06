package com.timeleaf.ui.design

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.TextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.content.edit
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.core.graphics.set
import androidx.navigation.compose.rememberNavController
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.SessionStoreTestRule
import com.timeleaf.data.preferences.MonthDensity
import com.timeleaf.data.preferences.UserFormatPrefs
import com.timeleaf.data.preferences.UserPreferencesRepository
import com.timeleaf.ui.calendar.EventEditorDialog
import com.timeleaf.ui.UiEntryPoint
import com.timeleaf.ui.uiDeps
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.network.EventAttendeeDto
import com.timeleaf.data.repository.EventDeleteResult
import com.timeleaf.data.repository.EventRepository
import com.timeleaf.data.repository.CalendarOptionsRepository
import com.timeleaf.data.repository.CachedOptions
import com.timeleaf.data.network.PersonDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.ui.calendar.EventComposer
import com.timeleaf.ui.calendar.CreationDraftState
import com.timeleaf.ui.calendar.CreationEntryType
import com.timeleaf.ui.calendar.EventTaskCreationDialog
import com.timeleaf.ui.calendar.CreationTypeSelector
import com.timeleaf.ui.calendar.EventComposerRow
import com.timeleaf.ui.calendar.EventComposerSchedule
import com.timeleaf.ui.calendar.EventComposerDisclosure
import com.timeleaf.ui.calendar.EventComposerDetails
import com.timeleaf.ui.calendar.eventComposerFieldColors
import com.timeleaf.ui.settings.LocalUserPreferences
import com.timeleaf.ui.settings.SettingsScreen
import com.timeleaf.ui.settings.requiredData
import com.timeleaf.ui.shared.AccountAvatarImage
import com.timeleaf.data.auth.ThemeMode
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import com.timeleaf.data.network.EventAttachmentDto
import com.timeleaf.data.attachments.EventAttachmentRepository
import com.timeleaf.domain.model.EventComment
import com.timeleaf.data.db.entity.CalendarEntity
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.EventStatus
import com.timeleaf.domain.model.GermanFederalStates
import com.timeleaf.domain.model.GermanPublicHoliday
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
import com.timeleaf.ui.calendar.DayView
import com.timeleaf.ui.calendar.DayEventsSheet
import com.timeleaf.ui.calendar.formatDayEventAttendeeSummary
import com.timeleaf.ui.calendar.MonthView
import com.timeleaf.ui.calendar.WeekView
import com.timeleaf.ui.calendar.eventsOverlappingWeek
import com.timeleaf.ui.calendar.CalendarFilterRow
import com.timeleaf.ui.calendar.CalendarSelectionPanel
import com.timeleaf.ui.calendar.CalendarFilterPrefs
import com.timeleaf.ui.calendar.CalendarRefreshStatus
import com.timeleaf.ui.calendar.CalendarViewMenu
import com.timeleaf.ui.calendar.CalendarTopBar
import com.timeleaf.ui.calendar.SearchResultRow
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
import com.timeleaf.ui.event.CommentInputBar
import com.timeleaf.ui.event.EventCollaborationDialog
import com.timeleaf.ui.event.EventDetailViewModel
import com.timeleaf.ui.event.EVENT_DELETE_MESSAGE_KEY
import com.timeleaf.ui.event.navigateToCalendarAfterEventDelete
import com.timeleaf.ui.event.ReactionPeopleSheet
import com.timeleaf.ui.event.ReactionFeedback
import com.timeleaf.ui.event.ReactionsBar
import com.timeleaf.ui.event.recurrenceSummary
import java.util.Locale
import com.timeleaf.data.network.EventDto
import com.timeleaf.data.network.EventReactionAggregateDto
import com.timeleaf.data.network.UserDto
import com.timeleaf.data.network.ReactionPeoplePageDto
import com.timeleaf.data.network.ReactionPersonDto
import com.timeleaf.data.network.AddReactionRequest
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.repository.CommentsRepository
import com.timeleaf.data.repository.ReactionsRepository
import com.timeleaf.data.sync.MutationQueue
import com.timeleaf.data.repository.toEntity
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import io.mockk.coEvery
import io.mockk.mockk
import com.timeleaf.ui.widgets.MonthWidgetContent
import com.timeleaf.ui.widgets.MonthWidgetContentPicker
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.time.LocalTime
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DesignRenderingTest {
    @get:Rule(order = 0)
    val sessionStore = SessionStoreTestRule()

    @get:Rule(order = 1)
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
        unmockkStatic("com.timeleaf.ui.UiEntryPointKt")
    }

    @Test
    fun eventComposer360Light() = eventComposer(false, 360, 800, 1f)

    @Test
    fun dayViewRendersEventColorBeforeCalendarAndFallbackColors() {
        val zone = ZoneId.of("UTC")
        val date = LocalDate.now(zone)
        val start = date.atTime(10, 0).atZone(zone).toInstant()
        val event = Event(
            id = "color-event", calendarId = "color-calendar", createdBy = "alex", title = "Color event",
            description = null, startAt = start, endAt = start.plusSeconds(3600), allDay = false,
            location = null, labelColor = "#FF0000", recurrenceRule = null,
            status = EventStatus.CONFIRMED, version = 1, syncedAt = null, isDirty = false,
        )
        val calendar = CalendarEntity("color-calendar", "alex", "Family", "#00FF00", null,
            false, null, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH)
        val displayedEvent = mutableStateOf(event)
        val displayedCalendarColor = mutableStateOf("#00FF00")
        val displayedAttendeeSummary = mutableStateOf<String?>("Alex · Emma (optional)")

        compose.setContent {
            MaterialTheme(colorScheme = androidx.compose.material3.lightColorScheme(surface = androidx.compose.ui.graphics.Color.White)) {
                DayView(
                    currentDate = date,
                    events = listOf(displayedEvent.value),
                    tasks = emptyList(),
                    calendarsById = mapOf("color-calendar" to calendar.copy(color = displayedCalendarColor.value)),
                    fallbackColor = androidx.compose.ui.graphics.Color.Blue,
                    onEventClick = {},
                    attendeeSummaries = displayedAttendeeSummary.value?.let { mapOf(event.id to it) }.orEmpty(),
                )
            }

        }
        fun render(labelColor: String?, calendarColor: String) = compose.runOnIdle {
            displayedEvent.value = event.copy(labelColor = labelColor)
            displayedCalendarColor.value = calendarColor
        }

        render("#FF0000", "#00FF00")
        assertEquals(0xFF00FF00.toInt(), renderedAccentPixel())
        assertEquals(0xFFFF0000.toInt(), renderedAccentCenterPixel())
        assertEquals(0xFFFFFFFF.toInt(), renderedCardSurfacePixel())
        compose.onNodeWithContentDescription("Color event, Family").assertIsDisplayed()
        compose.onNodeWithText("Alex · Emma (optional)").assertIsDisplayed()
        compose.runOnIdle { displayedAttendeeSummary.value = null }
        compose.onAllNodesWithText("Alex · Emma (optional)").assertCountEquals(0)

        render("#FF000080", "#00FF00")
        assertEquals(0xFF00FF00.toInt(), renderedAccentPixel())
        assertEquals(0xFFFF7F7F.toInt(), renderedAccentCenterPixel())
        assertEquals(0xFFFFFFFF.toInt(), renderedCardSurfacePixel())

        render("#00FF0000", "#00FF00")
        assertEquals(0xFF00FF00.toInt(), renderedAccentPixel())
        assertEquals(0xFFFFFFFF.toInt(), renderedAccentCenterPixel())
        assertEquals(0xFFFFFFFF.toInt(), renderedCardSurfacePixel())

        render(null, "#00FF00")
        assertEquals(0xFF00FF00.toInt(), renderedAccentPixel())

        render(null, "invalid")
        assertEquals(0xFF0000FF.toInt(), renderedAccentPixel())
    }

    @Test
    fun searchResultKeepsCalendarAndLabelMarkersSeparate() {
        val dto = EventDto(
            id = "search-color",
            calendarId = "color-calendar",
            createdBy = "alex",
            title = "Search color event",
            description = null,
            startAt = "2026-10-17T10:00:00Z",
            endAt = "2026-10-17T11:00:00Z",
            allDay = false,
            location = null,
            url = null,
            labelColor = "#FF000080",
            recurrenceRule = null,
            recurrenceUntil = null,
            reminderOffsets = emptyList(),
            status = "confirmed",
            version = 1,
            createdAt = "2026-10-01T00:00:00Z",
            updatedAt = "2026-10-01T00:00:00Z",
            visibility = "full",
        )
        content(false, 1f) {
            MaterialTheme {
                SearchResultRow(
                    dto = dto,
                    calendarColor = androidx.compose.ui.graphics.Color(0xFF00FF00),
                    labelColor = androidx.compose.ui.graphics.Color(0x80FF0000),
                    calendarName = "Family",
                    zone = ZoneId.of("UTC"),
                    onClick = {},
                )
            }
        }

        compose.onNodeWithTag("search-calendar-marker-search-color", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("search-label-marker-search-color", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Search color event, Family, Sat, Oct 17, 2026 · 10:00")
            .assertIsDisplayed()
    }

    @Test
    fun eventDetailsKeepCalendarAndExplicitLabelColorsSeparate() {
        val event = mutableStateOf(detailEvent().copy(labelColor = "#FF000080"))
        content(false, 1f) {
            EventDetailContent(
                event = event.value,
                attachments = emptyList(),
                attachmentsLoading = false,
                calendarName = "Family",
                calendarColor = "#00FF00",
            )
        }

        compose.onNodeWithTag("event-detail-label-color").assertIsDisplayed()
        compose.onNodeWithTag("event-detail-calendar-color").assertIsDisplayed()
        compose.runOnIdle { event.value = event.value.copy(labelColor = null) }
        compose.onAllNodesWithTag("event-detail-label-color").assertCountEquals(0)
        compose.onNodeWithTag("event-detail-calendar-color").assertIsDisplayed()
    }

    @Test
    @Suppress("UsePropertyAccessSyntax")
    fun `recurrence plurals use localized singular and plural forms`() {
        val context = compose.activity
        val english = context.resources
        val germanConfig = Configuration(english.configuration).apply {
            setLocales(android.os.LocaleList.forLanguageTags("de"))
        }
        val spanishConfig = Configuration(english.configuration).apply {
            setLocales(android.os.LocaleList.forLanguageTags("es"))
        }
        val german = context.createConfigurationContext(germanConfig).resources
        val spanish = context.createConfigurationContext(spanishConfig).resources

        assertEquals("Daily", english.getQuantityString(R.plurals.event_recurrence_days, 1, 1))
        assertEquals("Every 2 days", english.getQuantityString(R.plurals.event_recurrence_days, 2, 2))
        assertEquals("Täglich", german.getQuantityString(R.plurals.event_recurrence_days, 1, 1))
        assertEquals("Alle 2 Tage", german.getQuantityString(R.plurals.event_recurrence_days, 2, 2))
        assertEquals("Diariamente", spanish.getQuantityString(R.plurals.event_recurrence_days, 1, 1))
        assertEquals("Cada 2 días", spanish.getQuantityString(R.plurals.event_recurrence_days, 2, 2))
    }

    @Test
    fun dayEventAttendeeSummaryShowsNamesAndOptionalityWithoutResponseStatus() {
        val attendees = listOf(
            EventAttendeeDto("required", "event", "alex", "accepted", "Alex", false),
            EventAttendeeDto("optional", "event", "emma", "declined", "Emma", true),
            EventAttendeeDto("hidden-name", "event", "unknown", "pending", " ", true),
        )

        assertEquals("Alex · Emma (optional)", formatDayEventAttendeeSummary(attendees, " (optional)"))
        assertEquals("Alex", formatDayEventAttendeeSummary(attendees.take(1), " (optional)"))
        assertEquals(null, formatDayEventAttendeeSummary(emptyList(), " (optional)"))
    }

    @Test
    fun monthDayEventsSheetRendersAttendeeSummary() {
        val date = LocalDate.of(2026, 10, 17)
        val start = Instant.parse("2026-10-17T10:00:00Z")
        val event = Event(
            id = "sheet-event", calendarId = "calendar", createdBy = "alex", title = "Sheet event",
            description = null, startAt = start, endAt = start.plusSeconds(3600), allDay = false,
            location = null, recurrenceRule = null, status = EventStatus.CONFIRMED,
            version = 1, syncedAt = null, isDirty = false,
        )
        val displayedAttendeeSummary = mutableStateOf<String?>("Alex · Emma (optional)")
        val calendar = CalendarEntity("calendar", "alex", "Family", "#00FF00", null,
            false, null, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH)

        compose.setContent {
            MaterialTheme {
                DayEventsSheet(
                    date = date,
                    events = listOf(event),
                    tasks = emptyList(),
                    calendarsById = mapOf(calendar.id to calendar),
                    fallbackColor = androidx.compose.ui.graphics.Color.Blue,
                    attendeeSummaries = displayedAttendeeSummary.value?.let { mapOf(event.id to it) }.orEmpty(),
                    onDismiss = {},
                    onEventClick = {},
                    onEditEvent = {},
                    onTaskClick = {},
                    onAddEvent = {},
                )
            }
        }

        compose.onNodeWithText("Alex · Emma (optional)").assertIsDisplayed()
        compose.runOnIdle { displayedAttendeeSummary.value = null }
        compose.onAllNodesWithText("Alex · Emma (optional)").assertCountEquals(0)
        compose.onAllNodesWithText("Family").assertCountEquals(0)
    }

    @Test
    fun publicHolidayDayDetails360Light() = publicHolidayDayDetails(false, 360, 800, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun publicHolidayDayDetails360Dark() = publicHolidayDayDetails(true, 360, 800, 1f)

    @Test
    fun publicHolidayDayDetails360LightLargeText() = publicHolidayDayDetails(false, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun publicHolidayDayDetails360DarkLargeText() = publicHolidayDayDetails(true, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun publicHolidayDayDetails480Light() = publicHolidayDayDetails(false, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun publicHolidayDayDetails480Dark() = publicHolidayDayDetails(true, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun publicHolidayDayDetails480LightLargeText() = publicHolidayDayDetails(false, 480, 900, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun publicHolidayDayDetails480DarkLargeText() = publicHolidayDayDetails(true, 480, 900, 1.3f)

    private fun publicHolidayDayDetails(dark: Boolean, width: Int, height: Int, fontScale: Float) {
        val date = LocalDate.of(2026, 10, 31)
        val holiday = GermanPublicHoliday(
            date,
            "Reformationstag",
            setOf("BB", "MV", "SN", "ST", "TH", "HB", "HH", "NI", "SH"),
        )
        val stateNames = GermanFederalStates.all
            .filter { it.code in holiday.applicableStates }
            .joinToString { it.name }

        content(dark, fontScale) {
            DayView(
                currentDate = date,
                events = emptyList(),
                tasks = emptyList(),
                calendarsById = emptyMap(),
                fallbackColor = androidx.compose.ui.graphics.Color.Blue,
                holidays = listOf(holiday),
                onEventClick = {},
            )
        }

        compose.onNodeWithText("Reformationstag").assertIsDisplayed()
        val jurisdiction = compose.activity.getString(R.string.calendar_holiday_applies_in, stateNames)
        compose.onNodeWithText(jurisdiction).assertIsDisplayed()
        screenshot("public-holiday-day-details", dark, width, height, fontScale)
    }

    @Test
    fun dayEventAttendeeLayout360Light() = dayEventAttendeeLayout(false, 360, 800, 1f)

    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    @Test
    fun dayEventAttendeeLayout360Dark() = dayEventAttendeeLayout(true, 360, 800, 1f)

    @Test
    fun dayEventAttendeeLayout360LightLargeText() = dayEventAttendeeLayout(false, 360, 800, 1.3f)

    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    @Test
    fun dayEventAttendeeLayout360DarkLargeText() = dayEventAttendeeLayout(true, 360, 800, 1.3f)

    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    @Test
    fun dayEventAttendeeLayout480Light() = dayEventAttendeeLayout(false, 480, 900, 1f)

    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    @Test
    fun dayEventAttendeeLayout480Dark() = dayEventAttendeeLayout(true, 480, 900, 1f)

    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    @Test
    fun dayEventAttendeeLayout480LightLargeText() = dayEventAttendeeLayout(false, 480, 900, 1.3f)

    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    @Test
    fun dayEventAttendeeLayout480DarkLargeText() = dayEventAttendeeLayout(true, 480, 900, 1.3f)

    private fun dayEventAttendeeLayout(dark: Boolean, width: Int, height: Int, fontScale: Float) {
        val date = LocalDate.of(2026, 10, 17)
        val start = Instant.parse("2026-10-17T10:00:00Z")
        val summary = "Alexandria With An Exceptionally Long Family Name · " +
            "Emmanuel With Another Exceptionally Long Name (optional)"
        val event = Event(
            id = "long-attendee-event", calendarId = "calendar", createdBy = "alex", title = "Planning",
            description = null, startAt = start, endAt = start.plusSeconds(3600), allDay = false,
            location = "Conference room with an unusually long location name", recurrenceRule = null,
            canEdit = true, status = EventStatus.CONFIRMED, version = 1, syncedAt = null, isDirty = false,
        )
        val calendar = CalendarEntity("calendar", "alex", "Family", "#00FF00", null,
            false, null, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH)

        content(dark, fontScale) {
            DayView(
                currentDate = date,
                events = listOf(event),
                tasks = emptyList(),
                calendarsById = mapOf(calendar.id to calendar),
                fallbackColor = androidx.compose.ui.graphics.Color.Blue,
                onEventClick = {},
                onEditEvent = {},
                attendeeSummaries = mapOf(event.id to summary),
            )
        }

        val title = compose.onNodeWithText("Planning", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val attendeeLine = compose.onNodeWithText(summary, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val location = compose.onNodeWithText(event.location!!, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val edit = compose.onNodeWithContentDescription("Edit event").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("Attendee names wrap below the title", attendeeLine.top >= title.bottom)
        assertTrue("Location follows the complete attendee line", location.top >= attendeeLine.bottom)
        assertTrue("Attendee text stays clear of the edit action", attendeeLine.right <= edit.left)
        assertTrue("Location stays clear of the edit action", location.right <= edit.left)
        assertTrue("Long attendee names use multiple lines", attendeeLine.height > 28f)
        screenshot("day-event-attendees", dark, width, height, fontScale)
    }

    private fun renderedAccentPixel(): Int {
        compose.waitForIdle()
        val bounds = compose.onNodeWithTag("event-calendar-color-color-event", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val root = compose.activity.window.decorView
        val bitmap = createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        return bitmap[bounds.left.toInt(), bounds.center.y.toInt()]
    }

    private fun renderedAccentCenterPixel(): Int {
        compose.waitForIdle()
        val bounds = compose.onNodeWithTag("event-label-color-color-event", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val root = compose.activity.window.decorView
        val bitmap = createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        return bitmap[bounds.center.x.toInt(), bounds.center.y.toInt()]
    }

    private fun renderedCardSurfacePixel(): Int {
        compose.waitForIdle()
        val bounds = compose.onNodeWithTag("event-card-color-event", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val root = compose.activity.window.decorView
        val bitmap = createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        return bitmap[bounds.right.toInt() - 8, bounds.top.toInt() + 8]
    }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun eventComposer360Dark() = eventComposer(true, 360, 800, 1f)

    @Test
    fun eventComposer360LightLargeText() = eventComposer(false, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun eventComposer360DarkLargeText() = eventComposer(true, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun eventComposer480Light() = eventComposer(false, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun eventComposer480Dark() = eventComposer(true, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun eventComposer480LightLargeText() = eventComposer(false, 480, 900, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun eventComposer480DarkLargeText() = eventComposer(true, 480, 900, 1.3f)

    /** Exercise the same stateless surface used inside the full-screen editor dialog. */
    private fun eventComposer(dark: Boolean, width: Int, height: Int, fontScale: Float) {
        var saved = 0
        var dismissed = 0
        var datePicks = 0
        var timePicks = 0
        content(dark, fontScale) {
            val fields = eventComposerFieldColors()
            fun contrast(a: androidx.compose.ui.graphics.Color, b: androidx.compose.ui.graphics.Color): Float {
                val first = a.luminance()
                val second = b.luminance()
                return (maxOf(first, second) + 0.05f) / (minOf(first, second) + 0.05f)
            }
            assertTrue("Field text contrast", contrast(fields.unfocusedTextColor, fields.unfocusedContainerColor) >= 4.5f)
            assertTrue("Field label contrast", contrast(fields.unfocusedLabelColor, fields.unfocusedContainerColor) >= 4.5f)
            assertTrue("Focused label contrast", contrast(fields.focusedLabelColor, fields.focusedContainerColor) >= 4.5f)
            assertTrue("Field indicator contrast", contrast(fields.unfocusedIndicatorColor, fields.unfocusedContainerColor) >= 3f)
            assertTrue("Focused indicator contrast", contrast(fields.focusedIndicatorColor, fields.focusedContainerColor) >= 3f)
            var title by remember { mutableStateOf("Family weekend planning with a very long event title") }
            var allDay by remember { mutableStateOf(false) }
            var expanded by remember { mutableStateOf(false) }
            var locationVisible by remember { mutableStateOf(false) }
            var urlVisible by remember { mutableStateOf(false) }
            var descriptionVisible by remember { mutableStateOf(false) }
            var recurrenceVisible by remember { mutableStateOf(false) }
            var filesVisible by remember { mutableStateOf(false) }
            var location by remember { mutableStateOf("") }
            EventComposer(
                isEdit = false, title = title, onTitleChange = { title = it },
                saveEnabled = title.isNotBlank(), busy = false, saveLabel = "Save", error = null,
                onSave = { saved++ }, onDismiss = { dismissed++ },
                onSwitchToTask = {},
            ) {
                EventComposerRow(Icons.Default.CalendarToday) {
                    TextField(
                        value = "Family calendar with a long shared calendar name", onValueChange = {},
                        readOnly = true, label = { Text("Calendar") }, colors = eventComposerFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                HorizontalDivider()
                EventComposerSchedule(
                    allDay, { allDay = it }, "Wed, Oct 21, 2026", "12:00", "Thu, Oct 22, 2026", "13:00",
                    onStartDate = { datePicks++ }, onStartTime = { timePicks++ },
                    onEndDate = { datePicks++ }, onEndTime = { timePicks++ },
                )
                HorizontalDivider()
                EventComposerDisclosure(Icons.Default.People, "Attendees", "2 required · 1 optional", expanded,
                    onClick = { expanded = !expanded })
                if (expanded) Text("Alex with a very long participant name · Required")
                EventComposerDetails(
                    locationVisible, urlVisible, descriptionVisible, recurrenceVisible, filesVisible,
                    onLocation = { locationVisible = true }, onUrl = { urlVisible = true },
                    onDescription = { descriptionVisible = true }, onRecurrence = { recurrenceVisible = true },
                    onFiles = { filesVisible = true },
                )
                if (locationVisible) TextField(value = location, onValueChange = { location = it },
                    label = { Text("Location") }, colors = eventComposerFieldColors(), modifier = Modifier.fillMaxWidth())
                if (urlVisible) Text("URL details")
                if (descriptionVisible) Text("Description details")
                if (recurrenceVisible) Text("Recurrence details")
                if (filesVisible) Text("Files details")
            }
        }
        val save = compose.onNodeWithText("Save").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText("Task").assertIsDisplayed()
        val saveBounds = save.fetchSemanticsNode().boundsInRoot
        assertTrue("Persistent Save target must be at least 48dp", saveBounds.height >= 48f)
        val date = compose.onNodeWithContentDescription("Start date: Wed, Oct 21, 2026")
        val end = compose.onNodeWithContentDescription("End date: Thu, Oct 22, 2026")
        assertTrue("Schedule must precede attendees",
            end.fetchSemanticsNode().positionInRoot.y < compose.onNodeWithText("Attendees").fetchSemanticsNode().positionInRoot.y)
        screenshot("event-composer", dark, width, height, fontScale)
        date.performScrollTo().performClick()
        compose.onNodeWithContentDescription("Start time: 12:00").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, datePicks); assertEquals(1, timePicks) }
        val allDaySwitch = compose.onNodeWithContentDescription("All-day")
        allDaySwitch.performScrollTo().assertIsOff().performClick().assertIsOn()
        compose.onNodeWithContentDescription("Start time: 12:00").assertDoesNotExist()
        compose.onNodeWithContentDescription("End time: 13:00").assertDoesNotExist()
        allDaySwitch.performClick().assertIsOff()
        val attendees = compose.onNodeWithText("Attendees")
        attendees.performScrollTo().performClick()
        attendees.assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription,
                compose.activity.getString(R.string.event_editor_expanded),
            ),
        )
        compose.onNodeWithText("Alex with a very long participant name", substring = true).assertExists()
        attendees.performClick()
        attendees.assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription,
                compose.activity.getString(R.string.event_editor_collapsed),
            ),
        )
        compose.onNodeWithText("Alex with a very long participant name", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Location").performScrollTo().performClick()
        compose.onNodeWithText("Location").performScrollTo().performTextInput("A long location near the botanical gardens")
        val detailActions = listOf(
            "URL" to "URL details",
            "Description" to "Description details",
            compose.activity.getString(R.string.event_recurrence) to "Recurrence details",
            compose.activity.getString(R.string.event_files) to "Files details",
        )
        for ((label, details) in detailActions) {
            val chip = compose.onNodeWithText(label).performScrollTo()
            val bounds = chip.fetchSemanticsNode().boundsInRoot
            assertTrue("Detail chips must stay within the screen", bounds.left >= 0f && bounds.right <= width)
            assertTrue("Detail targets must be at least 48dp", bounds.height >= 48f)
            chip.performClick()
            compose.onNodeWithText(details).assertExists()
        }
        compose.onNodeWithText("A long location near the botanical gardens").assertExists()
        screenshot("event-composer-details", dark, width, height, fontScale)
        save.assertIsDisplayed().performClick()
        assertEquals("Save stays fixed while the form scrolls", saveBounds, save.fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithContentDescription("Close event editor").performClick()
        compose.runOnIdle { assertEquals(1, saved); assertEquals(1, dismissed) }
    }

    @Test
    fun eventEditorPreservesPopulatedDetailsPeopleAndSeriesScopes() {
        mockEventEditorDependencies()
        val start = Instant.parse("2026-10-21T12:00:00Z")
        val event = Event(
            id = "editor-event", calendarId = "family", createdBy = "alex", title = "Existing family event",
            description = "Bring the printed plans", startAt = start, endAt = start.plusSeconds(3600),
            allDay = false, location = "Botanical gardens", url = "https://example.invalid/visit",
            recurrenceRule = "FREQ=WEEKLY;BYDAY=WE", pinned = true,
            status = EventStatus.CONFIRMED, version = 3, syncedAt = null, isDirty = false,
        )
        content(dark = true, fontScale = 1.3f) {
            EventEditorDialog(LocalDate.of(2026, 10, 21), onDismiss = {}, onSaved = {}, existingEvent = event)
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Required (1) · Optional (1)").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Find people").assertDoesNotExist()
        // Populated optional sections must be visible without first choosing a chip.
        for (value in listOf("Botanical gardens", "https://example.invalid/visit", "Bring the printed plans", "Weekly")) {
            compose.onNodeWithText(value).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithText("Files").performScrollTo().performClick()
        compose.onNodeWithText("Add file").performScrollTo().assertIsEnabled()
        compose.onNodeWithText("No files selected").assertExists()
        compose.onNodeWithText("Attendees").performScrollTo().performClick()
        compose.onNodeWithText("Selected (2)").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Alex").assertCountEquals(1)
        compose.onNodeWithContentDescription("Alex is optional").assertIsOff()
        compose.onAllNodesWithText("Morgan with a very long display name").assertCountEquals(1)
        compose.onNodeWithContentDescription("Morgan with a very long display name is optional")
            .performScrollTo().assertIsOn().performClick().assertIsOff()
        compose.onNodeWithText("Required (2) · Optional (0)").assertExists()
        compose.onNodeWithText("No attendees").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Include Alex").assertIsOff()
        compose.onNodeWithText("Selected (2)").assertDoesNotExist()
        compose.onNodeWithText("Add all calendar members").performScrollTo().performClick()
        compose.onNodeWithText("Selected (2)").assertIsDisplayed()
        compose.onNodeWithContentDescription("Morgan with a very long display name is optional").assertIsOff()
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithText("Apply changes to").assertIsDisplayed()
        for (scope in listOf(
            R.string.event_editor_scope_only_this,
            R.string.event_editor_scope_this_and_future,
            R.string.event_editor_scope_complete_series,
        )) {
            compose.onNodeWithText(compose.activity.getString(scope)).assertIsDisplayed()
        }
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Delete event").performScrollTo().performClick()
        compose.onNodeWithText("Delete recurring event").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Existing family event").assertExists()
    }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-mdpi")
    fun eventEditorParticipantSelectionKeepsSelectedPeopleSeparateAndEditable() {
        val people = (1..12).map { index ->
            PersonDto("person-$index", "person-$index", "Person ${index.toString().padStart(2, '0')}", true)
        }
        mockEventEditorDependencies(invitees = people, attendees = emptyList())
        content(dark = false, fontScale = 1.3f) {
            EventEditorDialog(
                initialDate = LocalDate.of(2026, 10, 21),
                onDismiss = {},
                onSaved = {},
            )
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Family calendar").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Loading people…").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("Attendees").performScrollTo().performClick()

        compose.onAllNodesWithText("Person 01", useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithText("Person 05", useUnmergedTree = true).assertCountEquals(1)
        compose.onNodeWithText("Person 06").assertDoesNotExist()
        val actions = compose.onNodeWithText("Add all calendar members").fetchSemanticsNode().boundsInRoot
        val search = compose.onNodeWithText("Find people").fetchSemanticsNode().boundsInRoot
        assertTrue("Grouped actions precede search", actions.bottom <= search.top)
        compose.onNodeWithTag("event_editor_participant_results").assertIsDisplayed()
            .fetchSemanticsNode().boundsInRoot.let { assertTrue("Results are bounded", it.height <= 181f) }

        compose.onNodeWithContentDescription("Include Person 02").performScrollTo().performClick()
        compose.onAllNodesWithText("Person 02").assertCountEquals(1)
        compose.onNodeWithText("Selected (1)").assertIsDisplayed()
        compose.onNodeWithContentDescription("Person 02 is optional").assertIsOff().performClick().assertIsOn()
        compose.onNodeWithContentDescription("Remove Person 02").assertHasClickAction()

        compose.onNodeWithText("Find people").performTextInput("Person 01")
        compose.onNodeWithContentDescription("Include Person 01").performScrollTo().assertIsOff()
        compose.onNodeWithText("Selected (1)").assertIsDisplayed()
        compose.onNodeWithContentDescription("Person 02 is optional").assertIsOn()

        compose.onNodeWithContentDescription("Include Person 01").performClick()
        compose.onAllNodes(hasText("Person 01") and !hasSetTextAction()).assertCountEquals(1)
        compose.onNodeWithText("Find people").performTextReplacement("Person 02")
        compose.onNodeWithContentDescription("Remove Person 02").performClick()
        compose.onNodeWithContentDescription("Include Person 02").assertIsOff().performClick()
        compose.onNodeWithContentDescription("Person 02 is optional").assertIsOff()
        compose.onNodeWithText("All matching people are already selected.").assertIsDisplayed()

        compose.onNodeWithText("No attendees").performScrollTo().performClick()
        compose.onNodeWithText("Selected (2)").assertDoesNotExist()
        compose.onNodeWithContentDescription("Include Person 02").assertIsOff()
        compose.onNodeWithText("Add all calendar members").performScrollTo().performClick()
        compose.onNodeWithText("Selected (12)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("event_editor_selected_participants").fetchSemanticsNode()
            .boundsInRoot.let { assertTrue("Selected people are bounded", it.height <= 193f) }
    }

    @Test
    fun eventEditorCorrectsInvalidCreatePrefillAndKeepsSaveValidation() {
        mockEventEditorDependencies()
        content(dark = false, fontScale = 1f) {
            EventEditorDialog(LocalDate.of(2026, 10, 21), onDismiss = {}, onSaved = {},
                initialStartTime = LocalTime.of(13, 0), initialEndTime = LocalTime.of(12, 0))
        }
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("Title").performTextInput("Schedule validation")
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Family calendar").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Loading people…").fetchSemanticsNodes().isEmpty()
        }
        compose.onNode(hasContentDescription("Start time:", substring = true)).assertExists()
        compose.onNode(hasContentDescription("End time:", substring = true)).assertExists()
        compose.onNodeWithText("1:00 PM").assertIsDisplayed()
        compose.onNodeWithText("2:00 PM").assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsEnabled()
    }

    @Test
    fun eventEditorShowsAndBlocksInvalidStoredRange() {
        mockEventEditorDependencies()
        val start = Instant.parse("2026-10-21T16:30:00Z")
        val event = Event(
            id = "invalid-range", calendarId = "family", createdBy = "alex", title = "Existing invalid event",
            description = null, startAt = start, endAt = Instant.parse("2026-10-21T13:00:00Z"),
            allDay = false, location = null, url = null, recurrenceRule = "FREQ=WEEKLY;BYDAY=WE",
            pinned = false, status = EventStatus.CONFIRMED, version = 3, syncedAt = start, isDirty = false,
            canEdit = true,
        )
        content(dark = false, fontScale = 1f) {
            EventEditorDialog(LocalDate.of(2026, 10, 21), onDismiss = {}, onSaved = {}, existingEvent = event)
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Family calendar").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Loading people…").fetchSemanticsNodes().isEmpty()
        }

        compose.onNodeWithText("End must be after start").assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("1:00 PM").assertIsDisplayed()
    }

    @Test
    fun creationTypeSwitchSeedsDatesOnceAndKeepsThemIndependent() {
        val selectedDay = LocalDate.of(2026, 11, 12)
        val draft = CreationDraftState(selectedDay, CreationEntryType.EVENT)
        draft.title = "Shared title"
        draft.description = "Shared description"
        draft.calendarId = "shared-calendar"

        draft.switchToTask(selectedDay)
        assertEquals(selectedDay, draft.taskDueDate)
        assertEquals("Shared title", draft.title)
        assertEquals("Shared description", draft.description)
        assertEquals("shared-calendar", draft.calendarId)
        draft.taskDueDate = selectedDay.plusDays(2)
        draft.switchToEvent(selectedDay.plusDays(5), draft.taskDueDate)
        assertEquals(selectedDay, draft.eventDate)
        draft.switchToTask(selectedDay.plusDays(4))
        assertEquals(selectedDay.plusDays(2), draft.taskDueDate)

        val taskWithoutDueDate = CreationDraftState(selectedDay, CreationEntryType.TASK)
        taskWithoutDueDate.switchToEvent(selectedDay, null)
        assertEquals(selectedDay, taskWithoutDueDate.eventDate)
        assertEquals(null, taskWithoutDueDate.taskDueDate)
    }

    @Test
    fun eventCreationLoadsCachedDefaultCalendar() = creationLoadsCachedDefaultCalendar(CreationEntryType.EVENT)

    @Test
    fun taskCreationLoadsCachedDefaultCalendar() = creationLoadsCachedDefaultCalendar(CreationEntryType.TASK)

    private fun creationLoadsCachedDefaultCalendar(type: CreationEntryType) {
        val deps = mockEventEditorDependencies()
        every { deps.subtaskRepository() } returns mockk(relaxed = true)
        val options = deps.calendarOptionsRepository()
        val fallbackCalendar = CalendarDto(
            id = "fallback", ownerId = "alex", name = "Fallback", color = "#227766",
            description = null, isDefault = true, createdAt = "2026-10-21T00:00:00Z", updatedAt = "2026-10-21T00:00:00Z",
        )
        val eventCalendar = fallbackCalendar.copy(id = "event-default", name = "Event default", isDefault = false)
        val taskCalendar = fallbackCalendar.copy(id = "task-default", name = "Task default", isDefault = false)
        coEvery { options.calendars() } returns CachedOptions(listOf(fallbackCalendar, eventCalendar, taskCalendar), false)
        coEvery { options.invitees(any()) } returns CachedOptions(emptyList(), false)
        SessionStore.setDefaultCalendarIds(compose.activity, eventCalendar.id, taskCalendar.id)

        content(dark = false, fontScale = 1f) {
            EventTaskCreationDialog(
                initialDate = LocalDate.of(2026, 11, 12), initialType = type,
                onDismiss = {}, onEventSaved = {},
                onTaskSave = { _, _, _, _, _, _, _, _, _, _ -> },
            )
        }
        val expected = if (type == CreationEntryType.EVENT) eventCalendar.name else taskCalendar.name
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText(expected).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Loading people…").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText(expected).assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test
    fun eventTaskCreationSwitchKeepsDraftsInOneDialog() {
        val deps = mockEventEditorDependencies()
        every { deps.subtaskRepository() } returns mockk(relaxed = true)
        content(dark = false, fontScale = 1f) {
            EventTaskCreationDialog(
                initialDate = LocalDate.of(2026, 11, 12),
                initialType = CreationEntryType.EVENT,
                onDismiss = {},
                onEventSaved = {},
                onTaskSave = { _, _, _, _, _, _, _, _, _, _ -> },
            )
        }

        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Family calendar").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Loading people…").fetchSemanticsNodes().isEmpty()
        }
        compose.onAllNodes(isDialog()).assertCountEquals(1)
        compose.onNodeWithText("Title").performTextInput("Shared title")
        compose.onNodeWithText("Description").performClick()
        compose.onNodeWithText("Description").performTextInput("Shared description")
        compose.onNodeWithText("Location").performClick()
        compose.onNodeWithText("Location").performTextInput("Studio")

        compose.onNodeWithText("Task").performClick()
        compose.onAllNodes(isDialog()).assertCountEquals(1)
        compose.onNodeWithText("Shared title").assertIsDisplayed()
        compose.onNodeWithText("Shared description").assertIsDisplayed()
        compose.onNodeWithText("Priority").performScrollTo().performClick()
        compose.onNodeWithText("High").performClick()

        val taskCloseLeft = compose.onNodeWithContentDescription("Close event editor")
            .fetchSemanticsNode().boundsInRoot.left
        val taskTitleLeft = compose.onNodeWithText("New task").fetchSemanticsNode().boundsInRoot.left
        val taskSaveLeft = compose.onNodeWithText("Save").fetchSemanticsNode().boundsInRoot.left
        assertTrue(taskCloseLeft < taskTitleLeft && taskTitleLeft < taskSaveLeft)
        compose.onAllNodesWithText("Cancel").assertCountEquals(0)

        compose.onNodeWithText("Event").performClick()
        compose.onAllNodes(isDialog()).assertCountEquals(1)
        compose.onNodeWithText("Shared title").assertIsDisplayed()
        compose.onNodeWithText("Shared description").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Studio").performScrollTo().assertIsDisplayed()

        compose.onNodeWithText("Task").performClick()
        compose.onAllNodes(isDialog()).assertCountEquals(1)
        compose.onNodeWithText("High").assertIsDisplayed()
        compose.onNodeWithText("Shared title").assertIsDisplayed()
        compose.onNodeWithText("Shared description").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun taskDescriptionRemainsVisibleWhenSwitchingToEventAndBack() {
        val deps = mockEventEditorDependencies()
        every { deps.subtaskRepository() } returns mockk(relaxed = true)
        var savedDescription: String? = null
        content(dark = false, fontScale = 1f) {
            EventTaskCreationDialog(
                initialDate = LocalDate.of(2026, 11, 12),
                initialType = CreationEntryType.TASK,
                onDismiss = {}, onEventSaved = {},
                onTaskSave = { _, description, _, _, _, _, _, _, _, _ -> savedDescription = description },
            )
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Family calendar").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Loading people…").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("Title").performTextInput("Task first")
        compose.onNode(hasText("Description") and hasSetTextAction())
            .performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Description").performTextInput("Task description")
        compose.onNodeWithText("Event").performClick()
        compose.onNodeWithText("Task description").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Task").performClick()
        compose.onNodeWithText("Task description").performScrollTo().assertIsDisplayed()
        compose.onAllNodes(isDialog()).assertCountEquals(1)
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        compose.onNodeWithText("Saving…").assertIsDisplayed().assertIsNotEnabled()
        compose.runOnIdle { assertEquals("Task description", savedDescription) }
    }

    @Test
    fun taskDescriptionStartsVisibleGrowsToSixLinesAndScrollsForLongText() {
        val deps = mockEventEditorDependencies()
        every { deps.subtaskRepository() } returns mockk(relaxed = true)
        var savedDescription: String? = null
        content(dark = false, fontScale = 1.3f) {
            EventTaskCreationDialog(
                initialDate = LocalDate.of(2026, 11, 12),
                initialType = CreationEntryType.TASK,
                onDismiss = {}, onEventSaved = {},
                onTaskSave = { _, description, _, _, _, _, _, _, _, _ -> savedDescription = description },
            )
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Family calendar").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Loading people…").fetchSemanticsNodes().isEmpty()
        }

        val descriptionField = compose.onNode(hasText("Description") and hasSetTextAction())
        descriptionField.performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Title").performTextInput("Optional description")
        compose.onNodeWithText("Save").assertIsEnabled()
        val initialHeight = descriptionField.fetchSemanticsNode().boundsInRoot.height
        val firstSixLines = (1..6).joinToString("\n") { "Description line $it" }
        descriptionField.performTextInput(firstSixLines)
        val sixLineHeight = descriptionField.fetchSemanticsNode().boundsInRoot.height
        assertTrue("Description field should grow beyond its three-line minimum", sixLineHeight > initialHeight)

        val fullDescription = "$firstSixLines\n" + (7..12).joinToString("\n") { "Description line $it" }
        descriptionField.performTextInput("\n" + (7..12).joinToString("\n") { "Description line $it" })
        assertEquals(sixLineHeight, descriptionField.fetchSemanticsNode().boundsInRoot.height, 0.1f)
        descriptionField.assertTextContains(fullDescription)

        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(fullDescription, savedDescription) }
    }

    @Test
    fun whitespaceDescriptionRemainsVisibleFromEvent() = whitespaceDescriptionSwitch(CreationEntryType.EVENT)

    @Test
    fun whitespaceDescriptionRemainsVisibleFromTask() = whitespaceDescriptionSwitch(CreationEntryType.TASK)

    private fun whitespaceDescriptionSwitch(initialType: CreationEntryType) {
        val deps = mockEventEditorDependencies()
        every { deps.subtaskRepository() } returns mockk(relaxed = true)
        content(dark = false, fontScale = 1f) {
            EventTaskCreationDialog(
                initialDate = LocalDate.of(2026, 11, 12), initialType = initialType,
                onDismiss = {}, onEventSaved = {},
                onTaskSave = { _, _, _, _, _, _, _, _, _, _ -> },
            )
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Family calendar").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Loading people…").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("Description").performScrollTo().performClick()
        val description = hasText("Description") and hasSetTextAction()
        compose.onNode(description).performTextInput("   ")
        val otherType = if (initialType == CreationEntryType.EVENT) "Task" else "Event"
        val originalType = if (initialType == CreationEntryType.EVENT) "Event" else "Task"
        compose.onNodeWithText(otherType).performClick()
        compose.onNode(description).performScrollTo().assertIsDisplayed().assertTextContains("   ")
        compose.onNodeWithText(originalType).performClick()
        compose.onNode(description).performScrollTo().assertIsDisplayed().assertTextContains("   ")
    }

    @Test
    fun creationSwitchKeepsUnsavedChangesGuardActive() {
        val deps = mockEventEditorDependencies()
        every { deps.subtaskRepository() } returns mockk(relaxed = true)
        val guard = com.timeleaf.ui.shared.UnsavedChangesGuard()
        var dismissed = false
        content(dark = false, fontScale = 1f) {
            CompositionLocalProvider(com.timeleaf.ui.shared.LocalUnsavedChangesGuard provides guard) {
                EventTaskCreationDialog(
                    initialDate = LocalDate.of(2026, 11, 12), initialType = CreationEntryType.TASK,
                    onDismiss = { dismissed = true }, onEventSaved = {},
                    onTaskSave = { _, _, _, _, _, _, _, _, _, _ -> },
                )
                com.timeleaf.ui.shared.UnsavedChangesGuardDialog(guard)
            }
        }
        compose.onNodeWithText("Title").performTextInput("Unsaved task")
        compose.onNodeWithText("Event").performClick()
        compose.onNodeWithContentDescription("Close event editor").performClick()
        compose.onNodeWithText("Continue editing").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(false, dismissed) }
        compose.onNodeWithText("Unsaved task").assertIsDisplayed()
    }

    @Test
    fun removingEventCustomColorKeepsTheUnsavedChangesGuardActive() {
        val deps = mockEventEditorDependencies()
        every { deps.subtaskRepository() } returns mockk(relaxed = true)
        val guard = com.timeleaf.ui.shared.UnsavedChangesGuard()
        val start = Instant.parse("2026-10-21T12:00:00Z")
        val event = Event(
            id = "colored-event",
            calendarId = "family",
            createdBy = "alex",
            title = "Colored event",
            description = null,
            startAt = start,
            endAt = start.plusSeconds(3600),
            allDay = false,
            location = null,
            url = null,
            labelColor = "#FF0000",
            recurrenceRule = null,
            pinned = false,
            status = EventStatus.CONFIRMED,
            version = 1,
            syncedAt = start,
            isDirty = false,
        )
        content {
            CompositionLocalProvider(com.timeleaf.ui.shared.LocalUnsavedChangesGuard provides guard) {
                EventEditorDialog(
                    initialDate = LocalDate.of(2026, 10, 21),
                    onDismiss = {},
                    onSaved = {},
                    existingEvent = event,
                )
                com.timeleaf.ui.shared.UnsavedChangesGuardDialog(guard)
            }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText(compose.activity.getString(R.string.event_editor_custom_color))
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription(
            compose.activity.getString(R.string.event_editor_custom_color),
        ).performScrollTo().performClick()

        compose.runOnIdle { assertTrue(guard.hasUnsavedChanges) }
        compose.onNodeWithContentDescription(
            compose.activity.getString(R.string.event_editor_close),
        ).performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.unsaved_changes_continue))
            .assertIsDisplayed()
    }

    @Test
    fun accountAvatarRendersImageAndRetainsFallbackForLoadFailure() {
        val model = mutableStateOf<Any?>(createBitmap(4, 4, Bitmap.Config.ARGB_8888))
        content {
            AccountAvatarImage(
                model = model.value,
                displayName = "Sam Rivera",
                size = 32.dp,
                tag = "account_avatar_rendering",
            )
        }

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag("account_avatar_rendering_image", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.runOnIdle { model.value = Any() }
        compose.onNodeWithTag("account_avatar_rendering_initial", useUnmergedTree = true)
            .assert(hasText("S"))
        compose.onNodeWithTag("account_avatar_rendering_image", useUnmergedTree = true)
            .assertDoesNotExist()
    }

    @Test
    fun creationForms360Light() = creationForms(false, 360, 800, 1f)

    @Test
    fun dialogCaptureCompositesAtItsScreenOffsetAndClipsToViewport() {
        val activity = createBitmap(3, 3, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.WHITE)
        }
        val dialog = createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.TRANSPARENT)
            this[1, 1] = android.graphics.Color.RED
            this[3, 3] = android.graphics.Color.BLUE
        }
        compositeDialogCapture(activity, dialog, -1, -1)
        assertEquals(android.graphics.Color.RED, activity[0, 0])
        assertEquals(android.graphics.Color.WHITE, activity[1, 1])
        assertEquals(android.graphics.Color.BLUE, activity[2, 2])

        val insetActivity = createBitmap(3, 3, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.WHITE)
        }
        val insetDialog = createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.TRANSPARENT)
            this[0, 0] = android.graphics.Color.GREEN
        }
        compositeDialogCapture(insetActivity, insetDialog, 1, 1)
        assertEquals(android.graphics.Color.WHITE, insetActivity[0, 0])
        assertEquals(android.graphics.Color.GREEN, insetActivity[1, 1])
        assertEquals(android.graphics.Color.WHITE, insetActivity[2, 2])
    }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun creationForms360Dark() = creationForms(true, 360, 800, 1f)

    @Test
    fun creationForms360LightLargeText() = creationForms(false, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun creationForms360DarkLargeText() = creationForms(true, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun creationForms480Light() = creationForms(false, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun creationForms480Dark() = creationForms(true, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun creationForms480LightLargeText() = creationForms(false, 480, 900, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun creationForms480DarkLargeText() = creationForms(true, 480, 900, 1.3f)

    private fun creationForms(dark: Boolean, width: Int, height: Int, fontScale: Float) {
        val deps = mockEventEditorDependencies()
        every { deps.subtaskRepository() } returns mockk(relaxed = true)
        content(dark, fontScale) {
            EventTaskCreationDialog(
                initialDate = LocalDate.of(2026, 11, 12), initialType = CreationEntryType.EVENT,
                onDismiss = {}, onEventSaved = {},
                onTaskSave = { _, _, _, _, _, _, _, _, _, _ -> },
            )
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Family calendar").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Loading people…").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("Save").assertIsNotEnabled().assertIsDisplayed()
        val eventClose = compose.onNodeWithContentDescription("Close event editor").fetchSemanticsNode().boundsInRoot
        val eventTitle = compose.onNodeWithText("New event").fetchSemanticsNode().boundsInRoot
        val eventSave = compose.onNodeWithText("Save").fetchSemanticsNode().boundsInRoot
        val eventSwitch = compose.onNodeWithText("Task").fetchSemanticsNode().boundsInRoot
        screenshot("creation-event", dark, width, height, fontScale)
        compose.onNodeWithText("Task").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Family calendar").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Loading people…").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("New task").assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsNotEnabled().assertIsDisplayed()
        val taskClose = compose.onNodeWithContentDescription("Close event editor").fetchSemanticsNode().boundsInRoot
        val taskTitle = compose.onNodeWithText("New task").fetchSemanticsNode().boundsInRoot
        val taskSave = compose.onNodeWithText("Save").fetchSemanticsNode().boundsInRoot
        val taskSwitch = compose.onNodeWithText("Task").fetchSemanticsNode().boundsInRoot
        assertEquals(eventClose, taskClose)
        assertEquals(eventTitle.left, taskTitle.left)
        assertEquals(eventTitle.top, taskTitle.top)
        assertEquals(eventSave, taskSave)
        assertEquals(eventSwitch, taskSwitch)
        screenshot("creation-task", dark, width, height, fontScale)
    }

    @Test
    fun eventEditorCreateOffersTaskSwitch() {
        mockEventEditorDependencies()
        var switched = false
        content(dark = false, fontScale = 1f) {
            EventEditorDialog(
                LocalDate.of(2026, 10, 21),
                onDismiss = {},
                onSaved = {},
                onSwitchToTask = { switched = true },
            )
        }

        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Family calendar").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Loading people…").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("Task").assertIsDisplayed()
        compose.onNodeWithText("Task").performClick()
        compose.runOnIdle { assertTrue(switched) }
    }

    @Test
    fun eventEditorCreateRestoresDraftAfterStateRestoration() {
        mockEventEditorDependencies()
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                TimeLeafTheme(darkTheme = false) {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        EventEditorDialog(
                            initialDate = LocalDate.of(2026, 10, 21),
                            onDismiss = {},
                            onSaved = {},
                        )
                    }
                }
            }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Family calendar").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Loading people…").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("Title").performTextInput("Rotation draft")
        compose.onNodeWithText("URL").performScrollTo().performClick()
        val url = compose.onNodeWithText("URL")
        url.performScrollTo().performTextInput("https://example.com/rotation")

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Rotation draft").assertExists()
        compose.onNodeWithText("https://example.com/rotation").assertExists()
    }

    @Test
    fun eventEditorEditRestoresUnsavedChangesAfterStateRestoration() {
        mockEventEditorDependencies()
        val start = Instant.parse("2026-10-21T12:00:00Z")
        val event = Event(
            id = "rotation-edit", calendarId = "family", createdBy = "alex", title = "Saved title",
            description = "Saved description", startAt = start, endAt = start.plusSeconds(3600), allDay = false,
            location = "Saved location", url = null, recurrenceRule = null, pinned = false,
            status = EventStatus.CONFIRMED, version = 3, syncedAt = start, isDirty = false, canEdit = true,
        )
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                TimeLeafTheme(darkTheme = false) {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        EventEditorDialog(
                            initialDate = LocalDate.of(2026, 10, 21),
                            onDismiss = {},
                            onSaved = {},
                            existingEvent = event,
                        )
                    }
                }
            }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Family calendar").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Loading people…").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("Saved title").performTextReplacement("Unsaved rotation edit")

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Unsaved rotation edit").assertExists()
        compose.onNodeWithText("Saved description").assertExists()
    }

    @Test
    fun eventEditorAllDaySwitchRestoresHiddenTimes() {
        mockEventEditorDependencies()
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                TimeLeafTheme(darkTheme = false) {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        EventEditorDialog(
                            initialDate = LocalDate.of(2026, 10, 21),
                            onDismiss = {},
                            onSaved = {},
                        )
                    }
                }
            }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Family calendar").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Loading people…").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithContentDescription("All-day").performClick()

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithContentDescription("All-day").assertIsOn().performClick()
        compose.onNodeWithContentDescription("Start time: 12:00 PM").assertIsDisplayed()
        compose.onNodeWithContentDescription("End time: 1:00 PM").assertIsDisplayed()
    }

    @Test
    fun eventEditorReportsPendingDeleteSeparatelyFromSave() {
        val deps = mockEventEditorDependencies()
        val repository = mockk<EventRepository>(relaxed = true)
        every { deps.eventRepository() } returns repository
        coEvery { repository.deleteEvent("editor-event", any(), any()) } returns EventDeleteResult.PENDING_SYNC
        var saved = 0
        var deleteResult: EventDeleteResult? = null
        content(dark = false, fontScale = 1f) {
            EventEditorDialog(
                initialDate = LocalDate.of(2026, 10, 21),
                onDismiss = {},
                onSaved = { saved++ },
                onDeleted = { deleteResult = it },
                existingEvent = deletionTestEvent(),
            )
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Family calendar").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Loading people…").fetchSemanticsNodes().isEmpty()
        }

        compose.onNodeWithText("Delete event").performScrollTo().performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.waitUntil(10_000) { deleteResult != null }
        compose.runOnIdle {
            assertEquals(EventDeleteResult.PENDING_SYNC, deleteResult)
            assertEquals(0, saved)
        }
    }

    @Test
    fun eventEditorStaysOpenWhenDeleteIsRejected() {
        val deps = mockEventEditorDependencies()
        val repository = mockk<EventRepository>(relaxed = true)
        every { deps.eventRepository() } returns repository
        coEvery { repository.deleteEvent("editor-event", any(), any()) } throws
            IllegalStateException("Event cannot be deleted")
        var saved = 0
        var deleted = false
        content(dark = false, fontScale = 1f) {
            EventEditorDialog(
                initialDate = LocalDate.of(2026, 10, 21),
                onDismiss = {},
                onSaved = { saved++ },
                onDeleted = { deleted = true },
                existingEvent = deletionTestEvent(),
            )
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Family calendar").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Loading people…").fetchSemanticsNodes().isEmpty()
        }

        compose.onNodeWithText("Delete event").performScrollTo().performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Failed to delete event: Something went wrong")
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Delete event").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Failed to delete event: Something went wrong").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(0, saved)
            assertEquals(false, deleted)
        }
    }

    private fun deletionTestEvent(): Event {
        val start = Instant.parse("2026-10-21T12:00:00Z")
        return Event(
            id = "editor-event", calendarId = "family", createdBy = "alex", title = "Delete test",
            description = null, startAt = start, endAt = start.plusSeconds(3600), allDay = false,
            location = null, url = null, recurrenceRule = null, pinned = false,
            status = EventStatus.CONFIRMED, version = 3, syncedAt = start, isDirty = false, canEdit = true,
        )
    }

    @Test
    fun deleteNavigationReturnsToCalendarWithSavedFeedback() {
        lateinit var navController: NavHostController
        content(dark = false, fontScale = 1f) {
            val controller = rememberNavController()
            navController = controller
            NavHost(controller, startDestination = "calendar") {
                composable("calendar") { Text("Calendar destination") }
                composable("event_detail/{eventId}") { Text("Event detail") }
            }
            androidx.compose.runtime.LaunchedEffect(controller) { controller.navigate("event_detail/42") }
        }
        compose.onNodeWithText("Event detail").assertIsDisplayed()

        compose.runOnIdle {
            navigateToCalendarAfterEventDelete(
                navController,
                LocalDate.of(2026, 10, 21),
                "Deletion queued; waiting to sync.",
            )
        }

        compose.onNodeWithText("Calendar destination").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(
                "Deletion queued; waiting to sync.",
                navController.currentBackStackEntry?.savedStateHandle?.get<String>(EVENT_DELETE_MESSAGE_KEY),
            )
        }
    }

    @Test
    fun deleteNavigationFallsBackToCalendarForDirectDetail() {
        lateinit var navController: NavHostController
        content(dark = false, fontScale = 1f) {
            val controller = rememberNavController()
            navController = controller
            NavHost(controller, startDestination = "event_detail/42") {
                composable("event_detail/{eventId}") { Text("Event detail") }
                composable("calendar?date={date}&create={create}") { Text("Calendar fallback") }
            }
        }
        compose.onNodeWithText("Event detail").assertIsDisplayed()

        compose.runOnIdle {
            navigateToCalendarAfterEventDelete(
                navController,
                LocalDate.of(2026, 10, 21),
                "Event deleted.",
            )
        }

        compose.onNodeWithText("Calendar fallback").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(
                "Event deleted.",
                navController.currentBackStackEntry?.savedStateHandle?.get<String>(EVENT_DELETE_MESSAGE_KEY),
            )
        }
    }

    @Test
    fun taskCreationTypeSelectorSwitchesToEvent() {
        var selectedType by mutableStateOf(CreationEntryType.TASK)
        content(dark = false, fontScale = 1f) {
            CreationTypeSelector(selectedType) { selectedType = it }
        }

        compose.onNodeWithText("Event").performClick()
        compose.runOnIdle { assertEquals(CreationEntryType.EVENT, selectedType) }
    }

    @Test
    @Config(qualifiers = "de-rDE-w360dp-h800dp-mdpi")
    fun calendarViewMenuUsesGermanLabelsAndAccessibilityText() {
        var viewMode by mutableStateOf(ViewMode.MONTH)
        content(dark = false, fontScale = 1f) {
            CalendarViewMenu(viewMode) { viewMode = it }
        }

        compose.onNodeWithContentDescription("Kalenderansicht: Monat").performClick()
        compose.onNodeWithText("Monat").assertIsSelected()
        compose.onNodeWithText("Woche").performClick()
        compose.runOnIdle { assertEquals(ViewMode.WEEK, viewMode) }
        compose.onNodeWithText("Tag").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "es-rES-w360dp-h800dp-mdpi")
    fun calendarViewMenuUsesSpanishLabelsAndAccessibilityText() {
        var viewMode by mutableStateOf(ViewMode.DAY)
        content(dark = false, fontScale = 1f) {
            CalendarViewMenu(viewMode) { viewMode = it }
        }

        compose.onNodeWithContentDescription("Vista del calendario: Día").performClick()
        compose.onNodeWithText("Mes").assertIsDisplayed()
        compose.onNodeWithText("Semana").assertIsDisplayed()
        compose.onNodeWithText("Día").assertIsSelected()
    }

    @Test
    @Config(qualifiers = "de-rDE-w360dp-h800dp-mdpi")
    fun creationTypeSelectorGermanLargeTextFitsNarrowScreen() {
        content(dark = false, fontScale = 1.3f) {
            CreationTypeSelector(CreationEntryType.EVENT) {}
        }

        val event = compose.onNodeWithText("Termin").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val task = compose.onNodeWithText("Aufgabe").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("Event label stays within the 360dp viewport", event.left >= 0f && event.right <= 360f)
        assertTrue("Task label stays within the 360dp viewport", task.left >= 0f && task.right <= 360f)
        screenshot("creation-type-selector-de", dark = false, width = 360, height = 800, fontScale = 1.3f)
    }

    @Test
    fun eventEditorCreateStoresUrlWithoutValidation() = eventEditorUrlStorage(false)

    @Test
    fun eventLinksLaunchBrowserWithoutValidation() {
        val context = mockk<Context>()
        val launched = io.mockk.slot<Intent>()
        every { context.startActivity(capture(launched)) } returns Unit
        for ((input, expected) in listOf(
            "https://example.com/path" to "https://example.com/path",
            "HTTP://example.com/path" to "http://example.com/path",
            "  example.com/family gathering  " to "https://example.com/family gathering",
            "example.com:8443/path" to "https://example.com:8443/path",
            "localhost:3000/path" to "https://localhost:3000/path",
            "//example.com/path" to "https://example.com/path",
            "https://" to "https://",
        )) {
            com.timeleaf.ui.event.openEventLink(context, input)
            assertEquals(Intent.ACTION_VIEW, launched.captured.action)
            assertEquals(expected, launched.captured.dataString)
        }
    }

    @Test
    fun eventEditorRecurringEditStoresUrlWithoutValidation() = eventEditorUrlStorage(true)

    private fun eventEditorUrlStorage(edit: Boolean) {
        val deps = mockEventEditorDependencies()
        val create = mockk<com.timeleaf.domain.usecase.CreateEventUseCase>()
        val repository = mockk<EventRepository>(relaxed = true)
        every { deps.createEvent() } returns create
        every { deps.eventRepository() } returns repository
        val createPayload = io.mockk.slot<com.timeleaf.domain.usecase.CreateEventParams>()
        val editPayload = io.mockk.slot<com.timeleaf.data.repository.EventDraft>()
        coEvery { create(capture(createPayload)) } returns "editor-event"
        coEvery { repository.updateEvent(any(), capture(editPayload), any(), any()) } returns "editor-event"
        val start = Instant.parse("2026-10-21T12:00:00Z")
        val event = if (edit) Event(
            id = "editor-event", calendarId = "family", createdBy = "alex", title = "URL validation",
            description = null, startAt = start, endAt = start.plusSeconds(3600),
            allDay = false, location = null, url = null, recurrenceRule = "FREQ=WEEKLY;BYDAY=WE",
            pinned = false, status = EventStatus.CONFIRMED, version = 3, syncedAt = null, isDirty = false,
        ) else null
        var saved = 0
        content(dark = edit, fontScale = 1f) {
            EventEditorDialog(LocalDate.of(2026, 10, 21), onDismiss = {}, onSaved = { saved++ }, existingEvent = event)
        }
        if (!edit) compose.onNodeWithText("Title").performTextInput("URL validation")
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Family calendar").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Loading people…").fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText("URL").performScrollTo().performClick()
        val url = compose.onNodeWithText("URL")
        val input = if (edit) "htps://example.com" else "  example.com/visit?q=family gathering  "
        url.performScrollTo().performTextInput(input)
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        if (edit) {
            compose.onNodeWithText("Apply changes to").assertIsDisplayed()
            compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role,
                Role.RadioButton)).onLast().performClick()
            compose.onAllNodesWithText("Save").onLast().performClick()
        }
        compose.waitUntil(10_000) { saved == 1 }
        compose.runOnIdle {
            assertEquals(input, if (edit) editPayload.captured.url else createPayload.captured.url)
        }
        if (edit) {
            io.mockk.coVerify(exactly = 1) {
                repository.updateEvent("editor-event", any(), com.timeleaf.domain.model.EventEditScope.ALL, null)
            }
        } else {
            io.mockk.coVerify(exactly = 1) { create(any()) }
        }
    }

    private fun mockEventEditorDependencies(
        invitees: List<PersonDto> = listOf(
            PersonDto("alex", "alex", "Alex", true),
            PersonDto("morgan", "morgan", "Morgan with a very long display name", true),
        ),
        attendees: List<EventAttendeeDto> = listOf(
            EventAttendeeDto("a", "editor-event", "alex", displayName = "Alex", isOptional = false),
            EventAttendeeDto("m", "editor-event", "morgan", displayName = "Morgan with a very long display name", isOptional = true),
        ),
    ): UiEntryPoint {
        val api = mockk<TimeLeafApi>()
        val deps = mockk<UiEntryPoint>()
        val repository = mockk<EventRepository>(relaxed = true)
        val optionsRepository = mockk<CalendarOptionsRepository>()
        val offlineRepository = mockk<com.timeleaf.data.repository.OfflineCollaborationRepository>(relaxed = true)
        mockkStatic("com.timeleaf.ui.UiEntryPointKt")
        every { any<Context>().uiDeps() } returns deps
        every { deps.api() } returns api
        every { deps.eventRepository() } returns repository
        every { deps.calendarOptionsRepository() } returns optionsRepository
        every { deps.offlineCollaborationRepository() } returns offlineRepository
        val calendar = CalendarDto(
            id = "family", ownerId = "alex", name = "Family calendar", color = "#227766",
            description = null, isDefault = true, createdAt = "2026-10-21T00:00:00Z", updatedAt = "2026-10-21T00:00:00Z",
        )
        coEvery { optionsRepository.calendars() } returns CachedOptions(listOf(calendar), false)
        coEvery { optionsRepository.invitees("family") } returns CachedOptions(invitees, false)
        coEvery { api.getCalendars() } returns ApiResponse(listOf(calendar), null)
        coEvery { api.getMe() } returns ApiResponse(null, null)
        coEvery { api.getEventInvitees("family") } returns ApiResponse(invitees, null)
        coEvery { api.getEventAttendees("editor-event") } returns ApiResponse(attendees, null)
        coEvery { offlineRepository.people() } coAnswers {
            com.timeleaf.data.repository.OfflineCachedOptions(api.getPeople().requiredData(), false, null)
        }
        coEvery { offlineRepository.eventAttendees(any()) } coAnswers {
            com.timeleaf.data.repository.OfflineCachedOptions(
                api.getEventAttendees(firstArg()).requiredData(),
                false,
                null,
            )
        }
        coEvery { offlineRepository.eventPermissions(any()) } coAnswers {
            com.timeleaf.data.repository.OfflineCachedOptions(
                api.getEventPermissions(firstArg()).requiredData(),
                false,
                null,
            )
        }
        coEvery { offlineRepository.pendingAttendeeMutation(any()) } returns null
        return deps
    }

    @Test
    fun eventComposerBusyAndErrorStates() {
        content(dark = true, fontScale = 1.3f) {
            EventComposer(isEdit = true, title = "Existing event", onTitleChange = {}, saveEnabled = false,
                busy = true, saveLabel = "Uploading files…", error = "Failed to upload. Reconnect and save again.",
                onSave = {}, onDismiss = {}) { Text("Existing details remain visible") }
        }
        compose.onNodeWithText("Uploading files…").assertIsNotEnabled().assertIsDisplayed()
        compose.onNodeWithContentDescription("Close event editor").assertIsNotEnabled()
        compose.onNodeWithText("Failed to upload. Reconnect and save again.").assertIsDisplayed()
        compose.onNodeWithText("Existing details remain visible").assertIsDisplayed()
        screenshot("event-composer-error", true, 360, 800, 1.3f)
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
        var selected by mutableIntStateOf(0)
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
                                            IconButton(onClick = { clicks++ }, modifier = Modifier.size(48.dp).testTag("header-action")) {
                                                Icon(
                                                    if (selected == 0) Icons.Default.Search else Icons.Default.Refresh,
                                                    contentDescription = "Header action",
                                                )
                                            }
                                        }
                                        if (selected == 2) {
                                            TextButton(
                                                onClick = { clicks++ },
                                                modifier = Modifier.heightIn(min = 48.dp).testTag("header-read-all"),
                                            ) {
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
            val layoutSummary = layouts.joinToString {
                "${it.layoutInput.text.text}: lines=${it.lineCount}, size=${it.size}, " +
                    "constraints=${it.layoutInput.constraints}, overflow=${it.hasVisualOverflow}"
            }
            assertTrue("Title must have a measurable layout at $width dp / font $fontScale ($layoutSummary)",
                layouts.isNotEmpty())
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
                assertTrue("Control $tag keeps a 48dp target: $bounds", bounds.width >= 48f && bounds.height >= 48f)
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
                assertTrue("Read-all label must fit on one line", actionLayouts.isNotEmpty() && actionLayouts.all { it.lineCount == 1 })
            }
            screenshot("compact-header-$index", dark, width, height, fontScale)
        }
    }

    @Test
    fun calendarHeader360Light() = calendarHeader(false, 360, 800, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun calendarHeader360Dark() = calendarHeader(true, 360, 800, 1f)

    @Test
    fun calendarHeader360LightLargeText() = calendarHeader(false, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun calendarHeader360DarkLargeText() = calendarHeader(true, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun calendarHeader480Light() = calendarHeader(false, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun calendarHeader480Dark() = calendarHeader(true, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun calendarHeader480LightLargeText() = calendarHeader(false, 480, 900, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun calendarHeader480DarkLargeText() = calendarHeader(true, 480, 900, 1.3f)

    @Test
    @Config(qualifiers = "de-rDE-w360dp-h800dp-mdpi")
    fun calendarHeaderGerman360Light() = calendarHeader(false, 360, 800, 1f)

    @Test
    @Config(qualifiers = "de-rDE-w360dp-h800dp-night-mdpi")
    fun calendarHeaderGerman360Dark() = calendarHeader(true, 360, 800, 1f)

    @Test
    @Config(qualifiers = "de-rDE-w360dp-h800dp-mdpi")
    fun calendarHeaderGerman360LightLargeText() = calendarHeader(false, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "de-rDE-w360dp-h800dp-night-mdpi")
    fun calendarHeaderGerman360DarkLargeText() = calendarHeader(true, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "de-rDE-w480dp-h900dp-mdpi")
    fun calendarHeaderGerman480Light() = calendarHeader(false, 480, 900, 1f)

    @Test
    @Config(qualifiers = "de-rDE-w480dp-h900dp-night-mdpi")
    fun calendarHeaderGerman480Dark() = calendarHeader(true, 480, 900, 1f)

    @Test
    @Config(qualifiers = "de-rDE-w480dp-h900dp-mdpi")
    fun calendarHeaderGerman480LightLargeText() = calendarHeader(false, 480, 900, 1.3f)

    @Test
    @Config(qualifiers = "de-rDE-w480dp-h900dp-night-mdpi")
    fun calendarHeaderGerman480DarkLargeText() = calendarHeader(true, 480, 900, 1.3f)

    @Test
    fun monthWeekdayLabelsUpdateWhenLocaleChanges() {
        var configuration by mutableStateOf(
            Configuration(compose.activity.resources.configuration).apply { setLocale(Locale.ENGLISH) },
        )
        val englishMonday = java.time.DayOfWeek.MONDAY.getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH)
        val germanMonday = java.time.DayOfWeek.MONDAY.getDisplayName(java.time.format.TextStyle.SHORT, Locale.GERMAN)

        content(dark = false, fontScale = 1f) {
            CompositionLocalProvider(LocalConfiguration provides configuration) {
                MonthView(
                    month = YearMonth.of(2026, 9),
                    events = emptyList(),
                    tasks = emptyList(),
                    calendarsById = emptyMap(),
                    fallbackColor = MaterialTheme.colorScheme.primary,
                    onDateClick = {},
                )
            }
        }

        compose.onNodeWithText(englishMonday).assertIsDisplayed()
        compose.runOnIdle {
            configuration = Configuration(configuration).apply { setLocale(Locale.GERMAN) }
        }
        compose.onNodeWithText(germanMonday).assertIsDisplayed()
        compose.onNodeWithText(englishMonday).assertDoesNotExist()
    }

    private fun calendarHeader(dark: Boolean, width: Int, height: Int, fontScale: Float) {
        var date by mutableStateOf(LocalDate.of(2026, 9, 20))
        var mode by mutableStateOf(ViewMode.MONTH)
        val clicks = mutableListOf<String>()
        val locale = compose.activity.resources.configuration.locales[0]
        fun viewModeLabel(mode: ViewMode) = compose.activity.getString(
            when (mode) {
                ViewMode.MONTH -> R.string.calendar_view_month
                ViewMode.WEEK -> R.string.calendar_view_week
                ViewMode.DAY -> R.string.calendar_view_day
            },
        )
        lateinit var measurer: TextMeasurer
        lateinit var titleStyle: TextStyle
        content(dark, fontScale) {
            measurer = rememberTextMeasurer()
            titleStyle = MaterialTheme.typography.titleLarge
            Scaffold(
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                topBar = {
                    CalendarTopBar(
                        selectedDate = date,
                        viewMode = mode,
                        onChooseMonthYear = { clicks += "picker" },
                        onToday = { clicks += "Today" },
                        onPrevious = { clicks += "Previous" },
                        onNext = { clicks += "Next" },
                        onViewModeChange = { mode = it },
                        onSearch = { clicks += "Search events" },
                        modifier = Modifier.testTag("calendar-header"),
                    )
                },
            ) { padding ->
                Box(Modifier.padding(padding).fillMaxSize().testTag("calendar-header-content")) {
                    MonthView(
                        month = YearMonth.from(date), events = emptyList(), tasks = emptyList(),
                        calendarsById = emptyMap(), fallbackColor = MaterialTheme.colorScheme.primary,
                        onDateClick = {}, modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        fun assertSingleRow() {
            val fullDate = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale))
            val header = compose.onNodeWithTag("calendar-header").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val picker = compose.onNode(
                hasAnyAncestor(hasTestTag("calendar-header")) and hasContentDescription(fullDate),
            ).assertIsDisplayed().assertHasClickAction()
            val pickerBounds = picker.fetchSemanticsNode().boundsInRoot
            val fullMonth = date.month.getDisplayName(java.time.format.TextStyle.FULL_STANDALONE, locale)
            val shortMonth = date.month.getDisplayName(java.time.format.TextStyle.SHORT_STANDALONE, locale)
            val fullMonthFits = measurer.measure(fullMonth, titleStyle, softWrap = false).size.width <= pickerBounds.width
            val displayedMonth = if (fullMonthFits) fullMonth else shortMonth
            compose.onNodeWithText(displayedMonth, useUnmergedTree = true).assertIsDisplayed()
            if (width == 480) assertTrue("Wide toolbar retains the full localized month", fullMonthFits)
            assertEquals("All remaining width belongs to the date, not padding or hidden targets",
                width - 8f - 5 * 48f, pickerBounds.width, 0.5f)
            val texts = compose.onAllNodes(
                hasAnyAncestor(hasTestTag("calendar-header")) and
                    hasAnyAncestor(hasContentDescription(fullDate)) and
                    SemanticsMatcher.keyIsDefined(SemanticsProperties.Text),
                useUnmergedTree = true,
            )
            texts.assertCountEquals(2)
            texts.fetchSemanticsNodes().indices.forEach { index ->
                val text = texts[index].assertIsDisplayed()
                val layouts = mutableListOf<TextLayoutResult>()
                text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val layoutSummary = layouts.joinToString {
                    "${it.layoutInput.text.text}: lines=${it.lineCount}, size=${it.size}, " +
                        "constraints=${it.layoutInput.constraints}, overflow=${it.hasVisualOverflow}"
                }
                val textBounds = text.fetchSemanticsNode().boundsInRoot
                assertTrue("Date text must not overflow at $width dp / font $fontScale / $locale / $mode " +
                    "(picker=$pickerBounds, text=$textBounds, $layoutSummary)",
                    layouts.isNotEmpty() && layouts.all { it.lineCount == 1 })
                val bounds = text.fetchSemanticsNode().boundsInRoot
                assertTrue("Date text stays inside its target",
                    bounds.left >= pickerBounds.left && bounds.right <= pickerBounds.right &&
                        bounds.top >= pickerBounds.top && bounds.bottom <= pickerBounds.bottom)
            }
            val targets = listOf(
                compose.onNodeWithContentDescription(compose.activity.getString(R.string.calendar_today)), picker,
                compose.onNodeWithContentDescription(compose.activity.getString(R.string.calendar_previous)),
                compose.onNodeWithContentDescription(compose.activity.getString(R.string.calendar_next)),
                compose.onNodeWithContentDescription(
                    compose.activity.getString(R.string.calendar_view_menu_description, viewModeLabel(mode)),
                ),
                compose.onNodeWithContentDescription(compose.activity.getString(R.string.calendar_search_events)),
            )
            var previousRight = header.left
            targets.forEach { target ->
                val bounds = target.assertIsDisplayed().assertHasClickAction().fetchSemanticsNode().boundsInRoot
                assertTrue("All controls and the picker keep 48dp targets", bounds.width >= 48f && bounds.height >= 48f)
                assertTrue("Controls and date must not overlap", bounds.left >= previousRight)
                assertEquals("Every target shares one vertical center", header.center.y, bounds.center.y, 0.5f)
                assertTrue("Targets remain inside the header",
                    bounds.right <= header.right && bounds.top >= header.top && bounds.bottom <= header.bottom)
                previousRight = bounds.right
            }
            assertEquals("Only date typography or a 48dp target determines row height",
                maxOf(48f, pickerBounds.height), header.height, 0.5f)
            assertEquals("Content starts immediately below the single toolbar", header.bottom,
                compose.onNodeWithTag("calendar-header-content").fetchSemanticsNode().boundsInRoot.top, 0.5f)
        }
        for (month in listOf(9, 10, 11, 12)) {
            compose.runOnIdle { date = LocalDate.of(2026, month, 20) }
            assertSingleRow()
            val fullDate = date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale))
            compose.onNode(
                hasAnyAncestor(hasTestTag("calendar-header")) and hasContentDescription(fullDate),
            ).performClick()
            for (description in listOf(
                R.string.calendar_today,
                R.string.calendar_previous,
                R.string.calendar_next,
                R.string.calendar_search_events,
            ).map(compose.activity::getString)) {
                compose.onNodeWithContentDescription(description).performClick()
            }
            compose.runOnIdle {
                assertEquals(listOf("picker", "Today", "Previous", "Next", "Search events"), clicks)
                clicks.clear()
                assertEquals("Header callbacks do not mutate the supplied date", LocalDate.of(2026, month, 20), date)
            }
            screenshot("calendar-header-${locale.language}-$month-month", dark, width, height, fontScale)
            for (nextMode in listOf(ViewMode.WEEK, ViewMode.DAY, ViewMode.MONTH)) {
                compose.onNodeWithContentDescription(
                    compose.activity.getString(R.string.calendar_view_menu_description, viewModeLabel(mode)),
                ).performClick()
                compose.onNodeWithText(viewModeLabel(nextMode))
                    .assertIsDisplayed().performClick()
                compose.runOnIdle { assertEquals(nextMode, mode) }
                assertSingleRow()
                screenshot("calendar-header-${locale.language}-$month-${nextMode.name.lowercase()}", dark, width, height, fontScale)
            }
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
        compose.onNode(hasText("Daily") and hasClickAction()).performClick()
        compose.onAllNodesWithText("Daily").onFirst().assertIsDisplayed()
        compose.onNodeWithText("After").assertIsSelected()
        compose.runOnIdle { assertEquals("FREQ=DAILY;INTERVAL=2;COUNT=7", currentRule) }
    }

    @Test
    fun compactLightCalendar() = calendar(dark = false, width = 360, height = 800)

    @Test
    fun compactLightEventDetails() = eventDetails(false, 360, 800, 1f, false)

    @Test
    fun compactLightEventDetailsLargeText() = eventDetails(false, 360, 800, 1.3f, true)

    @Test
    fun attendeeInitialFitsAtLargeFontScales() {
        var fontScale by mutableFloatStateOf(1f)
        val attendee = EventAttendeeDto("attendee-1", "event", "person-1", "pending", "Alexandra", false)
        content {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                EventDetailContent(
                    event = detailEvent().copy(
                        title = "Event", description = null, location = null, url = null, recurrenceRule = null,
                    ),
                    attachments = emptyList(),
                    attachmentsLoading = false,
                    attendees = listOf(attendee),
                    manageablePeople = setOf("person-1"),
                )
            }
        }
        for (scale in listOf(1f, 1.3f, 2f)) {
            compose.runOnIdle { fontScale = scale }
            detailNode(hasTestTag("attendee_person-1"))
            val avatar = compose.onNodeWithTag("attendee_avatar_person-1", useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val initial = compose.onNode(
                hasText("A") and hasAnyAncestor(hasTestTag("attendee_avatar_person-1")),
                useUnmergedTree = true,
            ).assertIsDisplayed()
            val layouts = mutableListOf<TextLayoutResult>()
            initial.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertTrue("Participant initial must not clip at font scale $scale",
                layouts.isNotEmpty() && layouts.all { detailTextFits(it) })
            val initialBounds = initial.fetchSemanticsNode().boundsInRoot
            assertTrue("Participant initial stays within its avatar",
                initialBounds.left >= avatar.left && initialBounds.right <= avatar.right &&
                    initialBounds.top >= avatar.top && initialBounds.bottom <= avatar.bottom)
            if (scale <= 1.3f) assertEquals(28f, avatar.width, 0.1f)
            else assertTrue("Avatar grows for larger text", avatar.width > 28f)
            assertEquals(avatar.width, avatar.height, 0.1f)
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun compactDarkEventDetails() = eventDetails(true, 360, 800, 1f, true)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun compactDarkEventDetailsLargeText() = eventDetails(true, 360, 800, 1.3f, false)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun largeLightEventDetails() = eventDetails(false, 480, 900, 1f, true)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun largeLightEventDetailsLargeText() = eventDetails(false, 480, 900, 1.3f, false)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun largeDarkEventDetails() = eventDetails(true, 480, 900, 1f, false)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun largeDarkEventDetailsLargeText() = eventDetails(true, 480, 900, 1.3f, true)

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h720dp-mdpi")
    fun reactionChipsKeepCompactVisualsAndSeparateTargets() =
        reactionChips(false, 320, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w320dp-h720dp-night-mdpi")
    fun reactionChipsStayReadableAtLargeTextInDarkMode() =
        reactionChips(true, 320, 1.3f)

    @Test
    fun compactLightCalendarNameUsesAtMostTwoLines() =
        eventCalendarNameLines(false, 360, 800, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun compactDarkCalendarNameUsesAtMostTwoLinesAtLargeText() =
        eventCalendarNameLines(true, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun largeDarkCalendarNameUsesAtMostTwoLines() =
        eventCalendarNameLines(true, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun largeLightCalendarNameUsesAtMostTwoLinesAtLargeText() =
        eventCalendarNameLines(false, 480, 900, 1.3f)

    private fun detailEvent(allDay: Boolean = false) = Event(
        id = "event", calendarId = "calendar-id-not-a-name", createdBy = "alex",
        title = "Family weekend with a very long event title that needs room to wrap",
        description = "Meet at the entrance. Bring lunch and comfortable shoes. ".repeat(8),
        startAt = Instant.parse(if (allDay) "2026-10-20T00:00:00Z" else "2026-10-20T01:00:00Z"),
        endAt = Instant.parse(if (allDay) "2026-10-23T00:00:00Z" else "2026-10-22T18:00:00Z"),
        allDay = allDay, location = "Botanical garden, main entrance",
        url = "https://example.invalid/weekend/meeting-information",
        recurrenceRule = "FREQ=WEEKLY;INTERVAL=2;BYDAY=TU,TH;COUNT=10",
        reminderOffsets = listOf(0, 60, 1440), status = EventStatus.TENTATIVE,
        version = 1, syncedAt = null, isDirty = true, canEdit = false,
    )

    private fun detailFile() = EventAttachmentDto(
        "file", "event", "alex", "Weekend itinerary and meeting points.pdf", "application/pdf", 4096,
        null, "2026-10-18T09:00:00Z",
    )

    private fun eventDetails(dark: Boolean, width: Int, height: Int, fontScale: Float, allDay: Boolean) {
        val event = detailEvent(allDay)
        var participation = 0
        var eventRetries = 0
        var reminders = 0
        var openedLocation: String? = null
        var openedLink: String? = null
        var openedFile: String? = null
        var response: Pair<String, String>? = null
        var reaction: Pair<String?, String>? = null
        var people: Pair<String?, String>? = null
        val statuses = listOf("pending", "accepted", "tentative", "declined")
        val attendees = (1..7).map { index -> EventAttendeeDto("attendee-$index", "event", "person-$index",
            statuses[(index - 1) % statuses.size], if (index == 1) "Alexandra with a longer family name" else "Participant $index", index == 1) }
        val aggregates = listOf(ReactionsRepository.Aggregate("👍", 2, true, listOf("sam", "alex")))
        val comment = EventComment("comment", "event", "sam", "See you at the entrance!",
            Instant.parse("2026-10-18T09:00:00Z"), Instant.parse("2026-10-18T09:00:00Z"))
        val ownComment = EventComment(
            "own-comment",
            "event",
            "alex",
            "I will bring the detailed map and a backup copy for everyone joining later.",
            Instant.parse("2026-10-18T09:01:00Z"),
            Instant.parse("2026-10-18T09:02:00Z"),
        )
        val unnamedComment = EventComment("unnamed-comment", "event", "unknown-user", "See you there.",
            Instant.parse("2026-10-18T09:02:00Z"), Instant.parse("2026-10-18T09:02:00Z"))
        val authorNames = mutableStateOf(mapOf("sam" to "Sam Rivera", "alex" to "Lee Parker"))
        fun avatarFile(name: String, color: Int) = File(compose.activity.cacheDir, "$name.jpg").apply {
            outputStream().use { stream ->
                createBitmap(4, 4, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
                    .compress(Bitmap.CompressFormat.JPEG, 90, stream)
            }
        }
        val authorAvatarUrls = mapOf(
            "sam" to avatarFile("comment-sam", android.graphics.Color.BLUE).toURI().toString(),
            "alex" to avatarFile("comment-alex", android.graphics.Color.GREEN).toURI().toString(),
        )
        content(dark, fontScale) {
            CompositionLocalProvider(LocalUserPreferences provides UserFormatPrefs.DEFAULT.copy(
                dateFormat = "iso", timeFormat = "h12", timezone = "America/Los_Angeles")) {
                EventDetailContent(
                    event = event, offline = true, onRetryEvent = { eventRetries++ },
                    attachments = listOf(detailFile()), attachmentsLoading = false,
                    comments = listOf(comment, ownComment, unnamedComment), calendarName = "Family calendar",
                    currentUserId = "alex", attendees = attendees, attendeesCached = true,
                    manageablePeople = setOf("person-1"),
                    commentAuthorNames = authorNames.value,
                    commentAuthorAvatarUrls = authorAvatarUrls,
                    onRespond = { personId, status -> response = personId to status },
                    commentReactions = mapOf(
                        comment.id to ReactionsRepository.State(
                            aggregates = listOf("👍", "❤️", "😂", "😮", "😢", "🎉", "🙏", "🔥")
                                .mapIndexed { index, emoji ->
                                    ReactionsRepository.Aggregate(emoji, if (index == 0) 2 else 1, index == 0, listOf("sam"))
                                },
                        ),
                        ownComment.id to ReactionsRepository.State(),
                    ),
                    onToggleCommentReaction = { commentId, emoji -> reaction = commentId to emoji },
                    onShowReactionPeople = { commentId, emoji -> people = commentId to emoji },
                    onOpenCollaboration = { participation++ }, onOpenReminders = { reminders++ },
                    onOpenLocation = { openedLocation = it }, onOpenLink = { openedLink = it },
                    onOpenAttachment = { openedFile = it.id },
                    eventActions = { Box(Modifier.testTag("event_reactions_test")) {
                        ReactionsBar(aggregates, true, onToggle = { reaction = null to it }, onShowPeople = { people = null to it })
                    } },
                )
            }
        }
        val title = compose.onNodeWithTag("event_detail_heading").assertIsDisplayed()
        compose.onNodeWithTag("event_cancelled").assertDoesNotExist()
        compose.onNodeWithText(compose.activity.getString(R.string.event_detail_status, "Tentative")).assertDoesNotExist()
        val titleLayouts = mutableListOf<TextLayoutResult>()
        title.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(titleLayouts) }
        assertTrue("Long title wraps without clipping", titleLayouts.isNotEmpty() && titleLayouts.all { it.lineCount > 1 && !it.hasVisualOverflow })
        val start = compose.onNodeWithTag("event_schedule_start").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val end = compose.onNodeWithTag("event_schedule_end").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("Start/end blocks must not overlap", start.right <= end.left)
        assertTrue("Schedule stays inside the viewport", start.left >= 0 && end.right <= width)
        compose.onNodeWithText(if (allDay) "2026-10-20" else "2026-10-19").assertIsDisplayed()
        compose.onNodeWithText("2026-10-22").assertIsDisplayed()
        if (allDay) {
            compose.onNodeWithText("2026-10-23").assertDoesNotExist()
            compose.onAllNodesWithText(compose.activity.getString(R.string.event_all_day)).assertCountEquals(1)
        } else {
            compose.onNodeWithText("6:00 PM").assertIsDisplayed()
            compose.onNodeWithText("11:00 AM").assertIsDisplayed()
            compose.onNodeWithText("America/Los_Angeles").assertIsDisplayed()
        }
        assertDetailTextFits(width)
        // Capture the opening surface BEFORE scrolling into metadata/discussion.
        screenshot("event-details-top", dark, width, height, fontScale)
        val offlineNotice = compose.activity.getString(R.string.event_offline)
        detailNode(hasText(offlineNotice)).assertIsDisplayed()
        compose.onAllNodesWithText(offlineNotice).assertCountEquals(1)
        detailNode(hasText(compose.activity.getString(R.string.event_file_retry))).performClick()
        compose.runOnIdle { assertEquals(1, eventRetries) }
        detailNode(hasText(compose.activity.getString(R.string.event_read_only))).assertIsDisplayed()
        detailNode(hasText(compose.activity.getString(R.string.event_pending))).assertIsDisplayed()
        detailNode(hasText("Family calendar")).assertIsDisplayed()
        compose.onNodeWithText(event.calendarId).assertDoesNotExist()
        listOf("event_detail_reminders", "event_detail_participation").forEach { tag ->
            val action = detailNode(hasTestTag(tag)).assertIsDisplayed().assertHasClickAction()
            val bounds = action.fetchSemanticsNode().boundsInRoot
            assertTrue("Metadata action needs a 48dp target", bounds.height >= 48f)
            assertDetailTextFits(width)
            action.performClick()
        }
        compose.runOnIdle { assertEquals(1, participation); assertEquals(1, reminders) }
        screenshot("event-details-metadata", dark, width, height, fontScale)
        detailNode(hasTestTag("attendee_person-1")).assertIsDisplayed()
        val attendeeHeader = detailNode(hasTestTag("event_attendees"))
        val attendeeHeading = compose.onNode(
            hasText(compose.activity.getString(R.string.event_attendees)) and
                hasAnyAncestor(hasTestTag("event_attendees")),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        val manageAttendees = compose.onNode(
            hasContentDescription(compose.activity.getString(R.string.event_attendees_manage)) and
                hasAnyAncestor(hasTestTag("event_attendees")),
        ).assertIsDisplayed().assertHasClickAction()
        val attendeeHeadingBounds = attendeeHeading.fetchSemanticsNode().boundsInRoot
        val manageAttendeesBounds = manageAttendees.fetchSemanticsNode().boundsInRoot
        val attendeeHeadingLayouts = mutableListOf<TextLayoutResult>()
        attendeeHeading.performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
            it(attendeeHeadingLayouts)
        }
        assertTrue(
            "Attendee heading stays on one line without clipping at width $width and font scale $fontScale",
            attendeeHeadingLayouts.isNotEmpty() &&
                attendeeHeadingLayouts.all { it.lineCount == 1 && detailTextFits(it) },
        )
        assertTrue("Attendee heading and edit action share the header row",
            attendeeHeadingBounds.right <= manageAttendeesBounds.left &&
                attendeeHeadingBounds.top < manageAttendeesBounds.bottom &&
                attendeeHeadingBounds.bottom > manageAttendeesBounds.top)
        assertTrue("Attendee header remains within the viewport",
            attendeeHeadingBounds.left >= attendeeHeader.fetchSemanticsNode().boundsInRoot.left &&
                manageAttendeesBounds.right <= attendeeHeader.fetchSemanticsNode().boundsInRoot.right)
        compose.onAllNodesWithText(compose.activity.getString(R.string.offline_cached_data))
            .assertCountEquals(0)
        manageAttendees.performClick()
        compose.runOnIdle { assertEquals(2, participation) }
        val editableResponse = detailNode(hasTestTag("attendee_response_person-1")).assertHasClickAction()
        assertTrue("Editable response target is at least 48dp high", editableResponse.fetchSemanticsNode().boundsInRoot.height >= 48f)
        val name = compose.onNodeWithTag("attendee_name_person-1", useUnmergedTree = true)
        val nameBounds = name.fetchSemanticsNode().boundsInRoot
        val responseBounds = editableResponse.fetchSemanticsNode().boundsInRoot
        val responseLabel = compose.onNodeWithTag("attendee_response_label_person-1", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue("Response stays aligned directly below the name at every width", responseLabel.top >= nameBounds.bottom)
        assertTrue("Editable response is the whole participant row", responseBounds.left <= nameBounds.left)
        assertTrue("Response remains within the viewport", responseBounds.right <= width)
        val avatar = compose.onNodeWithTag("attendee_avatar_person-1", useUnmergedTree = true)
            .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("Participant initials are compact", avatar.width <= 28f)
        name.assert(hasText(attendees.first().displayName!!))
        listOf(
            R.string.event_rsvp_pending,
            R.string.event_rsvp_accepted,
            R.string.event_status_tentative,
            R.string.event_rsvp_declined,
        ).forEachIndexed { index, label ->
            detailNode(hasTestTag("attendee_person-${index + 1}"))
            compose.onNodeWithTag("attendee_response_label_person-${index + 1}", useUnmergedTree = true)
                .assertIsDisplayed()
                .assert(hasText(compose.activity.getString(label)))
        }
        compose.onNodeWithTag("attendee_response_person-2").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
        val optionalLabel = " · ${compose.activity.getString(R.string.event_optional)}"
        detailNode(hasTestTag("attendee_response_person-1")).assert(hasText(optionalLabel))
        compose.onNode(
            hasText(optionalLabel) and hasAnyAncestor(hasTestTag("attendee_person-1")),
            useUnmergedTree = true,
        ).assertIsDisplayed()
        assertDetailTextFits(width)
        screenshot("event-details-attendees", dark, width, height, fontScale)
        detailNode(hasTestTag("attendee_response_person-1")).performClick()
        compose.onNode(hasText(compose.activity.getString(R.string.event_rsvp_accepted)) and hasClickAction()).performClick()
        compose.runOnIdle { assertEquals("person-1" to "accepted", response) }
        compose.onNodeWithTag("attendee_person-7").assertDoesNotExist()
        detailNode(hasText(compose.activity.getString(R.string.event_attendees_all, 7))).performClick()
        detailNode(hasTestTag("attendee_person-7")).assertIsDisplayed()
        detailNode(hasText(compose.activity.getString(R.string.event_attendees_less))).performClick()
        compose.onNodeWithTag("attendee_person-7").assertDoesNotExist()
        detailNode(hasTestTag("event_detail_recurrence")).assertIsDisplayed()
        compose.onNodeWithText(event.recurrenceRule!!, substring = true).assertDoesNotExist()
        compose.onNodeWithText(
            compose.activity.resources.getQuantityString(R.plurals.event_recurrence_weeks, 2, 2),
            substring = true,
        ).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.resources.getQuantityString(R.plurals.event_recurrence_occurrences, 10, 10), substring = true).assertIsDisplayed()
        detailNode(hasTestTag("event_detail_location")).performClick()
        detailNode(hasTestTag("event_detail_description")).assertIsDisplayed()
        val descriptionLayouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag("event_detail_description").performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(descriptionLayouts) }
        assertTrue("Entire description remains laid out, not ellipsized", descriptionLayouts.isNotEmpty() && descriptionLayouts.all { detailTextFits(it) })
        detailNode(hasTestTag("event_detail_link")).performClick()
        detailNode(hasText(detailFile().originalName)).assertHasClickAction().performClick()
        compose.runOnIdle {
            assertEquals(event.location, openedLocation)
            assertEquals(event.url, openedLink)
            assertEquals("file", openedFile)
        }
        detailNode(hasTestTag("event_reactions_test")).assertIsDisplayed()
        detailNode(hasText(compose.activity.getString(R.string.event_detail_section_reactions))).assertIsDisplayed()
        detailNode(hasTestTag("reaction_chip_👍")).assertIsSelected().performClick()
        compose.runOnIdle { assertEquals(null to "👍", reaction) }
        compose.onNodeWithTag("reaction_count_👍", useUnmergedTree = true)
            .performTouchInput { click(Offset(visibleSize.width - 1f, visibleSize.height / 2f)) }
        compose.runOnIdle { assertEquals(null to "👍", reaction); assertEquals(null, people) }
        assertReactionTargetsAndLongPress("", width, fontScale)
        compose.runOnIdle {
            assertEquals(null to "👍", people)
            assertEquals(null to "👍", reaction)
            // The later comment tap must not reuse the event long-press result.
            people = null
        }
        val addReaction = detailNode(hasTestTag("reaction_add")).assertHasClickAction()
        assertTrue("Add reaction target is at least 48dp", addReaction.fetchSemanticsNode().boundsInRoot.height >= 48f)
        addReaction.performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.reaction_sheet_title)).assertIsDisplayed()
        compose.onNodeWithTag("reaction_sheet_🎉").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(null to "🎉", reaction) }
        detailNode(hasText(compose.activity.getString(R.string.event_detail_section_comments))).assertIsDisplayed()
        detailNode(hasText(comment.body)).assertIsDisplayed()
        detailNode(hasTestTag("comment_avatar_unnamed-comment_fallback")).assertExists()
        compose.runOnIdle { authorNames.value += ("unknown-user" to "Jordan") }
        detailNode(hasTestTag("comment_avatar_unnamed-comment_initial")).assert(hasText("J"))
        compose.onNodeWithTag("comment_avatar_unnamed-comment_fallback").assertDoesNotExist()
        val foreignBubble = detailNode(hasTestTag("comment_bubble_comment")).fetchSemanticsNode().boundsInRoot
        val foreignReactions = detailNode(hasTestTag("comment_comment_reactions_bar")).fetchSemanticsNode().boundsInRoot
        val foreignText = detailNode(hasText(comment.body)).fetchSemanticsNode().boundsInRoot
        assertEquals("Comment text is inset from the visible bubble", foreignBubble.left + 12f, foreignText.left, 1f)
        assertTrue("Foreign comment reactions align with the message start " +
            "(bubble=${foreignBubble.left}, reactions=${foreignReactions.left})",
            kotlin.math.abs(foreignBubble.left - foreignReactions.left) <= 1f)
        val foreignTimestamp = detailNode(hasTestTag("comment_timestamp_comment")).fetchSemanticsNode().boundsInRoot
        assertTrue("Comment timestamp remains inside the bubble",
            foreignTimestamp.top >= foreignBubble.top && foreignTimestamp.bottom <= foreignBubble.bottom)
        assertTrue("Crowded comment reactions remain within the viewport", foreignReactions.right <= width)
        detailNode(hasTestTag("comment_comment_reaction_chip_🔥")).assertIsDisplayed()
        val ownBubble = detailNode(hasTestTag("comment_bubble_own-comment")).fetchSemanticsNode().boundsInRoot
        val ownReactions = detailNode(hasTestTag("comment_own-comment_reactions_bar")).fetchSemanticsNode().boundsInRoot
        detailNode(hasText(ownComment.body)).assertIsDisplayed()
        detailNode(hasText(compose.activity.getString(R.string.comment_edited_marker), substring = true)).assertIsDisplayed()
        val ownActions = detailNode(hasTestTag("comment_overflow_own-comment")).fetchSemanticsNode().boundsInRoot
        assertTrue("Combined own-comment action row aligns with the message end " +
            "(bubble=${ownBubble.right}, action=${ownActions.right})",
            kotlin.math.abs(ownBubble.right - ownActions.right) <= 1f)
        assertTrue("Owner menu and reactions share one action row",
            ownActions.top < ownReactions.bottom && ownActions.bottom > ownReactions.top)
        compose.onNodeWithTag("event_detail_list").performTouchInput { swipeUp() }
        detailNode(hasTestTag("comment_comment_reaction_chip_👍")).assertIsSelected().performClick()
        compose.runOnIdle { assertEquals("comment" to "👍", reaction) }
        compose.onNodeWithTag("comment_comment_reaction_count_👍", useUnmergedTree = true)
            .performTouchInput { click(Offset(visibleSize.width - 1f, visibleSize.height / 2f)) }
        compose.runOnIdle { assertEquals("comment" to "👍", reaction); assertEquals(null, people) }
        assertReactionTargetsAndLongPress("comment_comment_", width, fontScale)
        compose.runOnIdle {
            assertEquals("comment" to "👍", people)
            assertEquals("comment" to "👍", reaction)
        }
        val commentAddReaction = detailNode(hasTestTag("comment_comment_reaction_add")).assertHasClickAction()
        assertTrue("Comment reaction target is at least 48dp", commentAddReaction.fetchSemanticsNode().boundsInRoot.height >= 48f)
        commentAddReaction.performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.reaction_sheet_title)).assertIsDisplayed()
        compose.onNodeWithTag("reaction_sheet_🎉").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("comment" to "🎉", reaction) }
        assertDetailTextFits(width)
        screenshot("event-details-discussion", dark, width, height, fontScale)
    }

    private fun eventCalendarNameLines(dark: Boolean, width: Int, height: Int, fontScale: Float) {
        val calendarName = mutableStateOf("Family")
        content(dark, fontScale) {
            EventDetailContent(
                event = detailEvent().copy(recurrenceRule = null),
                attachments = emptyList(),
                attachmentsLoading = false,
                calendarName = calendarName.value,
                calendarColor = "#167D5A",
            )
        }

        fun assertCalendarName(name: String, ellipsized: Boolean) {
            compose.runOnIdle { calendarName.value = name }
            val row = detailNode(hasTestTag("event_detail_calendar")).fetchSemanticsNode().boundsInRoot
            val text = compose.onNodeWithTag("event_detail_calendar_name", useUnmergedTree = true)
                .performScrollTo()
                .assertIsDisplayed()
                .assert(hasText(name))
            val textBounds = text.fetchSemanticsNode().boundsInRoot
            val layouts = mutableListOf<TextLayoutResult>()
            text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertTrue("Calendar name stays inside its metadata row",
                textBounds.left >= row.left && textBounds.right <= row.right)
            assertTrue(
                "Calendar name is capped at two lines: ${layouts.map { it.lineCount }}",
                layouts.isNotEmpty() && layouts.all { it.lineCount <= 2 && it.layoutInput.maxLines == 2 },
            )
            val hasEllipsis = layouts.any { layout ->
                (0 until layout.lineCount).any(layout::isLineEllipsized)
            }
            assertEquals(ellipsized, hasEllipsis)
        }

        assertCalendarName("Family", ellipsized = false)
        assertCalendarName(
            "Extended family planning and shared commitments across school activities ".repeat(4),
            ellipsized = true,
        )
        assertCalendarName("UninterruptedCalendarName".repeat(12), ellipsized = true)
        screenshot("event-details-calendar-name", dark, width, height, fontScale)
    }

    private fun assertReactionTargetsAndLongPress(prefix: String, width: Int, fontScale: Float) {
        val emoji = compose.onNodeWithTag("${prefix}reaction_emoji_👍", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val count = compose.onNodeWithTag("${prefix}reaction_count_👍", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("Visible emoji/count gap must be 4–8dp", count.left - emoji.right in 4f..8f)
        assertTrue("Reaction text stays within viewport", emoji.left >= 0f && count.right <= width)
        val visual = compose.onNodeWithTag("${prefix}reaction_visual_👍", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val target = compose.onNodeWithTag("${prefix}reaction_chip_👍")
        val node = target.fetchSemanticsNode()
        val bounds = node.boundsInRoot
        if (fontScale == 1f) {
            assertEquals("Visible reaction box is 36dp at normal text", 36f, visual.height, 0.5f)
        } else {
            assertTrue("Visible reaction box can grow with large text",
                visual.height >= 36f && visual.height <= bounds.height)
        }
        assertTrue("Reaction chip target stays at least 48dp", bounds.width >= 48f && bounds.height >= 48f)
        assertTrue("Visible reaction box is contained by its target",
            visual.left >= bounds.left && visual.right <= bounds.right &&
                visual.top >= bounds.top && visual.bottom <= bounds.bottom)
        target.assert(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick))
            .performTouchInput { longClick() }
        val peopleAction = node.config[SemanticsActions.CustomActions]
            .single { it.label == compose.activity.getString(R.string.reaction_people_title) }
        assertTrue("Screen-reader action opens the people list", peopleAction.action())
    }

    private fun reactionChips(dark: Boolean, width: Int, fontScale: Float) {
        val toggled = mutableListOf<String>()
        val peopleShown = mutableListOf<String>()
        val reactions = listOf(
            ReactionsRepository.Aggregate("👍", 123456, true, emptyList()),
            ReactionsRepository.Aggregate("❤️", 7, false, emptyList()),
        )
        content(dark, fontScale) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                ReactionsBar(
                    aggregates = reactions,
                    enabled = true,
                    onToggle = { toggled += "event:$it" },
                    onShowPeople = { peopleShown += "event:$it" },
                )
                Spacer(Modifier.height(16.dp))
                ReactionsBar(
                    aggregates = reactions,
                    enabled = true,
                    onToggle = { toggled += "comment:$it" },
                    onShowPeople = { peopleShown += "comment:$it" },
                    tagPrefix = "comment_",
                    alignEnd = false,
                )
            }
        }

        listOf("" to "event", "comment_" to "comment").forEach { (prefix, source) ->
            val first = compose.onNodeWithTag("${prefix}reaction_chip_👍")
                .assertIsSelected()
                .assertHasClickAction()
            val second = compose.onNodeWithTag("${prefix}reaction_chip_❤️")
                .assertIsNotSelected()
                .assertHasClickAction()
            val add = compose.onNodeWithTag("${prefix}reaction_add").assertHasClickAction()
            val firstTarget = first.fetchSemanticsNode().touchBoundsInRoot
            val secondTarget = second.fetchSemanticsNode().touchBoundsInRoot
            val addTarget = add.fetchSemanticsNode().touchBoundsInRoot

            assertTrue("$source reaction targets are at least 48dp",
                listOf(firstTarget, secondTarget).all { it.width >= 48f && it.height >= 48f })
            assertTrue("$source reaction targets do not overlap",
                firstTarget.right <= secondTarget.left && secondTarget.right <= addTarget.left)
            assertEquals("$source add-reaction target remains 48dp wide", 48f, addTarget.width, 0.5f)
            assertEquals("$source add-reaction target remains 48dp tall", 48f, addTarget.height, 0.5f)

            reactions.forEach { reaction ->
                val suffix = reaction.emoji
                val visual = compose.onNodeWithTag("${prefix}reaction_visual_$suffix", useUnmergedTree = true)
                    .assertIsDisplayed()
                    .fetchSemanticsNode().boundsInRoot
                val target = compose.onNodeWithTag("${prefix}reaction_chip_$suffix")
                    .fetchSemanticsNode().touchBoundsInRoot
                val emoji = compose.onNodeWithTag("${prefix}reaction_emoji_$suffix", useUnmergedTree = true)
                    .fetchSemanticsNode()
                val count = compose.onNodeWithTag("${prefix}reaction_count_$suffix", useUnmergedTree = true)
                    .fetchSemanticsNode()

                assertTrue("$source visible box stays at least 36dp and within its target",
                    visual.height >= 35f && visual.height <= target.height &&
                        visual.left >= target.left && visual.right <= target.right &&
                        visual.top >= target.top && visual.bottom <= target.bottom)
                if (fontScale == 1f) {
                    assertEquals("$source visible box is 36dp at normal text", 36f, visual.height, 0.5f)
                }
                assertTrue("$source emoji remains inside the visible box",
                    emoji.boundsInRoot.left >= visual.left && emoji.boundsInRoot.right <= visual.right &&
                        emoji.boundsInRoot.top >= visual.top && emoji.boundsInRoot.bottom <= visual.bottom)
                assertTrue("$source count remains inside the visible box",
                    count.boundsInRoot.left >= visual.left && count.boundsInRoot.right <= visual.right &&
                        count.boundsInRoot.top >= visual.top && count.boundsInRoot.bottom <= visual.bottom)
                for (textNode in listOf(emoji, count)) {
                    val layouts = mutableListOf<TextLayoutResult>()
                    compose.onNodeWithTag(
                        "${prefix}${if (textNode == emoji) "reaction_emoji" else "reaction_count"}_$suffix",
                        useUnmergedTree = true,
                    ).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                    assertTrue(
                        "$source reaction text stays on one line at " +
                            "${textNode.boundsInRoot.width}x${textNode.boundsInRoot.height}",
                        layouts.isNotEmpty() && layouts.all { it.lineCount == 1 },
                    )
                }
                compose.onNodeWithTag(
                    "${prefix}reaction_count_$suffix",
                    useUnmergedTree = true,
                ).assert(hasText(reaction.count.toString()))
            }

            if (fontScale == 1f) {
                val compactVisual = compose.onNodeWithTag(
                    "${prefix}reaction_visual_❤️",
                    useUnmergedTree = true,
                ).fetchSemanticsNode().boundsInRoot
                assertTrue("$source box is horizontally compact at normal text",
                    compactVisual.width < secondTarget.width)
            }

            first.performClick()
            second.performClick()
            compose.runOnIdle {
                assertEquals(
                    listOf("$source:👍", "$source:❤️"),
                    toggled.filter { it.startsWith("$source:") },
                )
            }
            first.assert(SemanticsMatcher.keyIsDefined(SemanticsActions.OnLongClick))
                .performTouchInput { longClick() }
            val firstNode = first.fetchSemanticsNode()
            val peopleAction = firstNode.config[SemanticsActions.CustomActions]
                .single { it.label == compose.activity.getString(R.string.reaction_people_title) }
            assertTrue("$source screen-reader action opens the people list", peopleAction.action())
            compose.runOnIdle {
                assertEquals(listOf("$source:👍", "$source:👍"), peopleShown.filter { it.startsWith("$source:") })
                assertEquals(
                    listOf("$source:👍", "$source:❤️"),
                    toggled.filter { it.startsWith("$source:") },
                )
            }
        }
        assertTrue("Reaction rows stay within the narrow viewport",
            listOf(
                compose.onNodeWithTag("reactions_bar").fetchSemanticsNode().boundsInRoot,
                compose.onNodeWithTag("comment_reactions_bar").fetchSemanticsNode().boundsInRoot,
            ).all { it.left >= 0f && it.right <= width })
        screenshot("event-comment-reaction-chips", dark, width, 720, fontScale)
    }

    private fun assertNoProgressIndicators() {
        compose.onAllNodes(
            SemanticsMatcher("Is progress indicator") {
                it.config.contains(SemanticsProperties.ProgressBarRangeInfo)
            },
        ).assertCountEquals(0)
    }

    @Test
    fun eventDetailCommentsAndReactionsLoadWithoutProgressIndicators() {
        every { SessionStore.userId(any()) } returns "alex"
        val comment = EventComment(
            "loading-comment",
            "event",
            "sam",
            "A comment remains visible while older comments load.",
            Instant.parse("2026-10-18T09:00:00Z"),
            Instant.parse("2026-10-18T09:00:00Z"),
        )
        val commentsLoading = mutableStateOf(true)
        val visibleComments = mutableStateOf<List<EventComment>>(emptyList())
        val eventReactionState = mutableStateOf(ReactionsRepository.State(loading = true))
        val commentReactionState = mutableStateOf(ReactionsRepository.State(loading = true))
        var loadMoreRequests = 0
        var eventRetries = 0

        content(false, 1f) {
            Column(Modifier.fillMaxSize()) {
                ReactionFeedback(eventReactionState.value) { eventRetries++ }
                EventDetailContent(
                    event = detailEvent().copy(
                        description = null,
                        location = null,
                        url = null,
                        recurrenceRule = null,
                    ),
                    attachments = emptyList(),
                    attachmentsLoading = false,
                    modifier = Modifier.weight(1f),
                    comments = visibleComments.value,
                    commentReactions = mapOf(comment.id to commentReactionState.value),
                    loading = commentsLoading.value,
                    hasMore = true,
                    onLoadMore = { loadMoreRequests++ },
                )
            }
        }

        assertNoProgressIndicators()
        compose.onNodeWithText(compose.activity.getString(R.string.comment_load_more))
            .performScrollTo()
            .assertIsNotEnabled()

        compose.runOnIdle { visibleComments.value = listOf(comment) }
        compose.onNodeWithText(comment.body).performScrollTo()
        assertNoProgressIndicators()

        compose.runOnIdle {
            commentsLoading.value = false
            eventReactionState.value = ReactionsRepository.State(loading = true, error = "load_failed")
        }
        compose.onAllNodesWithText(compose.activity.getString(R.string.reaction_error)).assertCountEquals(1)
        val retry = compose.onNodeWithText(compose.activity.getString(R.string.event_file_retry))
        retry.assertIsNotEnabled()
        assertNoProgressIndicators()

        compose.runOnIdle { eventReactionState.value = eventReactionState.value.copy(loading = false) }
        retry.performClick()
        compose.runOnIdle { assertEquals(1, eventRetries) }

        compose.runOnIdle {
            eventReactionState.value = ReactionsRepository.State()
            commentReactionState.value = ReactionsRepository.State(loading = true, error = "load_failed")
        }
        compose.onAllNodesWithText(compose.activity.getString(R.string.reaction_error)).assertCountEquals(1)
        retry.assertIsNotEnabled()
        assertNoProgressIndicators()
        compose.runOnIdle { commentReactionState.value = commentReactionState.value.copy(loading = false) }
        retry.assertIsEnabled()
        compose.runOnIdle { assertEquals(0, loadMoreRequests) }
    }

    @Test
    fun reactionPeopleLoadWithoutProgressIndicator() {
        var state by mutableStateOf(EventDetailViewModel.ReactionPeopleState("🎉", null, loading = true))
        content(false, 1f) {
            ReactionPeopleSheet(state, onDismiss = {}, onLoadMore = {})
        }

        compose.onNodeWithTag("reaction_people_sheet").assertIsDisplayed()
        assertNoProgressIndicators()

        compose.runOnIdle {
            state = state.copy(
                loading = false,
                people = listOf(ReactionPersonDto("alex", "Alex")),
            )
        }
        compose.onNodeWithText("Alex").assertIsDisplayed()
    }

    @Test
    fun reactionPeopleBottomSheetCompactLight() = reactionPeopleBottomSheet(false, 360, 800, 1f)

    @Test
    fun reactionPeopleBottomSheetCompactLightLargeText() = reactionPeopleBottomSheet(false, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun reactionPeopleBottomSheetCompactDark() = reactionPeopleBottomSheet(true, 360, 800, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun reactionPeopleBottomSheetCompactDarkLargeText() = reactionPeopleBottomSheet(true, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun reactionPeopleBottomSheetLargeLight() = reactionPeopleBottomSheet(false, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun reactionPeopleBottomSheetLargeLightLargeText() = reactionPeopleBottomSheet(false, 480, 900, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun reactionPeopleBottomSheetLargeDark() = reactionPeopleBottomSheet(true, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun reactionPeopleBottomSheetLargeDarkLargeText() = reactionPeopleBottomSheet(true, 480, 900, 1.3f)

    private fun reactionPeopleBottomSheet(dark: Boolean, width: Int, height: Int, fontScale: Float) {
        var state by mutableStateOf(EventDetailViewModel.ReactionPeopleState("🎉", null, loading = true))
        var loadRequests = 0
        content(dark, fontScale) {
            ReactionPeopleSheet(state, onDismiss = {}, onLoadMore = { loadRequests++ })
        }
        compose.onNodeWithTag("reaction_people_sheet").assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.event_detail_section_reactions)).assertIsDisplayed()
        compose.onNodeWithText("🎉").assertIsDisplayed()
        assertNoProgressIndicators()
        val sheetBounds = compose.onNodeWithTag("reaction_people_sheet").fetchSemanticsNode().boundsInRoot
        assertTrue("Reaction sheet remains within the viewport", sheetBounds.left >= 0f && sheetBounds.right <= width)

        compose.runOnIdle {
            state = state.copy(
                loading = false,
                people = listOf(ReactionPersonDto("alex", "Alexandra with a very long synthetic name")),
                cursor = "next",
            )
        }
        compose.onNodeWithText("Alexandra with a very long synthetic name").assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.reaction_people_more)).performClick()
        compose.runOnIdle { assertEquals(1, loadRequests) }
        assertDetailTextFits(width)
        screenshot("event-reaction-people", dark, width, height, fontScale)

        compose.runOnIdle { state = state.copy(people = emptyList(), cursor = null) }
        compose.onNodeWithText(compose.activity.getString(R.string.reaction_people_empty)).assertIsDisplayed()
        compose.runOnIdle { state = state.copy(error = true) }
        compose.onNodeWithText(compose.activity.getString(R.string.reaction_error)).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.event_file_retry)).performClick()
        compose.runOnIdle { assertEquals(2, loadRequests) }
    }

    @Test
    fun compactLightCollaboration() = collaborationAndNote(false, 360, 800, 1f)

    @Test
    fun compactLightCollaborationLargeText() = collaborationAndNote(false, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun compactDarkCollaboration() = collaborationAndNote(true, 360, 800, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun compactDarkCollaborationLargeText() = collaborationAndNote(true, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun largeLightCollaboration() = collaborationAndNote(false, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun largeLightCollaborationLargeText() = collaborationAndNote(false, 480, 900, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun largeDarkCollaboration() = collaborationAndNote(true, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun largeDarkCollaborationLargeText() = collaborationAndNote(true, 480, 900, 1.3f)

    private fun collaborationAndNote(dark: Boolean, width: Int, height: Int, fontScale: Float) {
        val deps = mockEventEditorDependencies()
        val api = deps.api()
        val sync = mockk<com.timeleaf.data.repository.SyncRepository>(relaxed = true)
        every { deps.syncRepository() } returns sync
        val event = EventDto(
            id = "event", calendarId = "family", createdBy = "alex", title = "Synthetic event",
            description = "Meeting information", startAt = "2026-10-21T12:00:00Z", endAt = "2026-10-21T13:00:00Z",
            allDay = false, location = null, url = null, labelColor = null, recurrenceRule = null,
            recurrenceUntil = null, reminderOffsets = emptyList(), status = "confirmed", version = 1,
            createdAt = "2026-10-21T00:00:00Z", updatedAt = "2026-10-21T00:00:00Z",
            canEdit = true, canManagePermissions = true, visibility = "full", privateNote = "Never in this dialog",
        )
        val attendees = listOf(
            EventAttendeeDto("a", "event", "alex", "pending", "Alexandra with a very long synthetic name", false),
            EventAttendeeDto("b", "event", "sam", "accepted", "Sam", true),
        )
        coEvery { api.getEvent("event") } returns ApiResponse(event, null)
        coEvery { api.getPeople() } returns ApiResponse(listOf(
            PersonDto("alex", "alex", attendees.first().displayName!!, true),
            PersonDto("sam", "sam", "Sam", false),
        ), null)
        coEvery { api.getEventAttendees("event") } returns ApiResponse(attendees, null)
        coEvery { api.getEventPermissions("event") } returns ApiResponse(
            listOf(com.timeleaf.data.network.EventPermissionDto("sam", "title", false)), null)
        coEvery { api.respondEvent("event", "alex", any()) } returns ApiResponse(attendees.first(), null)
        var dialog by mutableStateOf(true)
        var saved: String? = null
        val note = mutableStateOf(EventDetailViewModel.PrivateNoteState("viewer", "Personal reminder"))
        val displayed = mutableStateOf(detailEvent().copy(description = "Meeting information", title = "Synthetic event"))
        val offline = mutableStateOf(false)
        content(dark, fontScale) {
            if (dialog) EventCollaborationDialog("event") { dialog = false }
            else EventDetailContent(
                event = displayed.value, attachments = emptyList(), attachmentsLoading = false,
                currentUserId = "viewer", offline = offline.value, privateNote = note.value, onSavePrivateNote = { saved = it },
                eventActions = {
                    ReactionsBar(listOf(ReactionsRepository.Aggregate("👍", 123, false, emptyList())), true, {})
                },
            )
        }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("attendee_response_alex").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("attendee_response_alex").assertHasClickAction()
        compose.onNodeWithTag("attendee_response_sam").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
        compose.onNodeWithTag("event_private_note").assertDoesNotExist()
        compose.onNodeWithText("Never in this dialog").assertDoesNotExist()
        compose.onAllNodesWithText(compose.activity.getString(R.string.event_required)).assertCountEquals(0)
        val collaborationResponseNode = compose.onNodeWithTag("attendee_response_alex")
        val collaborationResponse = collaborationResponseNode.fetchSemanticsNode().boundsInRoot
        assertTrue("Collaboration response keeps its 48dp target", collaborationResponse.height >= 48f)
        val collaborationName = compose.onNodeWithText(attendees.first().displayName!!).fetchSemanticsNode().boundsInRoot
        if (width < 400) {
            assertTrue("Narrow collaboration rows place response below the full name",
                collaborationResponse.top >= collaborationName.bottom)
        } else {
            assertTrue("Wide collaboration rows keep name and response side by side",
                collaborationName.right <= collaborationResponse.left)
        }
        compose.onNodeWithTag("attendee_response_label_alex", useUnmergedTree = true)
            .assert(hasText(compose.activity.getString(R.string.event_rsvp_pending)))
        screenshot("event-collaboration-participants", dark, width, height, fontScale)
        compose.onNodeWithText(compose.activity.getString(R.string.event_privacy)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.event_read_only)).performScrollTo().assertIsDisplayed()
        screenshot("event-collaboration-access", dark, width, height, fontScale)
        compose.onNodeWithContentDescription(compose.activity.getString(R.string.event_close)).performClick()
        compose.onNodeWithTag("event_detail_list").performScrollToNode(hasTestTag("event_detail_description"))
        val descriptionBounds = compose.onNodeWithTag("event_detail_description").fetchSemanticsNode().boundsInRoot
        val noteBounds = compose.onNodeWithTag("event_private_note").fetchSemanticsNode().boundsInRoot
        assertTrue("Private note follows a present description", descriptionBounds.bottom <= noteBounds.top)
        compose.runOnIdle { displayed.value = displayed.value.copy(description = null) }
        detailNode(hasTestTag("event_private_note_input")).assert(hasText("Personal reminder"))
        compose.onNodeWithTag("event_private_note_save").assertDoesNotExist()
        compose.onNodeWithTag("event_private_note_reset").assertDoesNotExist()
        compose.runOnIdle { note.value = note.value.copy(note = "") }
        detailNode(hasTestTag("event_private_note_input")).assert(hasText(""))
        compose.runOnIdle { note.value = note.value.copy(note = "Personal reminder") }
        detailNode(hasTestTag("event_private_note_input")).performTextReplacement("x".repeat(4000))
        compose.onNodeWithTag("event_private_note_input").performTextInput("y")
        compose.onNodeWithTag("event_private_note_input").assert(hasText("x".repeat(4000)))
        detailNode(hasTestTag("event_private_note_save")).assertIsDisplayed()
        detailNode(hasTestTag("event_private_note_reset")).assertIsDisplayed().performClick()
        detailNode(hasTestTag("event_private_note_input")).assert(hasText("Personal reminder"))
        compose.onNodeWithTag("event_private_note_save").assertDoesNotExist()
        compose.onNodeWithTag("event_private_note_reset").assertDoesNotExist()
        compose.onNodeWithTag("event_private_note_input").performTextReplacement("Bring a notebook")
        detailNode(hasTestTag("event_private_note_save")).performClick()
        compose.runOnIdle { assertEquals("Bring a notebook", saved) }
        screenshot("event-private-note", dark, width, height, fontScale)
        compose.runOnIdle { note.value = note.value.copy(saving = true) }
        compose.onNodeWithTag("event_private_note_save").assertIsNotEnabled()
        compose.onNodeWithTag("event_private_note_reset").assertIsNotEnabled()
        compose.onNodeWithTag("event_private_note_input").assertIsNotEnabled()
        compose.runOnIdle { note.value = note.value.copy(saving = false, error = true) }
        detailNode(hasTestTag("event_private_note_input")).assert(hasText("Bring a notebook"))
        detailNode(hasText(compose.activity.getString(R.string.event_collaboration_error))).assertIsDisplayed()
        compose.runOnIdle { note.value = note.value.copy(note = "Bring a notebook", error = false) }
        compose.onNodeWithTag("event_private_note_save").assertDoesNotExist()
        detailNode(hasTestTag("reaction_chip_👍"))
        assertReactionTargetsAndLongPress("", width, fontScale)
        for (visibility in listOf("busy", "title", "none")) {
            compose.runOnIdle { displayed.value = displayed.value.copy(visibility = visibility) }
            compose.onNodeWithTag("event_private_note").assertDoesNotExist()
            compose.onNodeWithText("Bring a notebook").assertDoesNotExist()
        }
        compose.runOnIdle { displayed.value = displayed.value.copy(visibility = "full"); offline.value = true }
        compose.onNodeWithTag("event_private_note").assertDoesNotExist()
    }

    @Test
    fun eventDetailsSettingsAreTitleOnlyBelowLinkAndRemainWithoutLink() {
        val displayed = mutableStateOf(detailEvent().copy(title = "Dinner", description = null, location = null, recurrenceRule = null))
        var reminders = 0
        var privacy = 0
        content(false, 1.3f) {
            EventDetailContent(event = displayed.value, attachments = emptyList(), attachmentsLoading = false,
                onOpenReminders = { reminders++ }, onOpenCollaboration = { privacy++ })
        }
        detailNode(hasTestTag("event_detail_participation"))
        val link = compose.onNodeWithTag("event_detail_link").fetchSemanticsNode().boundsInRoot
        val reminderNode = compose.onNodeWithTag("event_detail_reminders").assertHasClickAction()
        val privacyNode = compose.onNodeWithTag("event_detail_participation").assertHasClickAction()
        assertTrue("Settings follow link in reading order", link.bottom <= reminderNode.fetchSemanticsNode().boundsInRoot.top)
        assertTrue("Privacy follows reminders", reminderNode.fetchSemanticsNode().boundsInRoot.bottom <= privacyNode.fetchSemanticsNode().boundsInRoot.top)
        assertEquals(listOf(compose.activity.getString(R.string.event_detail_reminders_menu)), reminderNode.fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text })
        assertEquals(listOf(compose.activity.getString(R.string.event_privacy)), privacyNode.fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text })
        screenshot("event-details-settings", false, 360, 800, 1.3f)
        reminderNode.performClick()
        privacyNode.performClick()
        compose.runOnIdle { displayed.value = displayed.value.copy(url = null) }
        compose.onNodeWithTag("event_detail_link").assertDoesNotExist()
        detailNode(hasTestTag("event_detail_reminders")).performClick()
        detailNode(hasTestTag("event_detail_participation")).performClick()
        compose.runOnIdle { assertEquals(2, reminders); assertEquals(2, privacy) }
    }

    @Test
    fun eventDetailsAbsentOptionalContentDoesNotCreateEmptySections() {
        content(false, 1f) {
            EventDetailContent(event = detailEvent().copy(title = "Dinner", description = " ", location = null, url = ""),
                attachments = emptyList(), attachmentsLoading = false)
        }
        compose.onNodeWithTag("event_detail_description").assertDoesNotExist()
        compose.onNodeWithTag("event_detail_location").assertDoesNotExist()
        compose.onNodeWithTag("event_detail_link").assertDoesNotExist()
        detailNode(hasText(compose.activity.getString(R.string.event_detail_section_comments))).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.event_files)).assertDoesNotExist()
        compose.onNodeWithText(compose.activity.getString(R.string.event_files_empty)).assertDoesNotExist()
    }

    @Test
    fun eventDetailsShowOnlyExplicitCancellationCueAtTheTitle() {
        val displayed = mutableStateOf(detailEvent().copy(title = "Dinner", description = null))
        content(false, 1f) {
            EventDetailContent(event = displayed.value, attachments = emptyList(), attachmentsLoading = false)
        }

        for (status in EventStatus.entries) {
            compose.runOnIdle { displayed.value = displayed.value.copy(status = status) }
            if (status == EventStatus.CANCELLED) {
                compose.onNodeWithTag("event_cancelled").assertIsDisplayed()
                compose.onNodeWithText(compose.activity.getString(R.string.event_status_cancelled)).assertIsDisplayed()
            } else {
                compose.onNodeWithTag("event_cancelled").assertDoesNotExist()
            }
            compose.onNodeWithText(compose.activity.getString(R.string.event_detail_status), substring = true).assertDoesNotExist()
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h1400dp-mdpi")
    fun reactionSelectionDoesNotMoveFollowingContent() {
        val first = EventComment(
            "comment-first", "event", "sam", "First comment",
            Instant.parse("2026-10-18T09:00:00Z"), Instant.parse("2026-10-18T09:00:00Z"),
        )
        val second = EventComment(
            "comment-second", "event", "sam", "Following comment",
            Instant.parse("2026-10-18T09:01:00Z"), Instant.parse("2026-10-18T09:01:00Z"),
        )
        val aggregate = ReactionsRepository.Aggregate("👍", 2, true, listOf("sam", "alex"))
        val eventReactions = mutableStateOf(listOf(aggregate))
        val reactions = mutableStateOf(mapOf(
            first.id to ReactionsRepository.State(aggregates = listOf(aggregate)),
            second.id to ReactionsRepository.State(),
        ))
        content(false, 1f) {
            EventDetailContent(
                event = detailEvent().copy(
                    title = "Dinner",
                    description = null,
                    location = null,
                    url = null,
                    recurrenceRule = null,
                ),
                attachments = emptyList(),
                attachmentsLoading = false,
                comments = listOf(first, second),
                commentReactions = reactions.value,
                currentUserId = "alex",
                onToggleCommentReaction = { commentId, _ ->
                    reactions.value += commentId to reactions.value.getValue(commentId).copy(pending = true)
                },
                eventActions = {
                    ReactionsBar(
                        aggregates = eventReactions.value,
                        enabled = true,
                        onToggle = { emoji ->
                            eventReactions.value = ReactionsRepository.applyOptimistic(
                                eventReactions.value,
                                emoji,
                                "alex",
                                add = eventReactions.value.none { it.emoji == emoji && it.reactedByMe },
                            )
                        },
                    )
                },
            )
        }

        val firstComment = compose.onNodeWithText(first.body)
        val initialEventFollowingTop = firstComment.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        detailNode(hasTestTag("reaction_chip_👍")).performClick()
        assertEquals(
            "Tapping an event reaction must not move the comments",
            initialEventFollowingTop,
            firstComment.fetchSemanticsNode().boundsInRoot.top,
            0.5f,
        )

        compose.runOnIdle { eventReactions.value = listOf(aggregate) }
        detailNode(hasTestTag("reaction_add")).performClick()
        compose.onNodeWithTag("reaction_sheet_🎉").performClick()
        assertEquals(
            "Picking an event reaction must not move the comments",
            initialEventFollowingTop,
            firstComment.fetchSemanticsNode().boundsInRoot.top,
            0.5f,
        )

        val following = compose.onNodeWithText(second.body)
        val initialTop = following.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.top
        detailNode(hasTestTag("comment_comment-first_reaction_chip_👍")).performClick()
        assertEquals(
            "Tapping a comment reaction must not move the following comment",
            initialTop,
            following.fetchSemanticsNode().boundsInRoot.top,
            0.5f,
        )

        compose.runOnIdle {
            reactions.value += first.id to reactions.value.getValue(first.id).copy(pending = false)
        }
        detailNode(hasTestTag("comment_comment-first_reaction_add")).performClick()
        compose.onNodeWithTag("reaction_sheet_🎉").performClick()
        assertEquals(
            "Picking a comment reaction must not move the following comment",
            initialTop,
            following.fetchSemanticsNode().boundsInRoot.top,
            0.5f,
        )
    }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h700dp-mdpi")
    fun commentReactionsStayAboveFixedInputAfterBothReactionPaths() {
        val comment = EventComment(
            "comment-bottom", "event", "sam", "The final comment and its reactions must remain reachable.",
            Instant.parse("2026-10-18T09:00:00Z"), Instant.parse("2026-10-18T09:00:00Z"),
        )
        val reactions = mutableStateOf(mapOf(
            comment.id to ReactionsRepository.State(
                aggregates = listOf(ReactionsRepository.Aggregate("👍", 1, true, listOf("alex"))),
            ),
        ))
        lateinit var listState: androidx.compose.foundation.lazy.LazyListState

        content(false, 1f) {
            listState = rememberLazyListState()
            Scaffold(
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    CommentInputBar(enabled = true, onSend = {})
                },
            ) { padding ->
                EventDetailContent(
                    event = detailEvent().copy(
                        title = "Dinner",
                        description = null,
                        location = null,
                        url = null,
                        recurrenceRule = null,
                    ),
                    attachments = emptyList(),
                    attachmentsLoading = false,
                    comments = listOf(comment),
                    commentReactions = reactions.value,
                    currentUserId = "alex",
                    onToggleCommentReaction = { commentId, emoji ->
                        val current = reactions.value.getValue(commentId)
                        reactions.value += commentId to current.copy(
                            aggregates = ReactionsRepository.applyOptimistic(
                                current.aggregates,
                                emoji,
                                "alex",
                                add = current.aggregates.none { it.emoji == emoji && it.reactedByMe },
                            ),
                            pending = false,
                        )
                    },
                    listState = listState,
                    modifier = Modifier.padding(padding),
                )
            }
        }

        fun leaveReactionPartlyBelowInput(): Int {
            compose.runOnIdle {
                runBlocking<Unit> {
                    listState.scrollToItem(listState.layoutInfo.totalItemsCount - 1)
                    listState.scrollBy(-36f)
                }
            }
            val inputTop = compose.onNodeWithTag("comment_input_bar").fetchSemanticsNode().boundsInRoot.top
            // boundsInRoot is clipped by the LazyColumn; use the full layout size to
            // measure the part of the reaction row hidden below its viewport.
            val reaction = compose.onNodeWithTag("comment_${comment.id}_reactions_bar").fetchSemanticsNode()
            val reactionsBottom = reaction.positionInRoot.y + reaction.size.height
            assertTrue("the test positions the affected reaction row beneath the input: bottom=$reactionsBottom input=$inputTop",
                reactionsBottom > inputTop)
            val itemOffset = listState.layoutInfo.visibleItemsInfo.last().offset
            return itemOffset
        }

        fun assertReactionVisibleAndInputFixed(expectedInputTop: Float) {
            val input = compose.onNodeWithTag("comment_input_bar").fetchSemanticsNode().boundsInRoot
            val reaction = compose.onNodeWithTag("comment_${comment.id}_reactions_bar").fetchSemanticsNode()
            assertEquals("the fixed input must not move after reacting", expectedInputTop, input.top, 0.5f)
            assertTrue("the complete reaction row stays above the input",
                reaction.positionInRoot.y + reaction.size.height <= input.top)
        }

        val beforeChipScrollOffset = leaveReactionPartlyBelowInput()
        val fixedInputTop = compose.onNodeWithTag("comment_input_bar").fetchSemanticsNode().boundsInRoot.top
        compose.onNodeWithTag("comment_${comment.id}_reaction_chip_👍").performClick()
        assertReactionVisibleAndInputFixed(fixedInputTop)
        val chipScrollCorrection = beforeChipScrollOffset - listState.layoutInfo.visibleItemsInfo.last().offset
        assertTrue("a tapped reaction only scrolls as far as needed", chipScrollCorrection in 1..72)

        val beforePickerScrollOffset = leaveReactionPartlyBelowInput()
        compose.onNodeWithTag("comment_${comment.id}_reaction_add").performClick()
        compose.onNodeWithTag("reaction_sheet_🎉").performClick()
        assertReactionVisibleAndInputFixed(fixedInputTop)
        val pickerScrollCorrection = beforePickerScrollOffset - listState.layoutInfo.visibleItemsInfo.last().offset
        assertTrue("a picked reaction only scrolls as far as needed", pickerScrollCorrection in 1..72)
        screenshot("event-detail-comment-reactions-fixed-input", false, 360, 700, 1f)
    }

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h760dp-mdpi")
    fun commentScrollRespondsOnlyToIntentionalOpenResizeAndSuccessfulSend() {
        every { SessionStore.userId(any()) } returns "alex"
        val comments = mutableStateOf((0 until 18).map { index ->
            EventComment(
                "comment-$index",
                "event",
                "sam",
                "Comment $index",
                Instant.parse("2026-10-18T09:${index.toString().padStart(2, '0')}:00Z"),
                Instant.parse("2026-10-18T09:${index.toString().padStart(2, '0')}:00Z"),
            )
        })
        val reactionState = mutableStateOf<Map<String, ReactionsRepository.State>>(emptyMap())
        val inputOpenRevision = mutableIntStateOf(0)
        val successfulSendRevision = mutableIntStateOf(0)
        val draft = mutableStateOf("")
        val hostHeight = mutableIntStateOf(700)
        lateinit var listState: androidx.compose.foundation.lazy.LazyListState
        lateinit var focusManager: androidx.compose.ui.focus.FocusManager

        content(false, 1f) {
            listState = rememberLazyListState()
            focusManager = LocalFocusManager.current
            Box(Modifier.fillMaxWidth().height(hostHeight.intValue.dp)) {
                Scaffold(
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    bottomBar = {
                        CommentInputBar(
                            enabled = true,
                            text = draft.value,
                            onTextChange = { draft.value = it },
                            onInputOpened = { inputOpenRevision.intValue++ },
                            onSend = {},
                        )
                    },
                ) { padding ->
                    EventDetailContent(
                        event = detailEvent().copy(
                            title = "Dinner",
                            description = null,
                            location = null,
                            url = null,
                            recurrenceRule = null,
                        ),
                        attachments = emptyList(),
                        attachmentsLoading = false,
                        comments = comments.value,
                        commentReactions = reactionState.value,
                        currentUserId = "alex",
                        listState = listState,
                        commentInputOpenedRevision = inputOpenRevision.intValue,
                        commentSendSuccessRevision = successfulSendRevision.intValue,
                        modifier = Modifier.padding(padding),
                    )
                }
            }
        }

        assertEquals("opening the event does not scroll to comments", 0, listState.firstVisibleItemIndex)
        compose.onNodeWithTag("comment_input").performClick()
        compose.runOnIdle {
            assertEquals(1, inputOpenRevision.intValue)
            assertFalse("intentional opening reaches the end", listState.canScrollForward)
        }

        compose.onNodeWithTag("event_detail_list")
            .performScrollToNode(hasTestTag("comment_bubble_comment-3"))
        val readingPosition = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        val readingAnchor = listState.layoutInfo.visibleItemsInfo.first().key
        compose.onNodeWithTag("comment_input").performTextInput("a")
        compose.runOnIdle {
            assertEquals(1, inputOpenRevision.intValue)
            assertEquals(readingPosition, listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset)
            assertTrue("typing preserves manual reading position", listState.canScrollForward)
        }

        compose.runOnIdle {
            comments.value = listOf(
                EventComment(
                    "loaded-older-comment",
                    "event",
                    "other",
                    "An older loaded comment",
                    Instant.parse("2026-10-18T08:00:00Z"),
                    Instant.parse("2026-10-18T08:00:00Z"),
                ),
            ) + comments.value + EventComment(
                    "foreign-new-comment",
                    "event",
                    "other",
                    "A comment from someone else",
                    Instant.parse("2026-10-18T10:00:00Z"),
                    Instant.parse("2026-10-18T10:00:00Z"),
                )
            reactionState.value = mapOf(
                "comment-5" to ReactionsRepository.State(
                    aggregates = listOf(ReactionsRepository.Aggregate("👍", 1, false, listOf("sam"))),
                ),
            )
        }
        assertEquals(
            "loading older, foreign comments, and reactions do not jump to the end",
            readingAnchor,
            listState.layoutInfo.visibleItemsInfo.first().key,
        )
        assertTrue(listState.canScrollForward)

        compose.runOnIdle { focusManager.clearFocus() }
        compose.onNodeWithTag("comment_input").performClick()
        compose.runOnIdle {
            assertEquals(2, inputOpenRevision.intValue)
            assertFalse("reopening the input reaches the end again", listState.canScrollForward)
        }

        compose.runOnIdle { hostHeight.intValue = 560 }
        compose.runOnIdle {
            assertFalse("viewport shrink keeps the end visible", listState.canScrollForward)
        }
        compose.onNodeWithTag("event_detail_list")
            .performScrollToNode(hasTestTag("comment_bubble_comment-3"))
        val olderPosition = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        compose.runOnIdle { hostHeight.intValue = 480 }
        compose.runOnIdle {
            assertEquals("viewport shrink preserves an older reading position", olderPosition, listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset)
            assertTrue(listState.canScrollForward)
        }

        val longBody = ("A long sent comment remains readable manually. ".repeat(80)).trim()
        compose.runOnIdle {
            comments.value = comments.value + EventComment(
                "successful-long-comment",
                "event",
                "alex",
                longBody,
                Instant.parse("2026-10-18T10:01:00Z"),
                Instant.parse("2026-10-18T10:01:00Z"),
            )
            successfulSendRevision.intValue++
        }
        val listBottom = compose.onNodeWithTag("event_detail_list").fetchSemanticsNode().boundsInRoot.bottom
        val commentBottom = compose.onNodeWithTag("comment_bubble_successful-long-comment")
            .fetchSemanticsNode().boundsInRoot.bottom
        assertFalse(listState.canScrollForward)
        assertTrue("the bottom of a long sent comment is visible", commentBottom <= listBottom + 1f)
    }

    @Test
    fun commentInputKeepsControlledDraftDisabledWhileSendingAndShowsRetryError() {
        val sending = mutableStateOf(false)
        val error = mutableStateOf(false)
        val draft = mutableStateOf("Keep this draft")
        var sends = 0

        content(false, 1f) {
            CommentInputBar(
                enabled = true,
                sending = sending.value,
                text = draft.value,
                error = error.value,
                onTextChange = { draft.value = it },
                onSend = { sent ->
                    sends++
                    assertEquals(draft.value, sent)
                    sending.value = true
                },
            )
        }

        compose.onNodeWithTag("comment_input").assertTextContains("Keep this draft").assertIsEnabled()
        compose.onNodeWithTag("comment_send").performClick()
        compose.onNodeWithTag("comment_input").assertTextContains("Keep this draft").assertIsNotEnabled()
        compose.onNodeWithTag("comment_send").assertIsNotEnabled()
        compose.runOnIdle { assertEquals(1, sends) }

        compose.runOnIdle {
            sending.value = false
            error.value = true
        }
        compose.onNodeWithTag("comment_send_error").assertIsDisplayed()
        compose.onNodeWithTag("comment_input").assertTextContains("Keep this draft").assertIsEnabled()
        compose.onNodeWithTag("comment_send").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(2, sends) }
    }

    @Test
    fun eventReactionSectionShowsAccessiblePickerWhenThereAreNoReactions() {
        var selectedReaction: String? = null
        content(false, 1f) {
            EventDetailContent(
                event = detailEvent().copy(title = "Dinner", description = null, location = null, url = null, recurrenceRule = null),
                attachments = emptyList(),
                attachmentsLoading = false,
                eventActions = {
                    ReactionsBar(emptyList(), enabled = true, onToggle = { selectedReaction = it })
                },
            )
        }

        detailNode(hasText(compose.activity.getString(R.string.event_detail_section_reactions))).assertIsDisplayed()
        val addReaction = detailNode(hasTestTag("reaction_add")).assertHasClickAction()
        assertTrue("Add reaction target is at least 48dp", addReaction.fetchSemanticsNode().boundsInRoot.height >= 48f)
        assertTrue(
            addReaction.fetchSemanticsNode().config[SemanticsProperties.ContentDescription]
                .contains(compose.activity.getString(R.string.reaction_add_cd)),
        )
        screenshot("event-details-empty-reactions", false, 360, 800, 1f)
        addReaction.performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.reaction_sheet_title)).assertIsDisplayed()
        compose.onNodeWithText("🎉").performClick()
        compose.runOnIdle { assertEquals("🎉", selectedReaction) }
    }

    @Test
    fun eventDetailsRecurrenceUsesFriendlyDaysCountsAndDates() {
        val displayed = mutableStateOf(detailEvent().copy(recurrenceRule = "FREQ=WEEKLY;INTERVAL=2;BYDAY=TU,TH;COUNT=10"))
        content(false, 1.3f) { Text(recurrenceSummary(displayed.value)) }
        val res = compose.activity.resources
        compose.onNodeWithText(
            res.getQuantityString(R.plurals.event_recurrence_weeks, 2, 2),
            substring = true,
        ).assertIsDisplayed()
        compose.onNodeWithText(res.getQuantityString(R.plurals.event_recurrence_occurrences, 10, 10), substring = true).assertIsDisplayed()
        val tuesday = java.time.DayOfWeek.TUESDAY.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault())
        val thursday = java.time.DayOfWeek.THURSDAY.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault())
        compose.onNodeWithText(res.getString(R.string.event_recurrence_join_days, tuesday, thursday), substring = true).assertIsDisplayed()
        compose.runOnIdle { displayed.value = displayed.value.copy(recurrenceRule = "FREQ=MONTHLY;BYDAY=TU;BYSETPOS=1;COUNT=1") }
        val monthlyFirstTuesday = listOf(
            res.getString(R.string.event_recurrence_monthly),
            res.getString(R.string.event_recurrence_ordinal_day, res.getString(R.string.event_recurrence_first), tuesday),
            res.getQuantityString(R.plurals.event_recurrence_occurrences, 1, 1),
        ).joinToString(" · ")
        compose.onNodeWithText(monthlyFirstTuesday).assertIsDisplayed()
        compose.runOnIdle { displayed.value = displayed.value.copy(recurrenceRule = "FREQ=DAILY;UNTIL=20261031T000000Z") }
        val untilPrefix = res.getString(R.string.event_recurrence_until, "").trim()
        compose.onNodeWithText(res.getString(R.string.event_recurrence_daily) + " · " + untilPrefix, substring = true).assertIsDisplayed()
        compose.runOnIdle { displayed.value = displayed.value.copy(recurrenceRule = "FREQ=MONTHLY;BYDAY=1TU") }
        compose.onNodeWithText(res.getString(R.string.event_recurrence_custom)).assertIsDisplayed()
        compose.runOnIdle { displayed.value = displayed.value.copy(recurrenceRule = "FREQ=MONTHLY;BYMONTHDAY=1,15") }
        compose.onNodeWithText(res.getString(R.string.event_recurrence_custom)).assertIsDisplayed()
    }

    private fun detailNode(matcher: SemanticsMatcher): SemanticsNodeInteraction {
        compose.onNodeWithTag("event_detail_list").performScrollToNode(matcher)
        return compose.onNode(matcher).performScrollTo().assertIsDisplayed()
    }

    private fun detailTextFits(layout: TextLayoutResult): Boolean =
        layout.lineCount <= layout.layoutInput.maxLines && (0 until layout.lineCount).all { line ->
            !layout.isLineEllipsized(line) && layout.getLineRight(line) - layout.getLineLeft(line) <= layout.size.width + 1f &&
                layout.getLineBottom(line) <= layout.size.height + 1f
        }

    private fun assertDetailTextFits(width: Int) {
        val nodes = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .fetchSemanticsNodes()
        compose.runOnIdle {
            nodes.forEach { node ->
                val layouts = mutableListOf<TextLayoutResult>()
                node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
                val participantName = node.config.getOrElse(SemanticsProperties.TestTag) { "" }.startsWith("attendee_name_")
                assertTrue("Visible detail text must not clip: ${layouts.map { it.layoutInput.text.text }}",
                    layouts.all { detailTextFits(it) || participantName && it.lineCount == 1 })
                assertTrue("Text stays inside viewport", node.boundsInRoot.left >= 0f && node.boundsInRoot.right <= width.toFloat())
            }
        }
    }

    @Test
    fun eventDetailsCommentReactionStatePersistsAndRetainsSnapshotOnFailure() {
        val api = mockk<TimeLeafApi>(relaxed = true)
        val dao = mockk<EventDao>(relaxed = true)
        val comments = mockk<CommentsRepository>(relaxed = true)
        val reactions = mockk<ReactionsRepository>(relaxed = true)
        val cached = com.timeleaf.data.db.entity.EventEntity(
            id = "event", calendarId = "family", createdBy = "alex", title = "Dinner", description = null,
            startAt = Instant.parse("2026-10-20T12:00:00Z"), endAt = Instant.parse("2026-10-20T13:00:00Z"),
            allDay = false, location = null, recurrenceRule = null, status = "confirmed", version = 1,
            syncedAt = null, isDirty = false, createdAt = Instant.parse("2026-10-18T09:00:00Z"),
            updatedAt = Instant.parse("2026-10-18T09:00:00Z"))
        val user = UserDto(
            id = "alex", username = "alex", email = null, displayName = "Alex",
            avatarUrl = null, timezone = "UTC", createdAt = "2026-10-18T09:00:00Z",
            updatedAt = "2026-10-18T09:00:00Z",
        )
        every { dao.observeEvent("event") } returns MutableStateFlow(cached)
        coEvery { dao.getEventById("event") } returns cached
        every { comments.observe("event") } returns MutableStateFlow(CommentsRepository.State())
        every { reactions.observe("event") } returns MutableStateFlow(ReactionsRepository.State())
        coEvery { api.getEvent("event") } returns ApiResponse(null, null)
        coEvery { api.getMe() } returns ApiResponse(user, null)
        coEvery { api.getPeople() } returns ApiResponse(listOf(PersonDto("alex", "alex", "Alex", true)), null)
        coEvery { api.getEventAttendees("event") } returns ApiResponse(emptyList(), null)
        coEvery { api.getEventAttachments("event") } returns ApiResponse(emptyList(), null)
        coEvery { api.getCalendarMembers("family") } returns ApiResponse(null, null)
        coEvery { api.getCommentReactions("event", "comment") } returns ApiResponse(emptyList(), null)
        coEvery { api.addCommentReaction("event", "comment", AddReactionRequest("👍")) } returns ApiResponse(
            listOf(EventReactionAggregateDto("👍", 1, true, listOf("alex"))), null)
        coEvery { api.removeCommentReaction("event", "comment", "👍") } throws java.io.IOException("Offline")
        coEvery { api.getCommentReactionPeople("event", "comment", "👍", null) } returns ApiResponse(
            ReactionPeoplePageDto(listOf(ReactionPersonDto("alex", "Alex")), null), null)
        content(false, 1f) { Text("Reaction state") }
        lateinit var viewModel: EventDetailViewModel
        compose.runOnIdle {
            viewModel = EventDetailViewModel(
                SavedStateHandle(mapOf("eventId" to "event")), comments, reactions, dao, api,
                mockk<MutationQueue>(relaxed = true),
                mockk<EventAttachmentRepository>(relaxed = true),
            )
        }
        try {
            compose.waitUntil { viewModel.event.value != null && viewModel.currentUserId.value == "alex" }
            compose.runOnIdle { viewModel.loadCommentReactions("comment") }
            compose.waitUntil { viewModel.commentReactions.value["comment"]?.loading == false }
            compose.runOnIdle { viewModel.toggleCommentReaction("comment", "👍") }
            compose.waitUntil { viewModel.commentReactions.value["comment"]?.aggregates?.singleOrNull()?.reactedByMe == true }
            compose.runOnIdle { viewModel.toggleCommentReaction("comment", "👍") }
            compose.waitUntil { viewModel.commentReactions.value["comment"]?.error != null }
            compose.runOnIdle {
                assertEquals(1, viewModel.commentReactions.value["comment"]?.aggregates?.single()?.count)
                assertTrue(viewModel.commentReactions.value["comment"]?.aggregates?.single()?.reactedByMe == true)
                viewModel.showReactionPeople("comment", "👍")
            }
            compose.waitUntil { viewModel.reactionPeople.value?.people?.size == 1 }
            compose.runOnIdle {
                assertEquals("Alex", viewModel.reactionPeople.value?.people?.single()?.displayName)
                viewModel.dismissReactionPeople()
                assertEquals(null, viewModel.reactionPeople.value)
            }
        } finally { compose.runOnIdle { viewModel.viewModelScope.cancel() } }
    }

    @Test
    fun eventDetailsOfflineRefreshKeepsCacheAndClearsOnRetry() {
        val api = mockk<TimeLeafApi>(relaxed = true)
        val dao = mockk<EventDao>(relaxed = true)
        val comments = mockk<CommentsRepository>(relaxed = true)
        val reactions = mockk<ReactionsRepository>(relaxed = true)
        val dto = EventDto(
            id = "event", calendarId = "family", createdBy = "alex", title = "Cached weekend",
            description = null, startAt = "2026-10-20T12:00:00Z", endAt = "2026-10-20T13:00:00Z",
            allDay = false, location = null, url = null, labelColor = null, recurrenceRule = null,
            recurrenceUntil = null, reminderOffsets = emptyList(), status = "confirmed", version = 1,
            createdAt = "2026-10-18T09:00:00Z", updatedAt = "2026-10-18T09:00:00Z", visibility = "full",
        )
        val cached = dto.toEntity()
        every { dao.observeEvent("event") } returns MutableStateFlow(cached)
        coEvery { dao.getEventById("event") } returns cached
        every { comments.observe("event") } returns MutableStateFlow(CommentsRepository.State())
        every { reactions.observe("event") } returns MutableStateFlow(ReactionsRepository.State())
        coEvery { api.getEvent("event") } throws java.io.IOException("Offline")
        coEvery { api.getMe() } returns ApiResponse(null, null)
        coEvery { api.getEventAttachments("event") } returns ApiResponse(emptyList(), null)
        coEvery { api.getCalendarMembers("family") } returns ApiResponse(null, null)
        content(false, 1f) { Text(dto.title) }
        lateinit var viewModel: EventDetailViewModel
        compose.runOnIdle {
            viewModel = EventDetailViewModel(
                SavedStateHandle(mapOf("eventId" to "event")), comments, reactions, dao, api,
                mockk<MutationQueue>(relaxed = true),
                mockk<EventAttachmentRepository>(relaxed = true),
            )
        }
        try {
            compose.waitUntil { viewModel.offline.value && viewModel.event.value != null }
            compose.runOnIdle {
                assertEquals("Cached weekend", viewModel.event.value?.title)
                assertTrue(!viewModel.eventLoading.value)
            }
            coEvery { api.getEvent("event") } returns ApiResponse(dto, null)
            compose.runOnIdle { viewModel.reload() }
            compose.waitUntil { !viewModel.offline.value && !viewModel.eventLoading.value }
            compose.runOnIdle { assertEquals("Cached weekend", viewModel.event.value?.title) }
        } finally {
            compose.runOnIdle { viewModel.viewModelScope.cancel() }
        }
    }

    @Test
    fun eventDetailsSingleDayAnd24HourPreferences() {
        val displayed = mutableStateOf(detailEvent().copy(
            title = "Weekend", description = null, startAt = Instant.parse("2026-10-20T14:30:00Z"),
            endAt = Instant.parse("2026-10-20T16:00:00Z"), canEdit = true, isDirty = false,
            recurrenceRule = "FREQ=DAILY;INTERVAL=3", recurrenceUntil = Instant.parse("2026-10-27T00:00:00Z"),
        ))
        val preferences = mutableStateOf(UserFormatPrefs.DEFAULT.copy(dateFormat = "eu_dot", timeFormat = "h24", timezone = "Asia/Tokyo"))
        content(false, 1f) {
            CompositionLocalProvider(LocalUserPreferences provides preferences.value) {
                EventDetailContent(event = displayed.value, attachments = emptyList(), attachmentsLoading = false)
            }
        }
        compose.onNodeWithText("20.10.2026").assertIsDisplayed()
        compose.onNodeWithText("21.10.2026").assertIsDisplayed()
        compose.onNodeWithText("23:30").assertIsDisplayed()
        compose.onNodeWithText("01:00").assertIsDisplayed()
        compose.onNodeWithText("Asia/Tokyo").assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.event_recurrence_until, "27.10.2026"), substring = true)
            .performScrollTo().assertIsDisplayed()
        compose.runOnIdle {
            displayed.value = detailEvent(true).copy(title = "Weekend", description = null,
                endAt = Instant.parse("2026-10-21T00:00:00Z"), canEdit = true, isDirty = false)
            preferences.value = preferences.value.copy(dateFormat = "iso", timezone = "America/Los_Angeles")
        }
        compose.onNodeWithTag("event_detail_heading").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("2026-10-20").assertCountEquals(1)
        compose.onNodeWithText("2026-10-19").assertDoesNotExist()
        compose.onNodeWithText("2026-10-21").assertDoesNotExist()
        compose.onNodeWithText(compose.activity.getString(R.string.event_read_only)).assertDoesNotExist()
        compose.onNodeWithText(compose.activity.getString(R.string.event_calendar)).assertDoesNotExist()
        compose.onNodeWithText(displayed.value.calendarId).assertDoesNotExist()
        assertDetailTextFits(360)
        screenshot("event-details-single-day", false, 360, 800, 1f)
    }

    @Test
    fun eventDetailsLimitedVisibilityDoesNotExposePrivateFields() {
        val displayed = mutableStateOf(detailEvent().copy(visibility = "busy"))
        content(true, 1.3f) {
            EventDetailContent(event = displayed.value, attachments = listOf(detailFile()), attachmentsLoading = false,
                calendarName = "Private calendar", eventActions = { Text("Private reactions") })
        }
        listOf("busy", "title", "none").forEach { visibility ->
            compose.runOnIdle { displayed.value = detailEvent().copy(visibility = visibility) }
            compose.onNodeWithText(if (visibility == "title") detailEvent().title else compose.activity.getString(R.string.event_visibility_busy)).assertIsDisplayed()
            if (visibility != "title") compose.onNodeWithText(detailEvent().title).assertDoesNotExist()
            compose.onNodeWithText(compose.activity.getString(R.string.event_read_only)).assertIsDisplayed()
            compose.onNodeWithText(compose.activity.getString(R.string.event_visibility_limited)).assertIsDisplayed()
            compose.onNodeWithText(detailEvent().description!!).assertDoesNotExist()
            compose.onNodeWithText(detailEvent().location!!).assertDoesNotExist()
            compose.onNodeWithText(detailEvent().url!!).assertDoesNotExist()
            compose.onNodeWithText("Private calendar").assertDoesNotExist()
            compose.onNodeWithText("Private reactions").assertDoesNotExist()
            compose.onNodeWithText(detailFile().originalName).assertDoesNotExist()
            compose.onNodeWithTag("event_detail_participation").assertDoesNotExist()
            compose.onNodeWithTag("event_detail_reminders").assertDoesNotExist()
            compose.onNodeWithText(compose.activity.getString(R.string.event_detail_section_comments)).assertDoesNotExist()
            assertDetailTextFits(360)
        }
        screenshot("event-details-limited", true, 360, 800, 1.3f)
    }

    @Test
    fun eventDetailsLoadingRetryAndAttachmentErrorsRemainReachable() {
        val displayed = mutableStateOf<Event?>(null)
        val loading = mutableStateOf(true)
        var retries = 0
        content(false, 1f) {
            EventDetailContent(event = displayed.value, eventLoading = loading.value,
                onRetryEvent = { displayed.value = detailEvent().copy(title = "Weekend", description = null) },
                attachments = emptyList(), attachmentsLoading = false, attachmentsError = true,
                onRetryAttachments = { retries++ })
        }
        compose.onNodeWithText(compose.activity.getString(R.string.event_detail_loading)).assertIsDisplayed()
        compose.runOnIdle { loading.value = false }
        compose.onNodeWithText(compose.activity.getString(R.string.event_detail_not_found)).assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.event_file_retry)).performClick()
        compose.onNodeWithText("Weekend").assertIsDisplayed()
        detailNode(hasText(compose.activity.getString(R.string.event_files_error))).assertIsDisplayed()
        detailNode(hasText(compose.activity.getString(R.string.event_file_retry))).performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun permissionBlockedLocalEventExplainsRetentionAndOffersRetry() {
        val event = detailEvent().copy(title = "Offline draft", isDirty = true)
        var retries = 0
        content(false, 1f) {
            EventDetailContent(
                event = event,
                attachments = emptyList(),
                attachmentsLoading = false,
                permissionBlocked = true,
                onRetryPermission = { retries++ },
            )
        }

        compose.onNodeWithText(
            compose.activity.getString(R.string.event_local_draft_permission_denied, event.title),
        ).assertIsDisplayed()
        compose.onNodeWithTag("event_permission_retry").performClick()
        compose.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun eventDetailsBusyAttachmentDisablesDirectOpen() {
        var opens = 0
        content(false, 1f) {
            EventDetailContent(event = detailEvent().copy(title = "Weekend", description = null),
                attachments = listOf(detailFile()), attachmentsLoading = false, busyAttachmentId = "file",
                onOpenAttachment = { opens++ })
        }
        detailNode(hasText(detailFile().originalName)).assertIsDisplayed().assertIsNotEnabled()
        compose.runOnIdle { assertEquals(0, opens) }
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

    @Test
    fun compactLightWeekHolidayAlignment() = weekHolidayAlignment(false, 360, 800)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun largeDarkWeekHolidayAlignmentWithLargeText() = weekHolidayAlignment(true, 480, 900, 1.3f)

    @Test
    fun weekViewLoadsEventsFromEveryDayOfTheWeek() {
        val monday = LocalDate.of(2026, 10, 19)
        val zone = ZoneId.systemDefault()
        val events = (0..6).map { offset ->
            val day = monday.plusDays(offset.toLong())
            Event(
                id = "week-day-$offset",
                calendarId = "family",
                createdBy = "alex",
                title = "Day ${offset + 1}",
                description = null,
                startAt = day.atTime(1, 0).atZone(zone).toInstant(),
                endAt = day.atTime(2, 0).atZone(zone).toInstant(),
                allDay = false,
                location = null,
                recurrenceRule = null,
                status = EventStatus.CONFIRMED,
                version = 1,
                syncedAt = null,
                isDirty = false,
            )
        }

        content(false, 1f) {
            WeekView(
                currentDate = monday.plusDays(2),
                eventsLoader = { weekStart -> eventsOverlappingWeek(events, weekStart, zone) },
                tasks = emptyList(),
                calendarsById = emptyMap(),
                fallbackColor = MaterialTheme.colorScheme.primary,
                onWeekChanged = {},
                onEventClick = {},
                onTaskClick = {},
                onCreateAt = { _, _ -> },
            )
        }

        events.forEach { event ->
            compose.onNodeWithTag("week-event-${event.id}", useUnmergedTree = true).assertIsDisplayed()
        }
    }

    private fun weekHolidayAlignment(dark: Boolean, width: Int, height: Int, fontScale: Float = 1f) {
        val monday = LocalDate.of(2026, 10, 19)
        val eventDay = monday.plusDays(1)
        val freeHolidayDay = monday.plusDays(3)
        val event = Event(
            id = "week-holiday-event",
            calendarId = "family",
            createdBy = "alex",
            title = "All-day team session",
            description = null,
            startAt = eventDay.atStartOfDay(ZoneOffset.UTC).toInstant(),
            endAt = eventDay.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant(),
            allDay = true,
            location = null,
            recurrenceRule = null,
            status = EventStatus.CONFIRMED,
            version = 1,
            syncedAt = null,
            isDirty = false,
        )
        val collidingHoliday = GermanPublicHoliday(eventDay, "Collision holiday", GermanFederalStates.codes)
        val freeHoliday = GermanPublicHoliday(freeHolidayDay, "A very long regional holiday name", setOf("BE"))
        val task = Task(
            id = "week-holiday-task",
            calendarId = "family",
            createdBy = "alex",
            assignedTo = null,
            title = "Task below collision",
            description = null,
            priority = TaskPriority.MEDIUM,
            dueDate = eventDay,
            status = TaskStatus.OPEN,
            version = 1,
        )
        content(dark, fontScale) {
            WeekView(
                currentDate = monday.plusDays(2),
                eventsLoader = { listOf(event) },
                tasks = listOf(task),
                calendarsById = emptyMap(),
                fallbackColor = MaterialTheme.colorScheme.primary,
                onWeekChanged = {},
                onEventClick = {},
                onTaskClick = {},
                onCreateAt = { _, _ -> },
                holidays = listOf(collidingHoliday, freeHoliday),
            )
        }

        val eventBounds = compose.onNodeWithTag(
            "span-event-${event.id}",
            useUnmergedTree = true,
        ).fetchSemanticsNode().boundsInRoot
        val collidingBounds = compose.onNodeWithTag(
            "holiday-clip-${collidingHoliday.date}-${collidingHoliday.name}",
            useUnmergedTree = true,
        ).fetchSemanticsNode().boundsInRoot
        val freeBounds = compose.onNodeWithTag(
            "holiday-clip-${freeHoliday.date}-${freeHoliday.name}",
            useUnmergedTree = true,
        ).fetchSemanticsNode().boundsInRoot
        val taskBounds = compose.onNodeWithTag(
            "week-task-chip-${task.id}",
            useUnmergedTree = true,
        ).fetchSemanticsNode().boundsInRoot
        assertEquals(eventBounds.top, freeBounds.top)
        assertTrue(collidingBounds.top >= eventBounds.bottom)
        assertTrue(taskBounds.top >= collidingBounds.bottom)
        screenshot("week-holiday-alignment", dark, width, height, fontScale)
    }

    private fun spanningCalendars(dark: Boolean, width: Int, height: Int, fontScale: Float = 1f) {
        val firstDay = LocalDate.of(2026, 10, 16)
        val zone = ZoneId.systemDefault()
        val trip = Event("trip", "family", "alex", "Family trip", null,
            firstDay.atTime(18, 0).atZone(zone).toInstant(), firstDay.plusDays(5).atTime(10, 0).atZone(zone).toInstant(),
            false, null, labelColor = "#FF000080", recurrenceRule = null,
            status = EventStatus.CONFIRMED, version = 1, syncedAt = null, isDirty = false)
        val events = listOf(trip, trip.copy(id = "second", title = "Overlapping holiday with a long title", pinned = true,
            startAt = firstDay.plusDays(1).atStartOfDay(zone).toInstant()),
            trip.copy(id = "single", title = "Coffee", startAt = firstDay.atTime(12, 0).atZone(zone).toInstant(),
                endAt = firstDay.atTime(13, 0).atZone(zone).toInstant()))
        val calendar = CalendarEntity("family", "alex", "Family", "#00FF00", null,
            false, null, createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH)
        var week by mutableStateOf(false)
        var selected: LocalDate? = null
        var clicked: Event? = null
        content(dark, fontScale) {
            Column {
                TextButton(onClick = { week = !week }) { Text(if (week) "Month" else "Week") }
                Box(modifier = Modifier.weight(1f)) {
                    if (week) WeekView(firstDay, { events }, emptyList(), mapOf("family" to calendar), MaterialTheme.colorScheme.primary,
                        {}, { clicked = it }, {}, { _, _ -> })
                    else MonthView(YearMonth.from(firstDay), events, emptyList(), mapOf("family" to calendar), MaterialTheme.colorScheme.primary,
                        onDateClick = { selected = it })
                }
            }
        }
        val monthBars = compose.onAllNodesWithText("Family trip", substring = true, useUnmergedTree = true)
        monthBars.assertCountEquals(2)
        compose.onAllNodesWithTag("span-event-trip", useUnmergedTree = true).assertCountEquals(2)
        compose.onAllNodesWithTag("span-calendar-marker-trip", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithTag("month-event-fill-single", useUnmergedTree = true).assertIsDisplayed()
        compose.onAllNodesWithTag("month-calendar-marker-single", useUnmergedTree = true).assertCountEquals(0)
        fun assertSpanTitle(compact: Boolean) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onAllNodesWithText("Family trip", substring = true, useUnmergedTree = true).onFirst()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> action(layouts) }
            val layout = layouts.single()
            assertEquals(if (compact) TextAlign.Start else TextAlign.Center, layout.layoutInput.style.textAlign)
            if (compact) {
                assertEquals("Compact week titles start at the text box edge", 0f, layout.getLineLeft(0), 1f)
            } else {
                assertEquals("Title glyphs must be centered within their text box", layout.size.width / 2f,
                    (layout.getLineLeft(0) + layout.getLineRight(0)) / 2f, 1f)
            }
            assertEquals(1, layout.lineCount)
            val longLayouts = mutableListOf<TextLayoutResult>()
            compose.onAllNodesWithText("Overlapping holiday with a long title", substring = true, useUnmergedTree = true).onFirst()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { action -> action(longLayouts) }
            val longLayout = longLayouts.single()
            assertEquals("Long spanning titles use the expected overflow for their view",
                if (compact) androidx.compose.ui.text.style.TextOverflow.Ellipsis else androidx.compose.ui.text.style.TextOverflow.Clip,
                longLayout.layoutInput.overflow)
            assertEquals(false, longLayout.layoutInput.softWrap)
            assertEquals(1, longLayout.lineCount)
        }
        assertSpanTitle(compact = false)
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
        compose.onNodeWithTag("week-event-single", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("week-calendar-marker-single", useUnmergedTree = true).assertIsDisplayed()
        assertSpanTitle(compact = true)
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
        val monthDescription = compose.activity.getString(
            R.string.calendar_view_menu_description,
            compose.activity.getString(R.string.calendar_view_month),
        )
        compose.onNodeWithContentDescription(monthDescription).performClick()
        compose.onNodeWithText("Month").assertIsSelected()
        compose.onNodeWithText("Week").performClick()
        compose.onNodeWithText("Week").assertDoesNotExist()
        val weekDescription = compose.activity.getString(
            R.string.calendar_view_menu_description,
            compose.activity.getString(R.string.calendar_view_week),
        )
        compose.onNodeWithContentDescription(weekDescription).performClick()
        compose.onNodeWithText("Week").assertIsSelected()
        compose.onNodeWithText("Day").performClick()
        val dayDescription = compose.activity.getString(
            R.string.calendar_view_menu_description,
            compose.activity.getString(R.string.calendar_view_day),
        )
        compose.onNodeWithContentDescription(dayDescription).performClick()
        compose.onNodeWithText("Day").assertIsSelected()
        compose.onNodeWithText("Month").performClick()
        compose.onNodeWithContentDescription(monthDescription).assertIsDisplayed()
        compose.onNodeWithText("Month").assertDoesNotExist()
    }

    @Test
    fun fiveWeekCalendarUsesTallerCells() = crowdedMonth(YearMonth.of(2026, 10), visibleEvents = 8)

    @Test
    fun sixWeekCalendarFitsWithoutScrolling() = crowdedMonth(YearMonth.of(2026, 3), visibleEvents = 6)

    @Test
    fun sixWeekCalendarReservesOverflowWithLargeText() =
        crowdedMonth(YearMonth.of(2026, 3), visibleEvents = 4, fontScale = 1.3f)

    @Test
    fun denseNovember360Light() = denseNovember(false, 360, 800, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun denseNovember360Dark() = denseNovember(true, 360, 800, 1f)

    @Test
    fun denseNovember360LightLargeText() = denseNovember(false, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun denseNovember360DarkLargeText() = denseNovember(true, 360, 800, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun denseNovember480Light() = denseNovember(false, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun denseNovember480Dark() = denseNovember(true, 480, 900, 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun denseNovember480LightLargeText() = denseNovember(false, 480, 900, 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun denseNovember480DarkLargeText() = denseNovember(true, 480, 900, 1.3f)

    private fun denseNovember(dark: Boolean, width: Int, height: Int, fontScale: Float) {
        val firstDay = LocalDate.of(2026, 10, 29)
        val zone = ZoneId.systemDefault()
        val trip = Event("trip", "family", "alex", "A long calendar event title", null,
            firstDay.atStartOfDay(zone).toInstant(), firstDay.plusDays(11).atStartOfDay(zone).toInstant(),
            false, null, recurrenceRule = null, status = EventStatus.CONFIRMED,
            version = 1, syncedAt = null, isDirty = false)
        val events = (1..4).map { trip.copy(id = "trip-$it", title = "Long calendar event $it") }
        var selected: LocalDate? = null
        content(dark, fontScale) {
            Column {
                Box(Modifier.height(540.dp)) {
                    MonthView(YearMonth.of(2026, 11), events, emptyList(), emptyMap(),
                        MaterialTheme.colorScheme.primary, onDateClick = { selected = it })
                }
            }
        }
        screenshot("month-dense-november", dark, width, height, fontScale)
        val visible = if (fontScale == 1f) 4 else 2
        for (index in 1..visible) {
            val bars = compose.onAllNodesWithContentDescription("Long calendar event $index,", substring = true)
            bars.assertCountEquals(2)
            bars.fetchSemanticsNodes().forEachIndexed { week, bar ->
                val date = firstDay.plusDays(if (week == 0) 0 else 4)
                val cell = compose.onNodeWithContentDescription(
                    date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)),
                ).fetchSemanticsNode().boundsInRoot
                assertTrue("Event bars must stay within their week row", bar.boundsInRoot.bottom <= cell.bottom)
            }
        }
        if (fontScale > 1f) {
            compose.onAllNodesWithText("+2 more", useUnmergedTree = true).onFirst().assertIsDisplayed()
        } else {
            compose.onAllNodesWithText("+2 more", useUnmergedTree = true).assertCountEquals(0)
        }
        compose.onAllNodesWithContentDescription("Long calendar event 1,", substring = true).onFirst().performClick()
        compose.runOnIdle { assertEquals(firstDay.plusDays(2), selected) }
    }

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
        val holiday = GermanPublicHoliday(
            date = day,
            name = "A statutory holiday with a long name",
            applicableStates = GermanFederalStates.codes,
        )
        var density by mutableStateOf(MonthDensity.STANDARD)
        var selected: LocalDate? = null
        content(dark, fontScale) {
            CompositionLocalProvider(LocalUserPreferences provides UserFormatPrefs.DEFAULT.copy(monthDensity = density)) {
                Column {
                    TextButton(onClick = { density = MonthDensity.COMPACT }) { Text("Compact density") }
                    Box(Modifier.weight(1f)) {
                        MonthView(YearMonth.from(day), events, emptyList(), emptyMap(), MaterialTheme.colorScheme.primary,
                            onDateClick = { selected = it }, holidays = listOf(holiday))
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
            val dateDescription = day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))
            val cell = compose.onNodeWithContentDescription("$dateDescription, ${holiday.name}")
                .assertHasClickAction()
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
            val holidayBounds = compose.onNodeWithTag(
                "holiday-clip-${holiday.date}-${holiday.name}",
                useUnmergedTree = true,
            ).fetchSemanticsNode().boundsInRoot
            val eventFill = (1..12).map { hasTestTag("month-event-fill-density-$it") }.reduce { a, b -> a or b }
            val eventBounds = compose.onAllNodes(eventFill, useUnmergedTree = true).fetchSemanticsNodes()
            assertTrue("At least one event fill must be visible", eventBounds.isNotEmpty())
            eventBounds.forEach { assertEquals(holidayBounds.height, it.boundsInRoot.height) }
            screenshot("month-density-${density.name.lowercase()}", dark, width, height, fontScale)
            return visible
        }
        val standardCount = verifyAndCapture()
        compose.onNodeWithText("Compact density").performClick()
        assertTrue("Compact must not fit fewer events", verifyAndCapture() >= standardCount)
    }

    @Test
    fun settingsDensityIsPersistedOnlyOnSaveAndReflectedOnHome() {
        val repository = UserPreferencesRepository(compose.activity.applicationContext)
        runBlocking { repository.setMonthDensity(MonthDensity.STANDARD) }
        every { SessionStore.displayName(any()) } returns "Alex"
        every { SessionStore.email(any()) } returns "alex@example.invalid"
        every { SessionStore.themeMode(any()) } returns ThemeMode.SYSTEM
        every { SessionStore.setThemeMode(any(), any()) } returns Unit
        try {
            content(false, 1f) {
                val preferences by repository.prefsFlow.collectAsState(UserFormatPrefs.DEFAULT)
                var themeMode by remember { mutableStateOf(ThemeMode.SYSTEM) }
                var showAppearance by remember { mutableStateOf(true) }
                CompositionLocalProvider(LocalUserPreferences provides preferences) {
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f)) {
                            if (showAppearance) {
                                com.timeleaf.ui.settings.AppearanceScreen(rememberNavController(), themeMode, { themeMode = it }, repository)
                            } else {
                                SettingsScreen(rememberNavController(), themeMode)
                            }
                        }
                        TextButton(onClick = { showAppearance = false }) { Text("Go home") }
                    }
                }
            }
            compose.onNodeWithText("Everything is saved").assertDoesNotExist()
            compose.onNodeWithText("Standard").assertIsSelected()
            compose.onNodeWithText("Compact").performClick()
            compose.onNodeWithText("Compact").assertIsSelected()
            compose.waitForIdle()
            assertEquals("Density must not persist before Save", MonthDensity.STANDARD, runBlocking { repository.prefsFlow.first().monthDensity })
            compose.onNodeWithText("Discard").assertIsDisplayed()
            compose.onNodeWithText("Save changes").assertIsEnabled().performClick()
            compose.waitUntil(5_000) {
                runBlocking { repository.prefsFlow.first().monthDensity == MonthDensity.COMPACT }
            }
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Saved").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Saved").assertIsDisplayed()
            compose.onNodeWithText("Everything is saved").assertDoesNotExist()
            compose.onNodeWithText("Go home").performClick()
            compose.onNodeWithText("System default theme · Compact month view").assertIsDisplayed()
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
        lateinit var navigation: NavHostController
        content(dark = false, fontScale = 1f) {
            val controller = rememberNavController()
            navigation = controller
            val entry by controller.currentBackStackEntryAsState()
            Scaffold(bottomBar = { BottomNavigationBar(controller, entry?.destination?.route) }) { padding ->
                NavHost(controller, startDestination = Screen.Calendar.route, modifier = Modifier.padding(padding)) {
                    composable(Screen.Calendar.route) { Text("Calendar content") }
                    composable(Screen.Tasks.route) {
                        var taskState by rememberSaveable { mutableStateOf("Task content") }
                        Column {
                            Text(taskState)
                            TextButton(onClick = { taskState = "Task state retained" }) { Text("Change task state") }
                        }
                    }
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
        compose.onNode(hasText("Settings") and hasClickAction()).performClick()
        compose.onNodeWithText("Profile content").assertIsDisplayed()
        compose.onNode(hasText("Tasks") and hasClickAction()).performClick()
        compose.onNodeWithText("Task content").assertIsDisplayed()
        compose.onNodeWithText("Change task state").performClick()
        compose.onNode(hasText("Settings") and hasClickAction()).performClick()
        compose.onNodeWithText("Open profile").assertIsDisplayed()
        compose.onNode(hasText("Tasks") and hasClickAction()).performClick()
        compose.onNodeWithText("Task state retained").assertIsDisplayed()
        compose.runOnIdle { assertTrue(navigation.popBackStack()) }
        compose.onNodeWithText("Calendar content").assertIsDisplayed()
        compose.runOnIdle { assertEquals(Screen.Calendar.route, navigation.currentDestination?.route) }
    }

    @Test
    fun unsavedChangesGuardRequiresExplicitDiscardBeforeNavigation() {
        val guard = com.timeleaf.ui.shared.UnsavedChangesGuard()
        var dirty = true
        var navigationCount = 0
        guard.register(isDirty = true, saving = false, discard = { dirty = false })
        content(dark = false, fontScale = 1f) {
            com.timeleaf.ui.shared.UnsavedChangesGuardDialog(guard)
        }

        guard.requestLeave { navigationCount++ }
        compose.onNodeWithText("Continue editing").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(0, navigationCount)
            assertTrue(dirty)
        }

        guard.requestLeave { navigationCount++ }
        compose.onNodeWithText("Discard changes").assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(1, navigationCount)
            assertEquals(false, dirty)
        }

        dirty = true
        guard.register(isDirty = true, saving = true, discard = { dirty = false })
        guard.requestLeave { navigationCount++ }
        compose.onNodeWithText("Saving changes").assertIsDisplayed()
        compose.onNodeWithText("Continue editing").performClick()
        compose.runOnIdle {
            assertEquals(1, navigationCount)
            assertEquals(true, dirty)
        }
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
    fun compactLightMemoDiscussion() = memoDiscussion(dark = false, fontScale = 1f)

    @Test
    @Config(qualifiers = "en-rUS-w360dp-h800dp-night-mdpi")
    fun compactDarkMemoDiscussion() = memoDiscussion(dark = true, fontScale = 1f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun largeLightMemoDiscussion() = memoDiscussion(dark = false, fontScale = 1.3f)

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun largeDarkMemoDiscussion() = memoDiscussion(dark = true, fontScale = 1.3f)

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
        var submitted: String? = null
        content(dark = true, fontScale = 1f) {
            var text by remember { mutableStateOf("") }
            Scaffold(
                bottomBar = {
                    MemoComposer(
                        text = text,
                        onTextChange = { text = it },
                        enabled = true,
                        isSending = false,
                        onAdd = { submitted = text },
                        focusRequester = remember { FocusRequester() },
                    )
                },
            ) { contentPadding ->
                Box(Modifier.padding(contentPadding))
            }
        }

        compose.onNodeWithText("Add a memo…").performTextInput("Keep this note")
        compose.onNodeWithText("Keep this note").assertIsDisplayed()
        compose.onNodeWithContentDescription("Add memo").performClick()
        compose.runOnIdle { assertEquals("Keep this note", submitted) }
    }

    private fun memoDiscussion(dark: Boolean, fontScale: Float) {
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

    private fun content(dark: Boolean = false, fontScale: Float = 1f, body: @Composable () -> Unit) {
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
            Column(Modifier.fillMaxSize()) {
                CompactTopAppBar(title = { Text(compose.activity.getString(R.string.tasks_title)) })
                TaskFilterRows(
                    filter = setOf(TaskStatus.OPEN),
                    dueDateFilter = dueDateFilter,
                    onStatusToggle = {},
                    onDueDateFilterChange = { dueDateFilter = it },
                )
                HorizontalDivider()
                if (dueDateFilter == TaskDueDateFilter.ALL || dueDateFilter == TaskDueDateFilter.NO_DUE_DATE) {
                    TaskCard(task = sampleTask().copy(dueDate = null), onStatusChange = {}, onEdit = {})
                }
            }
        }

        compose.onNodeWithText("Status: To Do").assertIsDisplayed()
        compose.onNodeWithText("Due: All due dates").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Wochenplan").assertIsDisplayed()
        val dueLabel = compose.onNodeWithText("Due: All due dates", useUnmergedTree = true)
            .captureToImage().asAndroidBitmap()
        val duePixels = IntArray(dueLabel.width * dueLabel.height)
        dueLabel.getPixels(duePixels, 0, dueLabel.width, 0, 0, dueLabel.width, dueLabel.height)
        val labelBackground = duePixels.first()
        assertTrue(
            "Due filter label must render visible pixels",
            duePixels.count { it != labelBackground } > duePixels.size / 100,
        )
        screenshot("task-due-date-filters", dark, width, height, fontScale)
        compose.onNodeWithText("Due: All due dates").performClick()
        compose.onNodeWithText("All due dates").assertIsSelected()
        listOf("Today", "Next 7 days", "Overdue", "No due date").forEach { label ->
            compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithText("Today").performScrollTo().performClick()
        compose.onNodeWithText("Due: Today").assertIsDisplayed().performClick()
        compose.onNodeWithText("Today").assertIsSelected()
        compose.onNodeWithText("No due date").performScrollTo().performClick()
        compose.onNodeWithText("Due: No due date").assertIsDisplayed()
    }

    private fun login(dark: Boolean, width: Int, height: Int, fontScale: Float = 1f) {
        content(dark, fontScale) {
            LoginScreen(rememberNavController())
        }
        val usernameLabel = compose.activity.getString(R.string.login_username)
        val passwordLabel = compose.activity.getString(R.string.login_password)
        val createAccount = compose.activity.getString(R.string.login_create_account)
        val showPassword = compose.activity.getString(R.string.login_show_password)
        val hidePassword = compose.activity.getString(R.string.login_hide_password)
        val signIn = compose.activity.getString(R.string.login_title)
        val missingCredentials = compose.activity.getString(R.string.login_missing_credentials)
        compose.onNodeWithText(usernameLabel).assertIsDisplayed()
        compose.onNodeWithText(passwordLabel).assertIsDisplayed()
        compose.onNodeWithText(createAccount).performScrollTo()
            .assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithContentDescription(showPassword)
            .performScrollTo().performClick()
        compose.onNodeWithContentDescription(hidePassword)
            .assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription(showPassword).assertIsDisplayed()
        screenshot("login", dark, width, height, fontScale)

        compose.onNode(hasText(signIn) and hasClickAction())
            .performScrollTo().assertIsEnabled().performClick()
        compose.onNodeWithText(missingCredentials)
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
        compose.onNode(hasText("Daily") and hasClickAction()).performClick()
        compose.onAllNodesWithText("Daily").onFirst().assertIsDisplayed()
        compose.runOnIdle { assertEquals("FREQ=DAILY", currentRule) }

        compose.onNode(hasText("Daily") and hasClickAction()).performClick()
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
            var fontScale by remember { mutableFloatStateOf(1f) }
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
        val tasks = compose.onNodeWithText(compose.activity.getString(R.string.calendar_show_tasks))
        tasks.assertIsOff().assertIsDisplayed().performClick().assertIsOn()
        screenshot("widget-content-picker", dark, width, height, 1f)
        compose.onNodeWithText("Larger text").performClick()
        tasks.assertIsDisplayed().assertIsOn().performClick().assertIsOff()
        screenshot("widget-content-picker", dark, width, height, 1.3f)
    }

    private fun calendarTaskFilter(dark: Boolean, width: Int, height: Int) {
        val context = compose.activity
        var hasCalendars by mutableStateOf(true)
        context.getSharedPreferences("timeleaf_calendar_filter", Context.MODE_PRIVATE)
            .edit(commit = true) { clear() }
        assertTrue(CalendarFilterPrefs.getShowTasks(context))
        content(dark, 1f) {
            var showTasks by remember { mutableStateOf(CalendarFilterPrefs.getShowTasks(context)) }
            var selectedPerson by remember { mutableStateOf(false) }
            var hiddenCalendars by remember { mutableStateOf(emptySet<String>()) }
            var filtersExpanded by rememberSaveable { mutableStateOf(true) }
            var fontScale by remember { mutableFloatStateOf(1f) }
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                Column(Modifier.fillMaxSize()) {
                    CalendarSelectionPanel(
                        expanded = filtersExpanded,
                        onExpandedChange = { filtersExpanded = it },
                        collapsedSummary = context.getString(
                            R.string.calendar_filters_summary,
                            if (selectedPerson) 1 else 0,
                            hiddenCalendars.size,
                            context.getString(if (showTasks) R.string.calendar_filter_enabled else R.string.calendar_filter_disabled),
                        ),
                        expandedStatus = {
                            CalendarRefreshStatus(
                                message = context.getString(R.string.calendar_refresh_failed),
                                isFailure = true,
                                retryAvailable = true,
                                retryLabel = context.getString(R.string.calendar_retry),
                                onRetry = {},
                                compact = true,
                            )
                        },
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
                    if (!filtersExpanded) {
                        CalendarRefreshStatus(
                            message = context.getString(R.string.calendar_refresh_failed),
                            isFailure = true,
                            retryAvailable = true,
                            retryLabel = context.getString(R.string.calendar_retry),
                            onRetry = {},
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
            val taskBounds = filter.assertIsDisplayed().assertHasClickAction().fetchSemanticsNode().touchBoundsInRoot
            val personBounds = person.assertIsDisplayed().assertHasClickAction().fetchSemanticsNode().touchBoundsInRoot
            assertTrue("Task chip keeps a 48dp touch target", taskBounds.width >= 48f && taskBounds.height >= 48f)
            assertTrue("People chip keeps a 48dp touch target", personBounds.width >= 48f && personBounds.height >= 48f)
            assertTrue("Task target stays within the viewport", taskBounds.left >= 0f && taskBounds.right <= width)
            assertTrue("People and task targets do not overlap", personBounds.bottom <= taskBounds.top)
            assertSameVisibleChipHeight("People and task chips", person, filter)
            if (withCalendar) {
                val calendarBounds = calendar.assertIsDisplayed().assertHasClickAction().fetchSemanticsNode().touchBoundsInRoot
                assertTrue("Calendar chip keeps a 48dp touch target", calendarBounds.width >= 48f && calendarBounds.height >= 48f)
                assertEquals("Task and first calendar align in one row", taskBounds.center.y, calendarBounds.center.y, 0.5f)
                assertTrue("Task comes first without overlapping the calendar target", taskBounds.right <= calendarBounds.left)
                assertTrue("First calendar stays within the viewport", calendarBounds.right <= width)
                assertSameVisibleChipHeight("People and calendar chips", person, calendar)
            }
            val labels = if (withCalendar) listOf(context.getString(R.string.calendar_filters_tasks), "Family")
                else listOf(context.getString(R.string.calendar_filters_tasks))
            labels.forEach { label ->
                val layouts = mutableListOf<TextLayoutResult>()
                val labelNode = compose.onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed()
                labelNode
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                assertTrue("Filter label must fit on one line: $label", layouts.isNotEmpty() && layouts.all { it.lineCount == 1 })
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
        context.getSharedPreferences("timeleaf_calendar_filter", Context.MODE_PRIVATE)
            .edit(commit = true) { clear() }
    }

    private fun assertSameVisibleChipHeight(
        label: String,
        first: SemanticsNodeInteraction,
        second: SemanticsNodeInteraction,
    ) {
        val firstHeight = first.fetchSemanticsNode().boundsInRoot.height
        val secondHeight = second.fetchSemanticsNode().boundsInRoot.height
        assertTrue("$label match in visible height ($firstHeight vs $secondHeight)", maxOf(firstHeight, secondHeight) - minOf(firstHeight, secondHeight) <= 1)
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
        val activityView = compose.activity.findViewById<View>(android.R.id.content)
        compose.runOnIdle {
            bitmap = createBitmap(activityView.width, activityView.height, Bitmap.Config.ARGB_8888)
            activityView.draw(Canvas(bitmap))
        }
        assertEquals("Screenshot width", width, bitmap.width)
        assertEquals("Screenshot height", height, bitmap.height)
        if (compose.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty()) {
            val interaction = compose.onNode(isDialog())
            val node = interaction.fetchSemanticsNode()
            var left = 0
            var top = 0
            var captureWidth = 0
            var captureHeight = 0
            compose.runOnIdle {
                val dialogRoot = (node.root as ViewRootForTest).view
                val dialogLocation = IntArray(2)
                val activityLocation = IntArray(2)
                dialogRoot.getLocationOnScreen(dialogLocation)
                activityView.getLocationOnScreen(activityLocation)
                val bounds = node.boundsInRoot
                val boundsLeft = bounds.left.roundToInt()
                val boundsTop = bounds.top.roundToInt()
                left = dialogLocation[0] + boundsLeft - activityLocation[0]
                top = dialogLocation[1] + boundsTop - activityLocation[1]
                captureWidth = bounds.right.roundToInt() - boundsLeft
                captureHeight = bounds.bottom.roundToInt() - boundsTop
            }
            val dialog = interaction.captureToImage().asAndroidBitmap()
            assertEquals("Dialog screenshot width matches its bounds", captureWidth, dialog.width)
            assertEquals("Dialog screenshot height matches its bounds", captureHeight, dialog.height)
            compositeDialogCapture(bitmap, dialog, left, top)
        }
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        assertTrue("Compose capture must be opaque", pixels.all { (it ushr 24) == 255 })
        val background = pixels.first()
        val nonBackgroundPixels = pixels.count { it != background }
        assertTrue(
            "Compose capture must contain visible UI, not a blank surface " +
                "($nonBackgroundPixels of ${pixels.size} pixels differ from the background; " +
                "need more than ${pixels.size / 100})",
            nonBackgroundPixels > pixels.size / 100,
        )
        val theme = if (dark) "dark" else "light"
        val output = File("build/reports/design/$surface-${width}x$height-$theme-font$fontScale.png")
        assertTrue("Create screenshot directory", output.parentFile!!.let { it.isDirectory || it.mkdirs() })
        output.outputStream().use { stream ->
            assertTrue("Encode screenshot PNG", bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
        }
    }

    private fun compositeDialogCapture(activity: Bitmap, dialog: Bitmap, left: Int, top: Int) {
        val visibleLeft = maxOf(0, left)
        val visibleTop = maxOf(0, top)
        val visibleRight = minOf(activity.width, left + dialog.width)
        val visibleBottom = minOf(activity.height, top + dialog.height)
        val visibleWidth = visibleRight - visibleLeft
        val visibleHeight = visibleBottom - visibleTop
        assertTrue("Dialog capture must intersect the activity viewport", visibleWidth > 0 && visibleHeight > 0)
        val pixels = IntArray(visibleWidth * visibleHeight)
        dialog.getPixels(pixels, 0, visibleWidth, visibleLeft - left, visibleTop - top, visibleWidth, visibleHeight)
        val background = pixels.first()
        assertTrue(
            "Dialog capture must contain visible UI, not a blank surface",
            pixels.count { it != background } > pixels.size / 100,
        )
        // The dialog may extend beyond the activity; Canvas clips without scaling it.
        Canvas(activity).drawBitmap(dialog, left.toFloat(), top.toFloat(), null)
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