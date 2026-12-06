package com.timeleaf.ui.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.navigation.NavController
import com.timeleaf.data.db.entity.CalendarEntity
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.EventDto
import com.timeleaf.data.network.EventAttendeeDto
import com.timeleaf.data.network.PersonDto
import com.timeleaf.data.network.germanStatesForProfile
import com.timeleaf.data.repository.EventDeleteResult
import com.timeleaf.data.preferences.GermanPublicHolidayPreferences
import com.timeleaf.data.preferences.UserPreferencesRepository
import com.timeleaf.data.sync.EventConflictEvent
import com.timeleaf.domain.model.Event
import com.timeleaf.domain.model.GermanPublicHoliday
import com.timeleaf.domain.model.GermanPublicHolidays
import com.timeleaf.domain.model.Task
import com.timeleaf.util.expandTaskOccurrences
import com.timeleaf.domain.model.TaskStatus
import com.timeleaf.ui.eventDetailRoute
import com.timeleaf.ui.event.EVENT_DELETE_MESSAGE_KEY
import com.timeleaf.ui.tasks.TaskEditorDialog
import com.timeleaf.ui.conflict.ConflictDialog
import com.timeleaf.ui.util.apiErrorMessageResource
import com.timeleaf.ui.util.userFacingErrorMessage
import com.timeleaf.ui.settings.requiredData
import com.timeleaf.R
import com.timeleaf.ui.uiDeps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds
import kotlin.math.abs
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle as DateTextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import java.util.*

private val LocalDateStateSaver = Saver<LocalDate, String>(
    save = { it.toString() },
    restore = { LocalDate.parse(it) },
)

private val NullableLocalTimeStateSaver = Saver<LocalTime?, String>(
    save = { it?.toString().orEmpty() },
    restore = { value -> value.takeIf(String::isNotEmpty)?.let(LocalTime::parse) },
)

internal fun monthGridRange(month: YearMonth): Pair<LocalDate, LocalDate> {
    val first = month.atDay(1)
    val gridStart = first.minusDays((first.dayOfWeek.value - 1).toLong())
    val weekCount = (ChronoUnit.DAYS.between(gridStart, month.atEndOfMonth()).toInt() / 7) + 1
    return gridStart to gridStart.plusWeeks(weekCount.toLong())
}

internal fun monthPrefetchRange(month: YearMonth): Pair<LocalDate, LocalDate> {
    val previousGrid = monthGridRange(month.minusMonths(1))
    val nextGrid = monthGridRange(month.plusMonths(1))
    return previousGrid.first to nextGrid.second
}

internal fun weekPrefetchRange(weekStart: LocalDate): Pair<LocalDate, LocalDate> =
    weekStart.minusWeeks(1) to weekStart.plusWeeks(2)

internal fun eventsOverlappingWeek(
    events: List<Event>,
    weekStart: LocalDate,
    zone: ZoneId,
): List<Event> = events.filter { event ->
    (0..6).any { offset -> event.occursOn(weekStart.plusDays(offset.toLong()), zone) }
}

internal fun adjacentDayForHorizontalSwipe(currentDate: LocalDate, dragAmount: Float): LocalDate? = when {
    dragAmount < 0f && currentDate < LocalDate.MAX -> currentDate.plusDays(1)
    dragAmount > 0f && currentDate > LocalDate.MIN -> currentDate.minusDays(1)
    else -> null
}

internal data class CalendarLinkTarget(
    val date: LocalDate,
    val createEvent: Boolean,
    val openDayDetails: Boolean,
    val forceMonthView: Boolean,
)

internal fun parseCalendarLinkTarget(
    initialDate: String?,
    createEvent: Boolean,
    openDayDetails: Boolean,
    forceMonthView: Boolean,
): CalendarLinkTarget? {
    val date = initialDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
    return CalendarLinkTarget(date, createEvent, openDayDetails, forceMonthView)
}

/**
 * Remembers which visible calendar ranges were loaded since the last requested refresh. Swiping
 * then only loads ranges that are not prepared yet, and a prepared page is never shown as loading.
 */
internal class CalendarRefreshTracker(private val now: () -> Long = System::currentTimeMillis) {
    private var trackedTick: Int? = null
    private var fullRefreshTick: Int? = null
    private val loadedMonthsAt = mutableMapOf<YearMonth, Long>()
    private val loadedWeeksAt = mutableMapOf<LocalDate, Long>()

    private fun track(refreshTick: Int) {
        if (trackedTick != refreshTick) {
            loadedMonthsAt.clear()
            loadedWeeksAt.clear()
            trackedTick = refreshTick
        }
    }

    /** True until calendars and tasks were loaded for [refreshTick]. */
    fun needsFullRefresh(refreshTick: Int): Boolean = fullRefreshTick != refreshTick

    fun isPrepared(month: YearMonth, refreshTick: Int): Boolean {
        track(refreshTick)
        return month in loadedMonthsAt
    }

    /** Months to load for [month] and its neighbors, starting with the visible month. */
    fun pendingMonths(month: YearMonth, refreshTick: Int): List<YearMonth> {
        track(refreshTick)
        val staleBefore = now() - MAX_AGE_MS
        return listOf(month, month.minusMonths(1), month.plusMonths(1))
            .filter { candidate -> loadedMonthsAt[candidate]?.let { it < staleBefore } ?: true }
    }

    fun markPrepared(month: YearMonth, refreshTick: Int) {
        track(refreshTick)
        loadedMonthsAt[month] = now()
    }

    fun isWeekPrepared(weekStart: LocalDate, refreshTick: Int): Boolean {
        track(refreshTick)
        return weekStart in loadedWeeksAt
    }

    /** Weeks to load for [weekStart] and its neighbors, starting with the visible week. */
    fun pendingWeeks(weekStart: LocalDate, refreshTick: Int): List<LocalDate> {
        track(refreshTick)
        val staleBefore = now() - MAX_AGE_MS
        return listOf(weekStart, weekStart.minusWeeks(1), weekStart.plusWeeks(1))
            .filter { candidate -> loadedWeeksAt[candidate]?.let { it < staleBefore } ?: true }
    }

    fun markWeekPrepared(weekStart: LocalDate, refreshTick: Int) {
        track(refreshTick)
        loadedWeeksAt[weekStart] = now()
    }

    fun markFullRefresh(refreshTick: Int) {
        fullRefreshTick = refreshTick
    }

    private companion object {
        const val MAX_AGE_MS = 5 * 60 * 1000L
    }
}

/** Groups consecutive months so each run can be loaded with one request. */
internal fun consecutiveMonthRuns(months: List<YearMonth>): List<List<YearMonth>> {
    val runs = mutableListOf<MutableList<YearMonth>>()
    for (month in months.sorted()) {
        val current = runs.lastOrNull()
        if (current != null && current.last().plusMonths(1) == month) current += month
        else runs += mutableListOf(month)
    }
    return runs
}

/** Groups consecutive weeks so each run can be loaded with one request. */
internal fun consecutiveWeekRuns(weeks: List<LocalDate>): List<List<LocalDate>> {
    val runs = mutableListOf<MutableList<LocalDate>>()
    for (week in weeks.distinct().sorted()) {
        val current = runs.lastOrNull()
        if (current != null && current.last().plusWeeks(1) == week) current += week
        else runs += mutableListOf(week)
    }
    return runs
}

private const val CALENDAR_REFRESH_RETRY_INITIAL_MS = 5_000L
private const val CALENDAR_REFRESH_RETRY_MAX_MS = 60_000L

private sealed interface CalendarRefreshRange
private data class MonthRange(val months: List<YearMonth>) : CalendarRefreshRange
private data class WeekRange(val weeks: List<LocalDate>) : CalendarRefreshRange
private data object SingleRange : CalendarRefreshRange

@Composable
fun CalendarScreen(
    navController: NavController,
    initialDate: String? = null,
    openEventId: String? = null,
    createEvent: Boolean = false,
    openDayDetails: Boolean = false,
    forceMonthView: Boolean = false,
) {
    val calendarEntry = remember(navController) { navController.currentBackStackEntry }
    val deleteMessageFlow = remember(calendarEntry) {
        calendarEntry?.savedStateHandle?.getStateFlow<String?>(EVENT_DELETE_MESSAGE_KEY, null)
    }
    val deleteMessageState = deleteMessageFlow?.collectAsStateWithLifecycle(initialValue = null)
        ?: remember { mutableStateOf<String?>(null) }
    val deleteMessage by deleteMessageState
    val snackbarHostState = remember { SnackbarHostState() }
    val zone = com.timeleaf.ui.settings.LocalUserPreferences.current.displayZone()
    var selectedDate by rememberSaveable(stateSaver = LocalDateStateSaver) { mutableStateOf(LocalDate.now(zone)) }
    var viewMode by rememberCalendarViewMode()
    var showMonthYearPicker by remember { mutableStateOf(false) }
    var showEventEditor by rememberSaveable { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var editingEventId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingEventSnapshot by remember { mutableStateOf<Event?>(null) }
    var editingTask by remember { mutableStateOf<Task?>(null) }
    // TimeTree-style day sheet: tapping a day in the month grid opens a bottom
    // sheet with that day's events instead of switching the view mode.
    var daySheetDate by remember { mutableStateOf<LocalDate?>(null) }
    // Pre-filled times for new events created via long-press on the week view.
    var creatingStartTime by rememberSaveable(stateSaver = NullableLocalTimeStateSaver) { mutableStateOf(null) }
    var creatingEndTime by rememberSaveable(stateSaver = NullableLocalTimeStateSaver) { mutableStateOf(null) }

    val context = LocalContext.current
    val resources = LocalResources.current
    val userPreferences = com.timeleaf.ui.settings.LocalUserPreferences.current
    val eventDeleteSuccess = stringResource(R.string.event_delete_success)
    val eventDeletePending = stringResource(R.string.event_delete_pending)
    val deps = remember(context) { context.uiDeps() }
    val preferencesRepository = remember(context) { UserPreferencesRepository(context.applicationContext) }
    val scope = rememberCoroutineScope()
    val holidayAccountKey = GermanPublicHolidayPreferences.activeAccountKey(context)
    var selectedHolidayStates by remember(holidayAccountKey) {
        mutableStateOf(
            GermanPublicHolidayPreferences.accountPreferences(context, holidayAccountKey).selectedStates,
        )
    }
    val publicHolidays = remember(
        selectedDate.year,
        userPreferences.publicHolidaysEnabled,
        selectedHolidayStates,
        holidayAccountKey,
    ) {
        if (!userPreferences.publicHolidaysEnabled) emptyList()
        else (maxOf(1, selectedDate.year - 1)..minOf(9999, selectedDate.year + 1))
            .flatMap { GermanPublicHolidays.forYear(it, selectedHolidayStates) }
    }
    val eventPermissionErrors by remember(deps) { deps.conflictEventBus().eventPermissionErrors }
        .collectAsStateWithLifecycle(initialValue = emptyMap())
    val eventConflicts by remember(deps) { deps.conflictEventBus().eventConflicts }
        .collectAsStateWithLifecycle(initialValue = emptyMap())
    val eventTargetDeletedNotices by remember(deps) { deps.conflictEventBus().eventTargetDeletedNotices }
        .collectAsStateWithLifecycle(initialValue = emptyMap())
    LaunchedEffect(eventTargetDeletedNotices) {
        val notice = eventTargetDeletedNotices.values.firstOrNull() ?: return@LaunchedEffect
        android.widget.Toast.makeText(context, R.string.event_editor_target_deleted, android.widget.Toast.LENGTH_LONG).show()
        deps.conflictEventBus().clearEventTargetDeletedNotice(notice.eventId)
    }
    var dismissedEventConflict by remember { mutableStateOf<EventConflictEvent?>(null) }
    var resolvingEventConflict by remember { mutableStateOf(false) }
    var eventConflictError by remember { mutableStateOf<Int?>(null) }
    val pendingEventConflict = eventConflicts.values.firstOrNull { it != dismissedEventConflict }
    LaunchedEffect(pendingEventConflict) {
        eventConflictError = null
    }
    var people by remember { mutableStateOf<List<PersonDto>>(emptyList()) }
    var selectedPeople by remember { mutableStateOf(CalendarFilterPrefs.getSelectedPeople(context)) }
    var personEvents by remember { mutableStateOf<List<Event>>(emptyList()) }
    var personEventsCached by remember { mutableStateOf(false) }
    var peopleError by remember { mutableStateOf<String?>(null) }
    var peopleOptionsCached by remember { mutableStateOf(false) }
    var calendarDataLoading by remember { mutableStateOf(false) }
    var calendarDataIncomplete by remember { mutableStateOf(false) }
    var calendarDataFailure by remember { mutableStateOf<Throwable?>(null) }
    var calendarOptionsCached by remember { mutableStateOf(false) }
    var calendarFiltersExpanded by rememberSaveable { mutableStateOf(true) }

    // Calendars observed from the local DB so events from every calendar can be
    // shown in their own color. The DB is populated by the refresh effect below.
    val calendarFlow = remember(deps) { deps.calendarDao().getAllCalendars() }
    val calendars by calendarFlow.collectAsState(initial = emptyList())
    val calendarsById = remember(calendars) { calendars.associateBy { it.id } }

    // Hidden calendar IDs (user-selected filter). Persisted across launches.
    var hiddenCalendarIds by remember {
        mutableStateOf(CalendarFilterPrefs.getHiddenIds(context))
    }
    var showTasks by remember { mutableStateOf(CalendarFilterPrefs.getShowTasks(context)) }

    // Visible window depends on view mode + selected date. Recompute when either changes.
    val window = remember(selectedDate, viewMode, zone, userPreferences.weekStart) {
        when (viewMode) {
            ViewMode.MONTH -> {
                val first = selectedDate.withDayOfMonth(1)
                val gridStart = first.minusDays((first.dayOfWeek.value - 1).toLong())
                val gridEnd = gridStart.plusWeeks(6)
                gridStart.atStartOfDay(zone).toInstant() to gridEnd.atStartOfDay(zone).toInstant()
            }
            ViewMode.WEEK -> {
                val weekStart = selectedDate.with(
                    java.time.temporal.TemporalAdjusters.previousOrSame(
                        weekStartDayOfWeek(userPreferences.weekStart),
                    ),
                )
                weekStart.atStartOfDay(zone).toInstant() to weekStart.plusWeeks(1).atStartOfDay(zone).toInstant()
            }
            ViewMode.DAY -> {
                selectedDate.atStartOfDay(zone).toInstant() to selectedDate.plusDays(1).atStartOfDay(zone).toInstant()
            }
        }
    }
    val dataWindow = remember(selectedDate, viewMode, zone, window) {
        when (viewMode) {
            ViewMode.MONTH -> {
                val (from, to) = monthPrefetchRange(YearMonth.from(selectedDate))
                from.atStartOfDay(zone).toInstant() to to.atStartOfDay(zone).toInstant()
            }
            ViewMode.WEEK -> {
                val weekStart = selectedDate.with(
                    java.time.temporal.TemporalAdjusters.previousOrSame(
                        weekStartDayOfWeek(userPreferences.weekStart),
                    ),
                )
                val (from, to) = weekPrefetchRange(weekStart)
                from.atStartOfDay(zone).toInstant() to to.atStartOfDay(zone).toInstant()
            }
            ViewMode.DAY -> window
        }
    }

    var refreshTick by remember { mutableIntStateOf(0) }
    val eventFlow = remember(deps, dataWindow) {
        deps.eventRepository().getEventsInRange(dataWindow.first, dataWindow.second)
    }
    val observedEvents by eventFlow.collectAsState(initial = emptyList())
    var retainedWeekEvents by remember { mutableStateOf<List<Event>>(emptyList()) }
    LaunchedEffect(viewMode, eventFlow) {
        if (viewMode == ViewMode.WEEK) eventFlow.collect { retainedWeekEvents = it }
    }
    val allEvents = if (viewMode == ViewMode.WEEK) retainedWeekEvents else observedEvents
    val editingEvent = editingEventSnapshot ?: editingEventId?.let { id -> allEvents.firstOrNull { it.id == id } }
    val taskFlow = remember(deps) { deps.taskRepository().getAllTasks() }
    val allTasks by taskFlow.collectAsState(initial = emptyList())

    // Apply the user's calendar filter for display.
    val events = remember(allEvents, hiddenCalendarIds, selectedPeople, personEvents) {
        calendarEvents(allEvents, personEvents, selectedPeople, hiddenCalendarIds)
    }
    val attendeeEventIds = remember(events, viewMode, selectedDate, daySheetDate, zone) {
        buildList {
            if (viewMode == ViewMode.DAY) addAll(events.filter { it.occursOn(selectedDate, zone) })
            daySheetDate?.let { date -> addAll(events.filter { it.occursOn(date, zone) }) }
        }.map { it.id }.distinct()
    }
    var attendeeRosters by remember { mutableStateOf<Map<String, EventAttendeeLoad>>(emptyMap()) }
    val optionalAttendeeSuffix = stringResource(R.string.calendar_attendee_optional_suffix)
    LaunchedEffect(attendeeEventIds, refreshTick) {
        attendeeRosters = emptyMap()
        if (attendeeEventIds.isEmpty()) return@LaunchedEffect

        val loadedRosters = mutableMapOf<String, EventAttendeeLoad>()
        for (batch in attendeeEventIds.chunked(4)) {
            val batchResults = coroutineScope {
                batch.map { eventId ->
                    async {
                        val result = try {
                            val attendees = deps.offlineCollaborationRepository()
                                .eventAttendees(eventId).values
                            // Keeps the roster available to the editor when the event is opened offline.
                            withContext(Dispatchers.IO) {
                                deps.eventRepository().cacheParticipantSelection(eventId, attendees)
                            }
                            EventAttendeeLoad.Loaded(attendees)
                        } catch (failure: CancellationException) {
                            throw failure
                        } catch (_: Exception) {
                            EventAttendeeLoad.Failed
                        }
                        eventId to result
                    }
                }.awaitAll()
            }
            loadedRosters.putAll(batchResults)
        }
        attendeeRosters = loadedRosters
    }
    val attendeeSummaries = remember(attendeeRosters, optionalAttendeeSuffix) {
        attendeeRosters.mapNotNull { (eventId, load) ->
            val attendees = (load as? EventAttendeeLoad.Loaded)?.attendees ?: return@mapNotNull null
            formatDayEventAttendeeSummary(attendees, optionalAttendeeSuffix)?.let { eventId to it }
        }.toMap()
    }
    LaunchedEffect(refreshTick, holidayAccountKey) {
        try {
            val user = withContext(Dispatchers.IO) { deps.api().getUsersMe().requiredData() }
            preferencesRepository.setPublicHolidayPreferences(user.germanStatesForProfile(), user.publicHolidaysEnabled)
            val savedHolidayPreferences =
                GermanPublicHolidayPreferences.accountPreferences(context, holidayAccountKey)
            selectedHolidayStates = savedHolidayPreferences.selectedStates
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Exception) {
            // Keep the last account preferences while offline.
        }
    }
    LaunchedEffect(refreshTick) {
        try {
            val result = deps.calendarOptionsRepository().people()
            people = result.values
            peopleOptionsCached = result.isCached
            val availablePeople = people.mapTo(mutableSetOf()) { it.id }
            val availableSelection = selectedPeople.intersect(availablePeople)
            if (availableSelection != selectedPeople) {
                selectedPeople = availableSelection
                CalendarFilterPrefs.setSelectedPeople(context, availableSelection)
            }
            peopleError = null
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            if (viewMode != ViewMode.WEEK) personEvents = emptyList()
            peopleError = context.userFacingErrorMessage(failure)
        }
    }
    // Sync stamps change on every server refresh; only real local changes should repeat the people query.
    val localEventsKey = remember(allEvents) { allEvents.map { it.copy(syncedAt = null) } }
    LaunchedEffect(dataWindow, refreshTick, selectedPeople, localEventsKey) {
        if (selectedPeople.isEmpty()) {
            personEvents = emptyList()
            personEventsCached = false
            return@LaunchedEffect
        }
        try {
            val result = deps.eventRepository().eventsForPeople(
                selectedPeople, dataWindow.first, dataWindow.second, "any",
            )
            personEvents = result.events
            personEventsCached = result.isCached
            peopleError = null
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            peopleError = context.userFacingErrorMessage(failure)
            personEventsCached = personEvents.isNotEmpty()
        }
    }
    val selectedPersonIds = selectedPeople.takeIf { it.isNotEmpty() }
    val tasks = remember(allTasks, hiddenCalendarIds, dataWindow, showTasks, selectedPersonIds) {
        calendarTasks(allTasks, hiddenCalendarIds, dataWindow.first, dataWindow.second, zone, showTasks, selectedPersonIds)
    }

    // Loads server data for the visible range and persists the calendar list for colors and names.
    // In month and week views, only ranges that are not prepared yet are requested, so swiping to
    // a prepared page neither reloads it nor shows a loading state.
    val lifecycleOwner = LocalLifecycleOwner.current
    val calendarRefreshTracker = remember { CalendarRefreshTracker() }
    val refreshGeneration = remember { intArrayOf(0) }
    val calendarDataPresentation = calendarRefreshPresentation(
        incomplete = calendarDataIncomplete,
        mayBeStale = calendarOptionsCached || peopleOptionsCached || personEventsCached,
        failure = calendarDataFailure,
    )
    val calendarDataMessage = calendarDataPresentation.messageResource?.let { resources.getString(it) }
    LaunchedEffect(deps) {
        deps.visibleCalendarRefreshBus().requests.collect {
            refreshTick++
        }
    }
    LaunchedEffect(dataWindow, refreshTick, lifecycleOwner) {
        val generation = ++refreshGeneration[0]
        val monthMode = viewMode == ViewMode.MONTH
        val weekMode = viewMode == ViewMode.WEEK
        val visibleMonth = YearMonth.from(selectedDate)
        val visibleWeekStart = selectedDate.with(
            java.time.temporal.TemporalAdjusters.previousOrSame(
                weekStartDayOfWeek(userPreferences.weekStart),
            ),
        )
        try {
            // Retries only run while the screen is visible; returning to it reloads stale months.
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                var retryDelay = CALENDAR_REFRESH_RETRY_INITIAL_MS
                var firstAttempt = true
                while (true) {
                    val full = calendarRefreshTracker.needsFullRefresh(refreshTick)
                    val months = if (monthMode) {
                        calendarRefreshTracker.pendingMonths(visibleMonth, refreshTick)
                    } else {
                        emptyList()
                    }
                    val weeks = if (weekMode) {
                        calendarRefreshTracker.pendingWeeks(visibleWeekStart, refreshTick)
                    } else {
                        emptyList()
                    }
                    if (!full && ((monthMode && months.isEmpty()) || (weekMode && weeks.isEmpty()))) {
                        calendarDataLoading = false
                        calendarDataIncomplete = false
                        calendarDataFailure = null
                        break
                    }
                    calendarDataLoading = firstAttempt && when {
                        monthMode -> !calendarRefreshTracker.isPrepared(visibleMonth, refreshTick)
                        weekMode -> !calendarRefreshTracker.isWeekPrepared(visibleWeekStart, refreshTick)
                        else -> true
                    }
                    firstAttempt = false
                    var failure: Exception? = null
                    var incomplete = false
                    try {
                        val calendarIds = if (full) {
                            val options = withContext(Dispatchers.IO) { deps.calendarOptionsRepository().calendars() }
                            calendarOptionsCached = options.isCached
                            options.values.filter { it.deletedAt == null }.map { it.id }
                        } else {
                            withContext(Dispatchers.IO) { deps.calendarDao().getAllCalendarsOnce() }
                                .filterNot { it.isDeleted }.map { it.id }
                        }
                        if (full && calendarOptionsCached) {
                            // The server is unreachable; asking for every calendar would only fail again.
                            incomplete = true
                        } else {
                            val ranges = when {
                                monthMode -> consecutiveMonthRuns(months).map { run ->
                                    val from = monthGridRange(run.first()).first
                                    val to = monthGridRange(run.last()).second
                                    MonthRange(run) to (from.atStartOfDay(zone).toInstant() to to.atStartOfDay(zone).toInstant())
                                }
                                weekMode -> consecutiveWeekRuns(weeks).map { run ->
                                    WeekRange(run) to (
                                        run.first().atStartOfDay(zone).toInstant() to
                                            run.last().plusWeeks(1).atStartOfDay(zone).toInstant()
                                    )
                                }
                                else -> listOf(SingleRange to dataWindow)
                            }
                            for ((loadedRange, range) in ranges) {
                                val result = withContext(Dispatchers.IO) {
                                    deps.eventRepository().refresh(calendarIds, range.first, range.second)
                                }
                                if (result.failedCalendarIds.isNotEmpty()) incomplete = true
                                else when (loadedRange) {
                                    is MonthRange -> loadedRange.months.forEach {
                                        calendarRefreshTracker.markPrepared(it, refreshTick)
                                    }
                                    is WeekRange -> loadedRange.weeks.forEach {
                                        calendarRefreshTracker.markWeekPrepared(it, refreshTick)
                                    }
                                    SingleRange -> Unit
                                }
                            }
                            if (full) {
                                withContext(Dispatchers.IO) { deps.syncRepository().pullTasks(updatedAfter = null) }
                                if (!incomplete) {
                                    calendarRefreshTracker.markFullRefresh(refreshTick)
                                    // Outlives a swipe so the editors can offer people offline later.
                                    scope.launch(Dispatchers.IO) {
                                        deps.calendarOptionsRepository().primeInvitees(calendarIds)
                                    }
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        android.util.Log.e("CalendarScreen", "Failed to refresh events", e)
                        failure = e
                        incomplete = true
                    }
                    calendarDataLoading = false
                    calendarDataIncomplete = incomplete
                    calendarDataFailure = failure
                    if (!incomplete) break
                    delay(retryDelay.milliseconds)
                    retryDelay = (retryDelay * 2).coerceAtMost(CALENDAR_REFRESH_RETRY_MAX_MS)
                }
            }
        } finally {
            // A newer run owns the loading state once it has started.
            if (refreshGeneration[0] == generation) calendarDataLoading = false
        }
    }
    
    // Handle deep link initial date
    LaunchedEffect(initialDate, createEvent, openDayDetails, forceMonthView) {
        val target = parseCalendarLinkTarget(initialDate, createEvent, openDayDetails, forceMonthView)
        if (target == null) {
            if (initialDate != null) {
                android.util.Log.e("CalendarScreen", "Invalid date format from deep link")
            }
            return@LaunchedEffect
        }
        selectedDate = target.date
        viewMode = calendarViewModeAfterLink(viewMode, target.forceMonthView)
        if (target.openDayDetails) daySheetDate = target.date
        if (target.createEvent) {
            editingEventId = null
            editingEventSnapshot = null
            showEventEditor = true
        }
    }
    
    // Handle deep link event ID — look the event up in the local DB and open it
    // in the editor in EDIT mode (not the create form).
    LaunchedEffect(openEventId, allEvents) {
        val id = openEventId ?: return@LaunchedEffect
        val found = allEvents.firstOrNull { it.id == id }
        if (found != null && editingEventId == null && !showEventEditor) {
            if (found.canEdit) {
            editingEventId = found.id
                editingEventSnapshot = found
                showEventEditor = true
            } else navController.navigate(eventDetailRoute(found.id))
        }
    }

    val fallbackColor = MaterialTheme.colorScheme.primary

    LaunchedEffect(calendarEntry, deleteMessage) {
        val message = deleteMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        calendarEntry?.savedStateHandle?.remove<String>(EVENT_DELETE_MESSAGE_KEY)
    }
    LaunchedEffect(eventPermissionErrors) {
        val denied = eventPermissionErrors.entries.firstOrNull() ?: return@LaunchedEffect
        val error = denied.value
        val result = snackbarHostState.showSnackbar(
            message = resources.getString(
                if (error.localDraft) R.string.event_local_draft_permission_denied
                else R.string.event_permission_denied,
                error.title,
            ),
            actionLabel = if (error.localDraft) resources.getString(R.string.event_file_retry) else null,
            withDismissAction = error.localDraft,
        )
        deps.conflictEventBus().clearEventPermissionError(denied.key)
        if (error.localDraft && result == SnackbarResult.ActionPerformed) {
            deps.mutationQueue().retryPermissionBlockedEvent(denied.key)
        }
    }
    
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            CalendarTopBar(
                selectedDate = selectedDate,
                viewMode = viewMode,
                onChooseMonthYear = { showMonthYearPicker = true },
                onToday = { selectedDate = LocalDate.now(zone) },
                onPrevious = {
                    selectedDate = when (viewMode) {
                        ViewMode.MONTH -> selectedDate.minusMonths(1)
                        ViewMode.WEEK -> selectedDate.minusWeeks(1)
                        ViewMode.DAY -> selectedDate.takeIf { it > LocalDate.MIN }
                            ?.minusDays(1)
                            ?: selectedDate
                    }
                },
                onNext = {
                    selectedDate = when (viewMode) {
                        ViewMode.MONTH -> selectedDate.plusMonths(1)
                        ViewMode.WEEK -> selectedDate.plusWeeks(1)
                        ViewMode.DAY -> selectedDate.takeIf { it < LocalDate.MAX }
                            ?.plusDays(1)
                            ?: selectedDate
                    }
                },
                onViewModeChange = { viewMode = it },
                onSearch = { showSearch = true },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    editingEventId = null
                    editingEventSnapshot = null
                    showEventEditor = true
                },
                containerColor = MaterialTheme.colorScheme.primary
            ) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.calendar_create_event))
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            CalendarSelectionPanel(
                expanded = calendarFiltersExpanded,
                onExpandedChange = { calendarFiltersExpanded = it },
                collapsedSummary = stringResource(
                    R.string.calendar_filters_summary,
                    selectedPeople.size,
                    hiddenCalendarIds.size,
                    stringResource(if (showTasks) R.string.calendar_filter_enabled else R.string.calendar_filter_disabled),
                ),
                expandedStatus = calendarDataMessage?.let { message ->
                    {
                        CalendarRefreshStatus(
                            message = message,
                            isFailure = calendarDataPresentation.isFailure,
                            retryAvailable = calendarDataPresentation.retryAvailable,
                            retryLabel = stringResource(
                                if (calendarDataPresentation.isFailure) {
                                    R.string.calendar_retry
                                } else {
                                    R.string.calendar_refresh
                                },
                            ),
                            onRetry = { refreshTick++ },
                            compact = true,
                            isLoading = calendarDataLoading,
                        )
                    }
                },
            ) {
                if (people.isNotEmpty()) Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(R.string.calendar_filters_people), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (selectedPeople.isNotEmpty()) TextButton(onClick = {
                            personEvents = emptyList()
                            selectedPeople = emptySet()
                            CalendarFilterPrefs.setSelectedPeople(context, emptySet())
                        }) { Text(stringResource(R.string.calendar_filters_clear_people)) }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        people.forEach { person ->
                            FilterChip(
                                selected = person.id in selectedPeople,
                                onClick = {
                                    personEvents = emptyList()
                                    selectedPeople = if (person.id in selectedPeople) selectedPeople - person.id else selectedPeople + person.id
                                    CalendarFilterPrefs.setSelectedPeople(context, selectedPeople)
                                },
                                label = { Text(person.displayName, maxLines = 1) },
                                leadingIcon = {
                                    Icon(if (person.id in selectedPeople) Icons.Default.Check else Icons.Default.PersonOutline,
                                        contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                            )
                        }
                    }
                }
                CalendarFilterRow(
                    calendars = calendars,
                    hiddenIds = hiddenCalendarIds,
                    fallbackColor = fallbackColor,
                    showTasks = showTasks,
                    onShowTasksChange = {
                        showTasks = it
                        CalendarFilterPrefs.setShowTasks(context, it)
                    },
                    onToggle = { id ->
                        val updated = hiddenCalendarIds.toMutableSet().apply {
                            if (!add(id)) remove(id)
                        }
                        hiddenCalendarIds = updated
                        CalendarFilterPrefs.setHiddenIds(context, updated)
                    },
                )
            }
            DeviceCalendarOverlay(
                window = window.first..window.second,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            if (eventConflicts.isNotEmpty()) {
                TextButton(onClick = { dismissedEventConflict = null }) {
                    Text(stringResource(R.string.conflict_review_event))
                }
            }
            peopleError?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp)) }
            // The slot keeps its height so the month grid does not move when loading starts or ends.
            Box(modifier = Modifier.fillMaxWidth().height(4.dp)) {
                if (calendarDataLoading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (!calendarFiltersExpanded) {
                calendarDataMessage?.let { message ->
                    CalendarRefreshStatus(
                        message = message,
                        isFailure = calendarDataPresentation.isFailure,
                        retryAvailable = calendarDataPresentation.retryAvailable,
                        retryLabel = stringResource(
                            if (calendarDataPresentation.isFailure) {
                                R.string.calendar_retry
                            } else {
                                R.string.calendar_refresh
                            },
                        ),
                        onRetry = { refreshTick++ },
                        isLoading = calendarDataLoading,
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            when (viewMode) {
                ViewMode.MONTH -> CalendarMonthPager(
                    selectedDate = selectedDate,
                    zone = zone,
                    events = events,
                    tasks = tasks,
                    holidays = publicHolidays,
                    calendarsById = calendarsById,
                    fallbackColor = fallbackColor,
                    // Swipe → keep selectedDate (and the events window) in sync.
                    onMonthSettled = { month ->
                        selectedDate =
                            if (month == YearMonth.now(zone)) LocalDate.now(zone)
                            else month.atDay(1)
                    },
                    onDateClick = { date ->
                        selectedDate = date
                        daySheetDate = date
                    },
                    modifier = Modifier.weight(1f),
                )
                ViewMode.WEEK -> WeekView(
                    currentDate = selectedDate,
                    weekStart = weekStartDayOfWeek(userPreferences.weekStart),
                    eventsLoader = { weekStart -> eventsOverlappingWeek(events, weekStart, zone) },
                    tasks = tasks,
                    calendarsById = calendarsById,
                    fallbackColor = fallbackColor,
                    onWeekChanged = { newWeekStart ->
                        // Keep selectedDate in the same week so the header label and
                        // the events query window track the visible page.
                        val currentWeekStart = selectedDate.with(
                            java.time.temporal.TemporalAdjusters.previousOrSame(
                                weekStartDayOfWeek(userPreferences.weekStart),
                            ),
                        )
                        if (newWeekStart != currentWeekStart) {
                            selectedDate = newWeekStart
                        }
                    },
                    onEventClick = { event ->
                        navController.navigate(eventDetailRoute(event.id))
                    },
                    onTaskClick = { editingTask = it },
                    onCreateAt = { date, time ->
                        selectedDate = date
                        editingEventId = null
                        editingEventSnapshot = null
                        creatingStartTime = time
                        creatingEndTime = time.plusHours(1)
                        showEventEditor = true
                    },
                    holidays = publicHolidays,
                )
                ViewMode.DAY -> DayView(
                    currentDate = selectedDate,
                    events = events,
                    tasks = tasks,
                    calendarsById = calendarsById,
                    fallbackColor = fallbackColor,
                    onEventClick = { event ->
                        navController.navigate(eventDetailRoute(event.id))
                    },
                    onEditEvent = { event ->
                        if (event.canEdit) {
                            editingEventId = event.id
                            editingEventSnapshot = event
                            showEventEditor = true
                        } else navController.navigate(eventDetailRoute(event.id))
                    },
                    onTaskClick = { editingTask = it },
                    onDateChange = { selectedDate = it },
                    attendeeSummaries = attendeeSummaries,
                    holidays = publicHolidays.filter { it.date == selectedDate },
                )
            }
        }
    }

    if (showMonthYearPicker) {
        MonthYearPickerDialog(
            initialDate = selectedDate,
            onDismiss = { showMonthYearPicker = false },
            onConfirm = { date ->
                selectedDate = date
                showMonthYearPicker = false
            },
        )
    }

    val resolveEventConflict: (EventConflictEvent, Boolean) -> Unit = { conflict, serverWins ->
        scope.launch {
            resolvingEventConflict = true
            eventConflictError = null
            try {
                val resolved = withContext(Dispatchers.IO) {
                    deps.mutationQueue().resolveEventConflict(conflict, serverWins)
                }
                if (!resolved) eventConflictError = R.string.conflict_retry_error
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                android.util.Log.e("CalendarScreen", "Failed to resolve event conflict", failure)
                eventConflictError = R.string.conflict_retry_error
            } finally {
                resolvingEventConflict = false
            }
        }
    }

    pendingEventConflict?.let { conflict ->
        ConflictDialog(
            entityType = com.timeleaf.ui.conflict.ConflictEntityType.EVENT,
            yourChanges = conflict.localChanges,
            serverState = conflict.serverState,
            calendarNames = calendarsById.mapValues { it.value.name },
            onAcceptServer = { resolveEventConflict(conflict, true) },
            onKeepYours = { resolveEventConflict(conflict, false) },
            onDismiss = {
                dismissedEventConflict = conflict
                eventConflictError = null
            },
            isResolving = resolvingEventConflict,
            canKeepYours = conflict.serverVersion != null && conflict.serverSnapshotAvailable && !conflict.serverDeleted,
            error = eventConflictError,
            keepYoursUnavailableMessage = if (conflict.serverDeleted) R.string.conflict_event_deleted else null,
        )
    }

    val sheetDate = daySheetDate
    if (sheetDate != null) {
        DayEventsSheet(
            date = sheetDate,
            events = events
                .filter { it.occursOn(sheetDate, zone) },
            tasks = tasks.filter { it.dueDate == sheetDate },
            calendarsById = calendarsById,
            fallbackColor = fallbackColor,
            attendeeSummaries = attendeeSummaries,
            holidays = publicHolidays.filter { it.date == sheetDate },
            onDismiss = { daySheetDate = null },
            onEventClick = { event ->
                daySheetDate = null
                navController.navigate(eventDetailRoute(event.id))
            },
            onEditEvent = { event ->
                daySheetDate = null
                if (event.canEdit) {
                    editingEventId = event.id
                    editingEventSnapshot = event
                    showEventEditor = true
                } else navController.navigate(eventDetailRoute(event.id))
            },
            onTaskClick = { task ->
                daySheetDate = null
                editingTask = task
            },
            onAddEvent = {
                daySheetDate = null
                editingEventId = null
                showEventEditor = true
            },
        )
    }

    if (showSearch) {
        EventSearchDialog(
            calendarsById = calendarsById,
            fallbackColor = fallbackColor,
            onDismiss = { showSearch = false },
            onEventSelected = { dto ->
                showSearch = false
                runCatching { Instant.parse(dto.startAt) }.getOrNull()?.let { start ->
                    selectedDate = start.atZone(if (dto.allDay) ZoneOffset.UTC else zone).toLocalDate()
                }
                navController.navigate(eventDetailRoute(dto.id))
            },
        )
    }

    if (showEventEditor) {
        val closeEditor = {
            showEventEditor = false
            editingEventId = null
            editingEventSnapshot = null
            creatingStartTime = null
            creatingEndTime = null
        }
        if (editingEventId != null) {
            if (editingEvent != null) EventEditorDialog(
                initialDate = selectedDate,
                existingEvent = editingEvent,
                initialStartTime = creatingStartTime,
                initialEndTime = creatingEndTime,
                onDismiss = closeEditor,
                onPermissionDenied = {
                    closeEditor()
                    refreshTick++
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            resources.getString(R.string.event_permission_denied, editingEvent.title),
                        )
                    }
                },
                onSaved = {
                    closeEditor()
                    refreshTick++
                },
                onDeleted = { result ->
                    closeEditor()
                    refreshTick++
                    scope.launch {
                        snackbarHostState.showSnackbar(
                            if (result == EventDeleteResult.PENDING_SYNC) eventDeletePending else eventDeleteSuccess,
                        )
                    }
                },
            )
        } else {
            EventTaskCreationDialog(
                initialDate = selectedDate,
                initialType = CreationEntryType.EVENT,
                onDismiss = closeEditor,
                onEventSaved = {
                    closeEditor()
                    refreshTick++
                },
                onTaskSave = { title, description, priority, status, dueDate, assigneeIds, assigneeGroupId,
                               calendarId, recurrenceRule, _ ->
                    val createdBy = SessionStore.userId(context)
                    if (createdBy != null) {
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                deps.taskRepository().createTask(
                                    calendarId = calendarId,
                                    title = title,
                                    description = description,
                                    priority = priority,
                                    status = status,
                                    dueDate = dueDate,
                                    assigneeIds = assigneeIds,
                                    assigneeGroupId = assigneeGroupId,
                                    createdBy = createdBy,
                                    recurrenceRule = recurrenceRule,
                                )
                                deps.syncRepository().pullTasks()
                            }
                            refreshTick++
                        }
                        closeEditor()
                    }
                },
            )
        }
    }

    editingTask?.let { task ->
        TaskEditorDialog(
            existingTask = task,
            onDismiss = { editingTask = null },
            onSave = { title, description, priority, status, dueDate, assigneeIds, assigneeGroupId, calendarId, recurrenceRule, editScope ->
                scope.launch(Dispatchers.IO) {
                    deps.taskRepository().updateTask(
                        id = task.id,
                        title = title,
                        description = description,
                        priority = priority,
                        status = status,
                        dueDate = dueDate,
                        assigneeIds = assigneeIds,
                        assigneeGroupId = assigneeGroupId,
                        calendarId = calendarId,
                        recurrenceRule = recurrenceRule,
                        editScope = editScope,
                        occurrenceDueDate = task.occurrenceDueDate ?: task.dueDate?.toString(),
                    )
                    deps.syncRepository().pullTasks()
                }
                editingTask = null
            },
            onDelete = { deleteScope ->
                scope.launch(Dispatchers.IO) { deps.taskRepository().deleteTask(task.id, deleteScope, task.occurrenceDueDate ?: task.dueDate?.toString()) }
                editingTask = null
            },
        )
    }
}

internal fun calendarTasks(
    tasks: List<Task>,
    hiddenCalendarIds: Set<String>,
    windowStart: Instant,
    windowEnd: Instant,
    zone: ZoneId,
    showTasks: Boolean = true,
    selectedPersonIds: Set<String>? = null,
): List<Task> {
    if (!showTasks) return emptyList()
    val startDate = windowStart.atZone(zone).toLocalDate()
    val endDateExclusive = windowEnd.atZone(zone).toLocalDate()
    return expandTaskOccurrences(tasks, startDate, endDateExclusive.minusDays(1)).filter { task ->
        val dueDate = task.dueDate
        dueDate != null &&
            dueDate >= startDate &&
            dueDate < endDateExclusive &&
            task.status != TaskStatus.DONE &&
            task.status != TaskStatus.CANCELLED &&
            (selectedPersonIds?.let { selected -> task.assigneeIds.any(selected::contains) } ?: true) &&
            task.calendarId !in hiddenCalendarIds
    }
}

internal fun calendarEvents(
    allEvents: List<Event>,
    personEvents: List<Event>,
    selectedPersonIds: Set<String>,
    hiddenCalendarIds: Set<String>,
): List<Event> {
    val source = if (selectedPersonIds.isNotEmpty()) personEvents else allEvents
    return if (hiddenCalendarIds.isEmpty()) source else source.filter { it.calendarId !in hiddenCalendarIds }
}

@Composable
internal fun CalendarSelectionPanel(
    expanded: Boolean? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    collapsedSummary: String? = null,
    expandedStatus: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var rememberedExpanded by rememberSaveable { mutableStateOf(true) }
    val isExpanded = expanded ?: rememberedExpanded
    val swipeThreshold = with(LocalDensity.current) { 24.dp.toPx() }
    val toggleLabel = stringResource(
        if (isExpanded) R.string.calendar_filters_hide else R.string.calendar_filters_show,
    )
    val panelState = stringResource(
        if (isExpanded) R.string.calendar_filters_expanded else R.string.calendar_filters_collapsed,
    )
    fun setExpanded(value: Boolean) {
        if (expanded == null) rememberedExpanded = value
        onExpandedChange?.invoke(value)
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (isExpanded) {
            Column(
                modifier = Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState()),
                content = content,
            )
        }
        if (isExpanded && expandedStatus != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .semantics { stateDescription = panelState }
                    .pointerInput(swipeThreshold) {
                        var dragDistance = 0f
                        detectVerticalDragGestures(
                            onDragStart = { dragDistance = 0f },
                            onVerticalDrag = { change, amount ->
                                change.consume()
                                dragDistance += amount
                            },
                            onDragEnd = {
                                if (dragDistance <= -swipeThreshold) setExpanded(false)
                                else if (dragDistance >= swipeThreshold) setExpanded(true)
                                dragDistance = 0f
                            },
                            onDragCancel = { dragDistance = 0f },
                        )
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) { expandedStatus() }
                IconButton(onClick = { setExpanded(false) }) {
                    Icon(
                        Icons.Default.KeyboardArrowUp,
                        contentDescription = toggleLabel,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            Box(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .semantics { stateDescription = panelState }
                .pointerInput(swipeThreshold) {
                    var dragDistance = 0f
                    detectVerticalDragGestures(
                        onDragStart = { dragDistance = 0f },
                        onVerticalDrag = { change, amount ->
                            change.consume()
                            dragDistance += amount
                        },
                        onDragEnd = {
                            if (dragDistance <= -swipeThreshold) setExpanded(false)
                            else if (dragDistance >= swipeThreshold) setExpanded(true)
                            dragDistance = 0f
                        },
                        onDragCancel = { dragDistance = 0f },
                    )
                }
                    .clickable(onClickLabel = toggleLabel, role = Role.Button) {
                        setExpanded(!isExpanded)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!isExpanded && !collapsedSummary.isNullOrBlank()) {
                        Text(
                            collapsedSummary,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    Icon(
                        if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = toggleLabel,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
internal fun CalendarFilterRow(
    calendars: List<CalendarEntity>,
    hiddenIds: Set<String>,
    fallbackColor: Color,
    showTasks: Boolean,
    onShowTasksChange: (Boolean) -> Unit,
    onToggle: (String) -> Unit,
) {
    val showTasksDescription = stringResource(R.string.calendar_show_tasks)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (calendars.isNotEmpty()) {
            Text(
                stringResource(R.string.calendar_filters_calendars),
                modifier = Modifier.padding(start = 16.dp, top = 4.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = showTasks,
                onClick = { onShowTasksChange(!showTasks) },
                modifier = Modifier.semantics { contentDescription = showTasksDescription },
                label = { Text(stringResource(R.string.calendar_filters_tasks), maxLines = 1) },
                leadingIcon = {
                    Icon(
                        if (showTasks) Icons.Default.Check else Icons.Default.Checklist,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
            )
            calendars.forEach { cal ->
                val color = parseHexColor(cal.color, fallbackColor)
                val visible = cal.id !in hiddenIds
                FilterChip(
                    selected = visible,
                    onClick = { onToggle(cal.id) },
                    label = { Text(cal.name, maxLines = 1) },
                    leadingIcon = {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(if (visible) color else color.copy(alpha = 0.35f))
                                .border(1.dp, color, CircleShape),
                        )
                    },
                )
            }
        }
    }
}

// TimeTree-style weekend accents: Sunday red, Saturday blue.
private val SundayRed = Color(0xFFE4574B)
private val SaturdayBlue = Color(0xFF4E86E0)
private val TaskChipColor = Color(0xFF6B7280)

private fun weekdayAccent(dayOfWeek: DayOfWeek, default: Color): Color = when (dayOfWeek) {
    DayOfWeek.SUNDAY -> SundayRed
    DayOfWeek.SATURDAY -> SaturdayBlue
    else -> default
}

// Resolve text and padding to actual pixels before calculating capacity. Fractional font
// scales otherwise allow a chip (or its overflow line) to exceed the reserved height.
@Composable
private fun monthChipHeight(metrics: MonthChipMetrics) = with(LocalDensity.current) {
    (kotlin.math.ceil(metrics.lineHeight.sp.toPx()).toInt() + metrics.verticalPadding.dp.roundToPx() * 2).toDp()
}

@Composable
private fun monthChipGap(metrics: MonthChipMetrics) = with(LocalDensity.current) {
    metrics.gap.dp.roundToPx().toDp()
}

@Composable
private fun monthOverflowHeight() = with(LocalDensity.current) {
    kotlin.math.ceil(14.sp.toPx()).toInt().toDp()
}

/**
 * TimeTree-style month pager: swipe horizontally between months. Every page shows its own month
 * out of [events] and [tasks], so a prepared neighboring month is filled before it is swiped in.
 */
@Composable
internal fun CalendarMonthPager(
    selectedDate: LocalDate,
    zone: ZoneId,
    events: List<Event>,
    tasks: List<Task>,
    calendarsById: Map<String, CalendarEntity>,
    fallbackColor: Color,
    onMonthSettled: (YearMonth) -> Unit,
    onDateClick: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    holidays: List<GermanPublicHoliday> = emptyList(),
) {
    val anchorMonth = remember { YearMonth.of(Year.now().value - 100, 1) }
    val monthPageCount = 201 * 12
    fun pageForMonth(month: YearMonth): Int = ChronoUnit.MONTHS.between(anchorMonth, month).toInt()
    val pagerState = rememberPagerState(
        initialPage = pageForMonth(YearMonth.from(selectedDate)),
        pageCount = { monthPageCount },
    )
    // Header navigation (chevrons / today) → move the pager along.
    LaunchedEffect(selectedDate) {
        val target = pageForMonth(YearMonth.from(selectedDate))
        if (pagerState.currentPage != target && !pagerState.isScrollInProgress) {
            pagerState.scrollToPage(target)
        }
    }
    val currentSelectedDate by rememberUpdatedState(selectedDate)
    val currentOnMonthSettled by rememberUpdatedState(onMonthSettled)
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                val month = anchorMonth.plusMonths(page.toLong())
                if (YearMonth.from(currentSelectedDate) != month) currentOnMonthSettled(month)
            }
    }
    HorizontalPager(
        state = pagerState,
        modifier = modifier,
        beyondViewportPageCount = 1,
    ) { page ->
        val month = anchorMonth.plusMonths(page.toLong())
        val (gridStart, gridEnd) = monthGridRange(month)
        val pageEvents = remember(events, month, zone) {
            val pageFrom = gridStart.atStartOfDay(zone).toInstant()
            val pageTo = gridEnd.atStartOfDay(zone).toInstant()
            events.filter { it.startAt < pageTo && it.endAt >= pageFrom }
        }
        val pageTasks = remember(tasks, month) {
            tasks.filter { it.dueDate?.let { date -> date in gridStart..<gridEnd } == true }
        }
        val pageHolidays = remember(holidays, month) {
            holidays.filter { it.date in gridStart..<gridEnd }
        }
        MonthView(
            month = month,
            events = pageEvents,
            tasks = pageTasks,
            calendarsById = calendarsById,
            fallbackColor = fallbackColor,
            onDateClick = onDateClick,
            holidays = pageHolidays,
        )
    }
}

/**
 * TimeTree-style month grid: full-bleed cells separated by hairline grid
 * lines, rows stretched to fill the available height, weekend day numbers
 * tinted (Sun red / Sat blue) and today marked with a filled circle.
 */
@Composable
fun MonthView(
    month: YearMonth,
    events: List<Event>,
    tasks: List<Task>,
    calendarsById: Map<String, CalendarEntity>,
    fallbackColor: Color,
    onDateClick: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    holidays: List<GermanPublicHoliday> = emptyList(),
) {
    val zone = com.timeleaf.ui.settings.LocalUserPreferences.current.displayZone()
    val metrics = com.timeleaf.ui.settings.LocalUserPreferences.current.monthDensity.chipMetrics()
    val chipHeight = monthChipHeight(metrics)
    val rowHeight = chipHeight + monthChipGap(metrics)
    val gridLine = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    val today = LocalDate.now(zone)
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) { configuration.locales[0] ?: Locale.getDefault() }

    Column(modifier = modifier.fillMaxSize()) {
        // Weekday headers (locale-aware, starting Monday).
        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Text(
                "Wk",
                modifier = Modifier.width(28.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            VerticalDivider(
                thickness = 0.5.dp,
                color = gridLine,
                modifier = Modifier.height(16.dp),
            )
            (0..6).forEach { offset ->
                val dayOfWeek = DayOfWeek.MONDAY.plus(offset.toLong())
                Text(
                    dayOfWeek.getDisplayName(DateTextStyle.SHORT, locale),
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    color = weekdayAccent(dayOfWeek, MaterialTheme.colorScheme.onSurfaceVariant),
                )
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = gridLine)

        // Only as many week rows as the month needs, each filling equal height.
        val firstOfMonth = month.atDay(1)
        val gridStart = firstOfMonth.minusDays((firstOfMonth.dayOfWeek.value - 1).toLong())
        val weekCount =
            (ChronoUnit.DAYS.between(gridStart, month.atEndOfMonth()).toInt() / 7) + 1

        for (week in 0 until weekCount) {
            Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                val weekStart = gridStart.plusDays((week * 7).toLong())
                Box(
                    modifier = Modifier.width(28.dp).fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Text(
                        weekStart.get(WeekFields.ISO.weekOfWeekBasedYear()).toString(),
                        modifier = Modifier.padding(top = 5.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                VerticalDivider(
                    thickness = 0.5.dp,
                    color = gridLine,
                    modifier = Modifier.fillMaxHeight(),
                )
                BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    val spans = layoutCalendarSpans(
                        events.filter { eventSpansDays(it.startAt, it.endAt, it.calendarZone(zone)) },
                        weekStart, 7, zone, Event::startAt, Event::endAt, Event::pinned,
                        allDay = Event::allDay,
                        tieBreaker = calendarEventTieComparator(locale),
                    )
                    val overflowHeight = monthOverflowHeight()
                    val eventsByDay = (0..6).map { dayIndex ->
                        val date = weekStart.plusDays(dayIndex.toLong())
                        events.filter {
                            it.occursOn(date, zone) &&
                                !eventSpansDays(it.startAt, it.endAt, it.calendarZone(zone))
                        }.let { orderCalendarEvents(it, locale) }
                    }
                    val tasksByDay = (0..6).map { dayIndex ->
                        tasks.filter { it.dueDate == weekStart.plusDays(dayIndex.toLong()) }
                    }
                    val holidaysByDay = (0..6).map { dayIndex ->
                        holidays.filter { it.date == weekStart.plusDays(dayIndex.toLong()) }
                    }
                    val spanRows = monthVisibleSpanRows(
                        spans = spans,
                        dayItemCounts = (0..6).map { eventsByDay[it].size + tasksByDay[it].size + holidaysByDay[it].size },
                        availableHeight = (maxHeight - 30.dp).value,
                        rowHeight = rowHeight.value,
                        chipHeight = chipHeight.value,
                        overflowHeight = overflowHeight.value,
                    )
                    Row(modifier = Modifier.fillMaxSize()) {
                        for (dayIndex in 0..6) {
                            val date = weekStart.plusDays(dayIndex.toLong())
                            MonthDayCell(
                                date = date,
                                inMonth = YearMonth.from(date) == month,
                                isToday = date == today,
                                events = eventsByDay[dayIndex],
                                tasks = tasksByDay[dayIndex],
                                holidays = holidaysByDay[dayIndex],
                                spanRows = monthSpanRowsForDay(spans, spanRows, dayIndex),
                                hiddenSpans = spans.count { it.lane >= spanRows && dayIndex in it.startDay until it.endDayExclusive },
                                calendarsById = calendarsById,
                                fallbackColor = fallbackColor,
                                onClick = { onDateClick(date) },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            if (dayIndex < 6) {
                                VerticalDivider(
                                    thickness = 0.5.dp,
                                    color = gridLine,
                                    modifier = Modifier.fillMaxHeight(),
                                )
                            }
                        }
                    }
                    CalendarSpanBars(
                        spans = spans.filter { it.lane < spanRows },
                        laneCount = spanRows,
                        calendarsById = calendarsById,
                        fallbackColor = fallbackColor,
                        onClick = { _, dayIndex -> onDateClick(weekStart.plusDays(dayIndex.toLong())) },
                        modifier = Modifier.padding(top = 28.dp),
                        rowHeight = rowHeight,
                        metrics = metrics,
                    )
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = gridLine)
        }
    }
}

@Composable
internal fun CalendarTopBar(
    selectedDate: LocalDate,
    viewMode: ViewMode,
    onChooseMonthYear: () -> Unit,
    onToday: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onViewModeChange: (ViewMode) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val locale = LocalConfiguration.current.locales[0]
    val textMeasurer = rememberTextMeasurer()
    val titleStyle = MaterialTheme.typography.titleLarge
    val subtitleStyle = MaterialTheme.typography.labelMedium
    val fullDate = selectedDate.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale))
    Surface(modifier = modifier, color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onToday, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.Today, contentDescription = stringResource(R.string.calendar_today))
            }
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clickable(onClickLabel = stringResource(R.string.calendar_choose_month_year), role = Role.Button, onClick = onChooseMonthYear)
                    .semantics { contentDescription = fullDate },
                contentAlignment = Alignment.CenterStart,
            ) {
                val availableWidth = constraints.maxWidth
                // Measure with the rendered theme style and current font scale, not a dp breakpoint.
                fun fits(text: String, style: androidx.compose.ui.text.TextStyle) =
                    textMeasurer.measure(text, style, softWrap = false).size.width <= availableWidth

                val fullMonth = selectedDate.month.getDisplayName(DateTextStyle.FULL_STANDALONE, locale)
                val shortMonth = selectedDate.month.getDisplayName(DateTextStyle.SHORT_STANDALONE, locale)
                val month = if (fits(fullMonth, titleStyle)) fullMonth else shortMonth
                val subtitleCandidates = when (viewMode) {
                    ViewMode.MONTH -> listOf(selectedDate.format(DateTimeFormatter.ofPattern("yyyy", locale)))
                    ViewMode.WEEK -> listOf(
                        stringResource(R.string.calendar_week_subtitle, selectedDate.format(DateTimeFormatter.ofPattern("w · yyyy", locale))),
                        selectedDate.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)),
                        selectedDate.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale)),
                    )
                    ViewMode.DAY -> listOf(
                        fullDate,
                        selectedDate.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)),
                        selectedDate.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale)),
                    )
                }
                val subtitle = subtitleCandidates.firstOrNull { fits(it, subtitleStyle) } ?: subtitleCandidates.last()
                // Allow wrapping at extreme scales rather than clipping or reducing typography.
                Column {
                    Text(month, style = titleStyle)
                    Text(subtitle, style = subtitleStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            IconButton(onClick = onPrevious, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.ChevronLeft, contentDescription = stringResource(R.string.calendar_previous))
            }
            IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.ChevronRight, contentDescription = stringResource(R.string.calendar_next))
            }
            CalendarViewMenu(viewMode = viewMode, onViewModeChange = onViewModeChange)
            IconButton(onClick = onSearch, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.Search, contentDescription = stringResource(R.string.calendar_search_events))
            }
        }
    }
}

@Composable
internal fun CalendarViewMenu(viewMode: ViewMode, onViewModeChange: (ViewMode) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = stringResource(R.string.calendar_view_selected)
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.size(48.dp)) {
            Icon(
                Icons.Default.CalendarViewMonth,
                contentDescription = stringResource(R.string.calendar_view_menu_description, stringResource(viewMode.labelRes())),
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            ViewMode.entries.forEach { mode ->
                DropdownMenuItem(
                    text = { Text(stringResource(mode.labelRes())) },
                    leadingIcon = {
                        Icon(
                            when (mode) {
                                ViewMode.MONTH -> Icons.Default.CalendarViewMonth
                                ViewMode.WEEK -> Icons.Default.CalendarViewWeek
                                ViewMode.DAY -> Icons.Default.CalendarViewDay
                            },
                            contentDescription = null,
                        )
                    },
                    trailingIcon = {
                        if (mode == viewMode) Icon(Icons.Default.Check, contentDescription = selectedLabel)
                    },
                    modifier = Modifier.semantics { this.selected = mode == viewMode },
                    onClick = {
                        onViewModeChange(mode)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun MonthDayCell(
    date: LocalDate,
    inMonth: Boolean,
    isToday: Boolean,
    events: List<Event>,
    tasks: List<Task>,
    calendarsById: Map<String, CalendarEntity>,
    fallbackColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    spanRows: Int = 0,
    hiddenSpans: Int = 0,
    holidays: List<GermanPublicHoliday> = emptyList(),
) {
    val accent = weekdayAccent(date.dayOfWeek, MaterialTheme.colorScheme.onSurface)
    val overflowLineHeight = monthOverflowHeight()
    val metrics = com.timeleaf.ui.settings.LocalUserPreferences.current.monthDensity.chipMetrics()
    val chipHeight = monthChipHeight(metrics)
    val chipGap = monthChipGap(metrics)
    val rowHeight = chipHeight + chipGap

    BoxWithConstraints(
        modifier = modifier
            .background(if (inMonth) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainerLow)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = listOf(
                    date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)),
                    holidays.joinToString { it.name },
                ).filter(String::isNotBlank).joinToString(", ")
            }
            .padding(horizontal = 1.5.dp, vertical = 2.dp),
    ) {
        val itemCount = events.size + tasks.size + holidays.size
        val visibleCount = monthVisibleCount(
            itemCount = itemCount,
            availableHeight = (maxHeight - 26.dp - rowHeight * spanRows).value,
            chipHeight = chipHeight.value,
            gap = chipGap.value,
            overflowHeight = overflowLineHeight.value,
            hiddenSpans = hiddenSpans,
        )
        val visibleHolidays = holidays.take(visibleCount)
        val remainingCapacity = (visibleCount - visibleHolidays.size).coerceAtLeast(0)
        val visibleEvents = events.take(remainingCapacity)
        val visibleTasks = tasks.take((remainingCapacity - visibleEvents.size).coerceAtLeast(0))
        val hiddenCount = itemCount - visibleCount + hiddenSpans

        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(
                        if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    date.dayOfMonth.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                    color = when {
                        isToday -> MaterialTheme.colorScheme.onPrimary
                        !inMonth -> accent.copy(alpha = 0.35f)
                        else -> accent
                    },
                )
            }
            if (spanRows > 0) Spacer(modifier = Modifier.height(rowHeight * spanRows))
            if (itemCount > 0 || hiddenSpans > 0) {
                Spacer(modifier = Modifier.height(2.dp))
                Column(
                    verticalArrangement = Arrangement.spacedBy(chipGap),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    visibleHolidays.forEach { holiday ->
                        PublicHolidayLabel(
                            holiday = holiday,
                            clipHeight = chipHeight,
                            metrics = metrics,
                        )
                    }
                    visibleEvents.forEach { event ->
                        val calendar = calendarsById[event.calendarId]?.takeUnless { it.isDeleted }
                        val calendarColor = parseHexColor(calendar?.color, fallbackColor)
                        val labelColor = event.labelColor.takeIf { event.visibility == "full" }
                        val eventColor = parseHexColor(labelColor, calendarColor)
                        MonthEventBar(
                            title = (if (event.isDirty) "\u21BB " else "") +
                                (if (event.pinned) "📌 ${event.title}" else event.title),
                            backgroundColor = if (inMonth) eventColor else eventColor.copy(alpha = 0.45f),
                            calendarColor = labelColor?.let {
                                if (inMonth) calendarColor else calendarColor.copy(alpha = 0.45f)
                            },
                            eventId = event.id,
                        )
                    }
                    visibleTasks.forEach { task ->
                        MonthEventBar(
                            title = (if (task.isDirty) "\u21BB " else "") + task.title,
                            backgroundColor = if (inMonth) TaskChipColor else TaskChipColor.copy(alpha = 0.45f),
                            eventId = "task-${task.id}",
                            showTaskSymbol = true,
                        )
                    }
                    if (hiddenCount > 0) {
                        Text(
                            text = "+$hiddenCount more",
                            fontSize = 10.sp,
                            lineHeight = 14.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * TimeTree-style day sheet: shown when a day in the month grid is tapped.
 * Lists the day's events; tapping an event opens the detail (comments) screen,
 * the pencil opens the editor, and the plus creates a new event on that day.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DayEventsSheet(
    date: LocalDate,
    events: List<Event>,
    tasks: List<Task>,
    calendarsById: Map<String, CalendarEntity>,
    fallbackColor: Color,
    attendeeSummaries: Map<String, String>,
    holidays: List<GermanPublicHoliday> = emptyList(),
    onDismiss: () -> Unit,
    onEventClick: (Event) -> Unit,
    onEditEvent: (Event) -> Unit,
    onTaskClick: (Task) -> Unit,
    onAddEvent: () -> Unit,
) {
    val locale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
    val orderedEvents = remember(events, locale) { orderCalendarEvents(events, locale) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        date.format(DateTimeFormatter.ofPattern("EEEE")),
                        style = MaterialTheme.typography.labelMedium,
                        color = weekdayAccent(
                            date.dayOfWeek,
                            MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                    Text(
                        date.format(DateTimeFormatter.ofPattern("MMMM d, yyyy")),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                FilledIconButton(onClick = onAddEvent) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.calendar_add_event_on_day))
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.calendar_close_day_agenda))
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            if (events.isEmpty() && tasks.isEmpty() && holidays.isEmpty()) {
                EmptyDayAgenda("No events or tasks")
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(holidays, key = { "holiday-${it.date}-${it.name}" }) { holiday ->
                        PublicHolidayLabel(
                            holiday = holiday,
                            modifier = Modifier.padding(vertical = 6.dp),
                            showJurisdiction = true,
                        )
                    }
                    items(orderedEvents) { event ->
                        val calendar = calendarsById[event.calendarId]?.takeUnless { it.isDeleted }
                        EventCard(
                            event = event,
                            calendarColor = parseHexColor(calendar?.color, fallbackColor),
                            attendeeSummary = attendeeSummaries[event.id],
                            labelColor = event.labelColor.takeIf { event.visibility == "full" }
                                ?.let { parseHexColor(it, fallbackColor) },
                            calendarName = calendar?.name,
                            onClick = { onEventClick(event) },
                            onEdit = if (event.canEdit) ({ onEditEvent(event) }) else null,
                        )
                    }
                    items(tasks, key = { "task-${it.id}-${it.occurrenceDueDate ?: it.dueDate}" }) { task ->
                        CalendarTaskCard(task = task, onClick = { onTaskClick(task) })
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyDayAgenda(label: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Default.EventAvailable, contentDescription = null,
            tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
    }
}


@Composable
private fun MonthEventBar(
    title: String,
    backgroundColor: Color,
    calendarColor: Color? = null,
    eventId: String? = null,
    showTaskSymbol: Boolean = false,
) {
    val effectiveBackground = backgroundColor.compositeOver(MaterialTheme.colorScheme.surface)
    val textColor = if (effectiveBackground.luminance() > 0.55f) Color(0xFF111827) else Color.White
    val metrics = com.timeleaf.ui.settings.LocalUserPreferences.current.monthDensity.chipMetrics()
    val shape = RoundedCornerShape(4.dp)
    val labelStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = metrics.fontSize.sp,
        lineHeight = metrics.lineHeight.sp,
        fontWeight = FontWeight.Medium,
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(monthChipHeight(metrics))
            .clip(shape)
            .background(backgroundColor)
            .then(if (eventId != null) Modifier.testTag("month-event-fill-$eventId") else Modifier)
            .then(if (calendarColor != null) Modifier.border(1.dp, calendarColor, shape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (showTaskSymbol) {
            Row(
                modifier = Modifier
                    .padding(horizontal = 5.dp)
                    .testTag("month-task-content-$eventId"),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Default.CheckBox,
                    contentDescription = null,
                    tint = textColor,
                    modifier = Modifier.size(metrics.fontSize.dp),
                )
                Spacer(Modifier.width(2.dp))
                Text(
                    text = title,
                    textAlign = TextAlign.Center,
                    color = textColor,
                    style = labelStyle,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Clip,
                )
            }
        } else {
            Text(
                text = title,
                modifier = Modifier.fillMaxWidth().padding(
                    start = 5.dp,
                    end = 5.dp,
                    top = metrics.verticalPadding.dp,
                    bottom = metrics.verticalPadding.dp,
                ),
                textAlign = TextAlign.Center,
                color = textColor,
                style = labelStyle,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
            )
        }
    }
}
@Composable
fun DayView(
    currentDate: LocalDate,
    events: List<Event>,
    tasks: List<Task>,
    calendarsById: Map<String, CalendarEntity>,
    fallbackColor: Color,
    onEventClick: (Event) -> Unit,
    modifier: Modifier = Modifier,
    onEditEvent: ((Event) -> Unit)? = null,
    onTaskClick: (Task) -> Unit = {},
    attendeeSummaries: Map<String, String> = emptyMap(),
    holidays: List<GermanPublicHoliday> = emptyList(),
    onDateChange: ((LocalDate) -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
) {
    val zone = com.timeleaf.ui.settings.LocalUserPreferences.current.displayZone()
    val locale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
    val dayEvents = remember(events, currentDate, zone, locale) {
        orderCalendarEvents(events.filter { it.occursOn(currentDate, zone) }, locale)
    }
    val dayTasks = tasks.filter { it.dueDate == currentDate }
    
    val scope = rememberCoroutineScope()
    var horizontalOffset by remember { mutableFloatStateOf(0f) }
    var navigationInProgress by remember { mutableStateOf(false) }

    BoxWithConstraints(modifier = modifier.fillMaxSize().testTag("day-view")) {
        val widthPx = constraints.maxWidth.toFloat()
        val density = LocalDensity.current
        val swipeThreshold = with(density) { 56.dp.toPx() }.coerceAtMost(widthPx * 0.25f)
        val swipeModifier = if (onDateChange == null) Modifier else Modifier.pointerInput(
            currentDate,
            onDateChange,
            widthPx,
        ) {
            detectHorizontalDragGestures(
                onDragCancel = {
                    if (!navigationInProgress) {
                        scope.launch {
                            animate(horizontalOffset, 0f, animationSpec = tween(160)) { value, _ ->
                                horizontalOffset = value
                            }
                        }
                    }
                },
                onDragEnd = {
                    if (!navigationInProgress) {
                        val startOffset = horizontalOffset
                        val targetDate = adjacentDayForHorizontalSwipe(currentDate, startOffset)
                        scope.launch {
                            navigationInProgress = true
                            try {
                                if (targetDate != null && abs(startOffset) >= swipeThreshold) {
                                    val exitDirection = if (startOffset < 0f) -1f else 1f
                                    animate(startOffset, exitDirection * widthPx, animationSpec = tween(150)) { value, _ ->
                                        horizontalOffset = value
                                    }
                                    onDateChange(targetDate)
                                    horizontalOffset = -exitDirection * widthPx
                                    animate(horizontalOffset, 0f, animationSpec = tween(180)) { value, _ ->
                                        horizontalOffset = value
                                    }
                                } else {
                                    animate(startOffset, 0f, animationSpec = tween(140)) { value, _ ->
                                        horizontalOffset = value
                                    }
                                }
                            } finally {
                                horizontalOffset = 0f
                                navigationInProgress = false
                            }
                        }
                    }
                },
                onHorizontalDrag = { change, dragAmount ->
                    if (!navigationInProgress) {
                        change.consume()
                        horizontalOffset = (horizontalOffset + dragAmount).coerceIn(-widthPx, widthPx)
                    }
                },
            )
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .then(swipeModifier)
                .graphicsLayer { translationX = horizontalOffset }
                .testTag("day-view-list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(key = "date-${currentDate}") {
                Text(currentDate.format(DateTimeFormatter.ofPattern("EEEE, d MMMM")),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 12.dp))
            }
            holidays.forEach { holiday ->
                item(key = "holiday-${holiday.date}") {
                    PublicHolidayLabel(holiday, Modifier.padding(bottom = 6.dp), showJurisdiction = true)
                }
            }
            if (dayEvents.isEmpty() && dayTasks.isEmpty() && holidays.isEmpty()) {
                item {
                    EmptyDayAgenda("No events or tasks on this day")
                }
            } else {
                items(dayEvents) { event ->
                    val calendar = calendarsById[event.calendarId]?.takeUnless { it.isDeleted }
                    EventCard(
                        event = event,
                        calendarColor = parseHexColor(calendar?.color, fallbackColor),
                        attendeeSummary = attendeeSummaries[event.id],
                        labelColor = event.labelColor.takeIf { event.visibility == "full" }
                            ?.let { parseHexColor(it, fallbackColor) },
                        calendarName = calendar?.name,
                        onClick = { onEventClick(event) },
                        onEdit = if (event.canEdit) onEditEvent?.let { edit -> { edit(event) } } else null,
                    )
                }
                items(dayTasks, key = { "task-${it.id}-${it.occurrenceDueDate ?: it.dueDate}" }) { task ->
                    CalendarTaskCard(task = task, onClick = { onTaskClick(task) })
                }
            }
        }
    }
}

@Composable
private fun CalendarTaskCard(task: Task, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("calendar-task-card-${task.id}")
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = MaterialTheme.shapes.small,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(48.dp)
                    .background(TaskChipColor, RoundedCornerShape(2.dp)),
            )
            Spacer(Modifier.width(12.dp))
            Icon(Icons.Default.CheckBox, contentDescription = null, tint = TaskChipColor)
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(task.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (task.isDirty) {
                    Text(
                        stringResource(R.string.event_pending),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                Text(stringResource(R.string.calendar_task_due_today), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun EventCard(
    event: Event,
    calendarColor: Color,
    attendeeSummary: String?,
    labelColor: Color? = null,
    calendarName: String? = null,
    onClick: () -> Unit = {},
    onEdit: (() -> Unit)? = null,
) {
    val surface = MaterialTheme.colorScheme.surface
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("event-card-${event.id}")
            .semantics {
                contentDescription = listOfNotNull(
                    event.title,
                    calendarName?.takeIf(String::isNotBlank),
                ).joinToString(", ")
            },
        colors = CardDefaults.cardColors(
            containerColor = surface
        ),
        shape = MaterialTheme.shapes.small,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.width(64.dp).padding(end = 8.dp)) {
                Text(
                    if (event.allDay) stringResource(R.string.event_all_day)
                    else event.startAt.atZone(com.timeleaf.ui.settings.LocalUserPreferences.current.displayZone()).format(DateTimeFormatter.ofPattern("HH:mm")),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (!event.allDay) Text(
                    event.endAt.atZone(com.timeleaf.ui.settings.LocalUserPreferences.current.displayZone()).format(DateTimeFormatter.ofPattern("HH:mm")),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .height(48.dp)
                        .testTag("event-calendar-color-${event.id}")
                        .background(calendarColor, RoundedCornerShape(2.dp)),
                )
                labelColor?.let { color ->
                    Spacer(modifier = Modifier.width(2.dp))
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(48.dp)
                            .testTag("event-label-color-${event.id}")
                            .background(color, RoundedCornerShape(2.dp)),
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    (if (event.isDirty) "\u21BB " else "") +
                        (if (event.pinned) "📌 ${event.title}" else event.title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (event.isDirty) {
                    Text(
                        stringResource(R.string.event_pending),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                attendeeSummary?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                event.location?.let {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Place,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (onEdit != null) {
                IconButton(onClick = onEdit) {
                    Icon(
                        Icons.Default.Edit,
                        contentDescription = stringResource(R.string.calendar_edit_event),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

internal fun formatDayEventAttendeeSummary(
    attendees: List<EventAttendeeDto>,
    optionalSuffix: String,
): String? = attendees.mapNotNull { attendee ->
    val name = attendee.displayName?.takeIf(String::isNotBlank) ?: return@mapNotNull null
    if (attendee.isOptional) "$name$optionalSuffix" else name
}.takeIf { it.isNotEmpty() }?.joinToString(" · ")

private sealed interface EventAttendeeLoad {
    data class Loaded(val attendees: List<EventAttendeeDto>) : EventAttendeeLoad
    data object Failed : EventAttendeeLoad
}

internal fun eventTimeLabel(event: Event, zone: ZoneId, allDayLabel: String): String =
    if (event.allDay) allDayLabel
    else "${event.startAt.atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))} - ${event.endAt.atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))}"

enum class ViewMode {
    MONTH, WEEK, DAY
}

private val ViewModeStateSaver = Saver<ViewMode, String>(
    save = { it.name },
    restore = { saved -> ViewMode.entries.firstOrNull { it.name == saved } ?: ViewMode.MONTH },
)

@Composable
internal fun rememberCalendarViewMode(): MutableState<ViewMode> =
    rememberSaveable(stateSaver = ViewModeStateSaver) { mutableStateOf(ViewMode.MONTH) }

internal fun calendarViewModeAfterLink(current: ViewMode, forceMonthView: Boolean): ViewMode =
    if (forceMonthView) ViewMode.MONTH else current

private fun ViewMode.labelRes(): Int = when (this) {
    ViewMode.MONTH -> R.string.calendar_view_month
    ViewMode.WEEK -> R.string.calendar_view_week
    ViewMode.DAY -> R.string.calendar_view_day
}

/**
 * Full-screen search over all events the user can see. Queries
 * `GET /events/search` with a 300 ms debounce; tapping a result jumps the
 * calendar to the event's start date and opens the event detail screen.
 */
@Composable
private fun EventSearchDialog(
    calendarsById: Map<String, CalendarEntity>,
    fallbackColor: Color,
    onDismiss: () -> Unit,
    onEventSelected: (EventDto) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val deps = remember(context) { context.uiDeps() }
    val zone = com.timeleaf.ui.settings.LocalUserPreferences.current.displayZone()

    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<EventDto>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }

    // Debounced remote search: each keystroke restarts this effect, so the
    // request only fires after the query has been stable for 300 ms.
    LaunchedEffect(query) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            results = emptyList()
            searching = false
            searchError = null
            return@LaunchedEffect
        }
        searching = true
        searchError = null
        delay(300.milliseconds)
        try {
            val response = withContext(Dispatchers.IO) {
                deps.api().searchEvents(query = trimmed, limit = 30)
            }
            if (response.error != null) {
                searchError = resources.getString(apiErrorMessageResource(response.error.code))
                results = emptyList()
            } else {
                results = response.data.orEmpty()
            }
        } catch (e: Exception) {
            searchError = context.userFacingErrorMessage(e)
            results = emptyList()
        } finally {
            searching = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.calendar_close_search))
                    }
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(stringResource(R.string.calendar_search_placeholder)) },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.calendar_clear_search))
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
                HorizontalDivider()

                when {
                    searching -> Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                    searchError != null -> Text(
                        searchError!!,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(16.dp),
                    )
                    query.isNotBlank() && results.isEmpty() -> Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "No matching events",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                    else -> LazyColumn(modifier = Modifier.weight(1f)) {
                        items(results, key = { "${it.id}-${it.startAt}" }) { dto ->
                                    val calendar = calendarsById[dto.calendarId]?.takeUnless { it.isDeleted }
                                    SearchResultRow(
                                        dto = dto,
                                        calendarColor = parseHexColor(calendar?.color, fallbackColor),
                                        labelColor = dto.labelColor.takeIf { dto.visibility == "full" }
                                            ?.let { parseHexColor(it, fallbackColor) },
                                        calendarName = calendar?.name,
                                zone = zone,
                                onClick = { onEventSelected(dto) },
                            )
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SearchResultRow(
    dto: EventDto,
    calendarColor: Color,
    labelColor: Color?,
    calendarName: String?,
    zone: ZoneId,
    onClick: () -> Unit,
) {
    val start = remember(dto.startAt, dto.allDay, zone) {
        runCatching { Instant.parse(dto.startAt).atZone(if (dto.allDay) ZoneOffset.UTC else zone) }.getOrNull()
    }
    val dateLabel = when {
        start == null -> ""
        dto.allDay -> start.format(DateTimeFormatter.ofPattern("EEE, MMM d, yyyy"))
        else -> start.format(DateTimeFormatter.ofPattern("EEE, MMM d, yyyy · HH:mm"))
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = listOfNotNull(
                    dto.title,
                    calendarName?.takeIf(String::isNotBlank),
                    dateLabel.takeIf(String::isNotBlank),
                ).joinToString(", ")
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(24.dp)
                .testTag("search-calendar-marker-${dto.id}")
                .background(calendarColor, RoundedCornerShape(2.dp)),
        )
        if (labelColor != null) {
            Spacer(modifier = Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .testTag("search-label-marker-${dto.id}")
                    .background(labelColor),
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                if (dto.pinned) "📌 ${dto.title}" else dto.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (dateLabel.isNotEmpty()) {
                Text(
                    dateLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
