package com.timeleaf.ui.widgets

import android.app.Application
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.widget.TextView
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import androidx.test.core.app.ApplicationProvider
import androidx.core.content.edit
import com.google.gson.Gson
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.db.dao.CollaborationDao
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.dao.TaskDao
import com.timeleaf.data.db.entity.CalendarEntity
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.network.EventAttendeeDto
import com.timeleaf.data.network.EventDto
import com.timeleaf.data.network.PersonDto
import com.timeleaf.data.network.TaskDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.repository.toEntity
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Instant
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.io.IOException
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.HttpException
import retrofit2.Response

/** Exercises API -> authorized projection -> persisted snapshot -> toggle/model, without Room. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class MonthWidgetSyncTest {
    private lateinit var context: Context
    private lateinit var api: TimeLeafApi
    private lateinit var eventDao: EventDao
    private lateinit var taskDao: TaskDao
    private lateinit var calendarDao: CalendarDao
    private val gson = Gson()
    private val widgetId = 42
    private val day = LocalDate.now().withDayOfMonth(17)
    private val month = day.withDayOfMonth(1)
    private val zone = ZoneId.systemDefault()
    private val people = listOf(PersonDto("self", "account", "Alex", true), PersonDto("child", null, "Emma", true))

    private fun event(id: String, visibility: String = "full", calendar: String = "chosen"): EventDto =
        gson.fromJson("""{"id":"$id","calendar_id":"$calendar","created_by":"self","title":"Secret $id",
            "start_at":"${day.atTime(10, 0).atZone(zone).toInstant()}",
            "end_at":"${day.atTime(11, 0).atZone(zone).toInstant()}",
            "status":"confirmed","visibility":"$visibility","participants_visible":false,
            "created_at":"2026-10-01T00:00:00Z","updated_at":"2026-10-01T00:00:00Z"}""", EventDto::class.java)

    private fun task(id: String, assignee: String? = null, calendar: String = "other"): TaskDto =
        gson.fromJson("""{"id":"$id","calendar_id":"$calendar","created_by":"self","title":"Task $id",
            "assigned_to":${assignee?.let { "\"$it\"" } ?: "null"},"due_date":"$day","status":"open",
            "priority":"medium","created_at":"2026-10-01T00:00:00Z","updated_at":"2026-10-01T00:00:00Z"}""", TaskDto::class.java)

    private fun calendarEntity(id: String) = CalendarEntity(id, "self", id, "#368F6A", null, false,
        Instant.now(), createdAt = Instant.EPOCH, updatedAt = Instant.EPOCH)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        mockkObject(SessionStore)
        every { SessionStore.hasSession(any()) } returns true
        every { SessionStore.userId(any()) } returns "account"
        every { SessionStore.serverBaseUrl(any(), any()) } returns "https://example.invalid/"
        MonthWidgetPrefs.clear(context, widgetId)
        MonthWidgetStore.clearAll(context)
        MonthWidgetPrefs.setSelection(context, widgetId, 0, day.toEpochDay())
        api = mockk()
        eventDao = mockk(relaxed = true)
        taskDao = mockk(relaxed = true)
        calendarDao = mockk(relaxed = true)
        coEvery { eventDao.getEventsBetween(any(), any(), any()) } returns emptyList()
        coEvery { taskDao.getActiveTasks() } returns emptyList()
        coEvery { calendarDao.getAllCalendarsOnce() } returns emptyList()
        val deps = mockk<WidgetEntryPoint>()
        mockkStatic("com.timeleaf.ui.widgets.WidgetEntryPointKt")
        every { any<Context>().widgetDeps() } returns deps
        every { deps.api() } returns api
        every { deps.eventDao() } returns eventDao
        every { deps.taskDao() } returns taskDao
        every { deps.calendarDao() } returns calendarDao
        val collaborationDao = mockk<CollaborationDao>(relaxed = true)
        every { deps.collaborationDao() } returns collaborationDao
        coEvery { collaborationDao.eventAttendeesForEvents(any(), any()) } returns emptyList()
        coEvery { api.getPeople() } returns ApiResponse(people, null)
        val calendars = listOf("chosen", "other").map { id ->
            gson.fromJson("""{"id":"$id","owner_id":"self","name":"$id","color":"#368F6A"}""", CalendarDto::class.java)
        }
        coEvery { api.getCalendars() } returns ApiResponse(calendars, null)
        coEvery { api.getTasks() } returns ApiResponse(emptyList(), null)
    }

    @After
    fun tearDown() {
        unmockkObject(SessionStore)
        unmockkStatic("com.timeleaf.ui.widgets.WidgetEntryPointKt")
    }

    @Test
    fun `widget configuration selection can be seeded from cached people and calendars`() {
        MonthWidgetPrefs.setPeople(context, widgetId, setOf("self"), setOf("chosen"))

        MonthWidgetStore.seedSelection(
            context,
            widgetId,
            listOf(MonthWidgetPerson("self", "Alex", "account")),
            listOf("chosen"),
            listOf("Family"),
            zone,
        )

        val selection = MonthWidgetStore.readSelection(context, widgetId)
        assertNotNull(selection)
        assertEquals(listOf("Alex"), selection!!.people.map { it.name })
        assertEquals(listOf("Family"), selection.calendarNames)
    }

    private fun snapshot() = checkNotNull(MonthWidgetStore.read(context, widgetId, month))
    private suspend fun model() = MonthWidgetDataSource.getModel(context, widgetId)

    @Test
    fun `offline appears after three failed sync connections and clears on success`() = runBlocking {
        val manager = mockk<AppWidgetManager>()
        val params = mockk<WorkerParameters>(relaxed = true)
        val provider = ComponentName(context, MonthCalendarWidget::class.java)
        mockkStatic(AppWidgetManager::class)
        mockkObject(MonthCalendarWidget.Companion)
        try {
            every { AppWidgetManager.getInstance(context) } returns manager
            every { manager.getAppWidgetInfo(widgetId) } returns AppWidgetProviderInfo().apply { this.provider = provider }
            every { params.inputData } returns workDataOf("widget_id" to widgetId)
            coEvery { MonthCalendarWidget.refreshSingle(context, widgetId, false) } returns Unit
            coEvery { MonthCalendarWidget.refreshAll(context, false) } returns Unit
            MonthWidgetPrefs.setPeople(context, widgetId, emptySet())
            coEvery { api.getPeople() } throws IOException("connection failed")

            repeat(2) {
                assertEquals(ListenableWorker.Result.retry(), MonthWidgetSyncWorker(context, params).doWork())
                assertFalse(model().isOffline)
            }
            MonthWidgetPrefs.setSelection(context, widgetId, 0, day.plusDays(1).toEpochDay())
            assertEquals(ListenableWorker.Result.retry(), MonthWidgetSyncWorker(context, params).doWork())
            assertTrue(model().isOffline)
            val root = MonthCalendarWidget.createViews(context, widgetId, model(), 320)
                .apply(context, AppWidgetHostView(context))
            assertEquals(context.getString(R.string.widget_sync_offline),
                root.findViewById<TextView>(R.id.widget_month_sync_compact).text.toString())

            coEvery { api.getPeople() } returns ApiResponse(people, null)
            assertEquals(ListenableWorker.Result.success(), MonthWidgetSyncWorker(context, params).doWork())
            assertFalse(model().isOffline)

            coEvery { api.getPeople() } throws IOException("connection failed")
            repeat(3) { MonthWidgetSyncWorker(context, params).doWork() }
            assertTrue(model().isOffline)
            coEvery { api.getPeople() } throws HttpException(Response.error<Any>(503, "{}".toResponseBody()))
            assertEquals(ListenableWorker.Result.retry(), MonthWidgetSyncWorker(context, params).doWork())
            assertFalse(model().isOffline)
            coEvery { api.getPeople() } throws IOException("connection failed")
            repeat(2) { MonthWidgetSyncWorker(context, params).doWork() }
            assertFalse(model().isOffline)
            MonthWidgetPrefs.setPeople(context, widgetId, setOf("self"))
            coEvery { api.getPeople() } returns ApiResponse(people, null)
            coEvery { api.getPeopleEvents(any(), any(), any(), any()) } throws IOException("connection failed")
            repeat(3) { MonthWidgetSyncWorker(context, params).doWork() }
            assertFalse("A successful API call resets the failure streak", model().isOffline)
            coEvery { api.getPeople() } throws IOException("connection failed")
            repeat(2) { MonthWidgetSyncWorker(context, params).doWork() }
            assertTrue(model().isOffline)
        } finally {
            unmockkObject(MonthCalendarWidget.Companion)
            unmockkStatic(AppWidgetManager::class)
        }
    }

    @Test
    fun `sustained network loss shows offline without API attempts and clears after sync`() = runBlocking {
        val connectivityManager = mockk<ConnectivityManager>()
        val workManager = mockk<WorkManager>(relaxed = true)
        val params = mockk<WorkerParameters>(relaxed = true)
        val callback = slot<ConnectivityManager.NetworkCallback>()
        var online = false
        mockkObject(WorkManager.Companion)
        mockkStatic("com.timeleaf.ui.widgets.MonthWidgetConnectivityKt")
        mockkObject(MonthCalendarWidget.Companion)
        try {
            every { WorkManager.getInstance(context) } returns workManager
            every { hasValidatedInternet(any()) } answers { online }
            every { connectivityManager.registerDefaultNetworkCallback(capture(callback)) } returns Unit
            coEvery { MonthCalendarWidget.refreshAll(context, false) } returns Unit
            MonthWidgetConnectivityMonitor(connectivityManager) {
                MonthWidgetOfflineCheck.onNetworkChanged(context, connectivityManager)
            }.start()

            val worker = MonthWidgetOfflineWorker(context, params)
            ShadowSystemClock.advanceBy(Duration.ofMillis(14_999))
            online = true
            callback.captured.onAvailable(mockk())
            assertEquals(ListenableWorker.Result.success(), worker.doWork())
            assertFalse(model().isOffline)
            online = false
            callback.captured.onLost(mockk())
            ShadowSystemClock.advanceBy(Duration.ofMillis(14_999))
            assertEquals(ListenableWorker.Result.retry(), worker.doWork())
            assertFalse(model().isOffline)
            ShadowSystemClock.advanceBy(Duration.ofMillis(1))
            assertEquals(ListenableWorker.Result.success(), worker.doWork())
            assertTrue(model().isOffline)
            val root = MonthCalendarWidget.createViews(context, widgetId, model(), 320)
                .apply(context, AppWidgetHostView(context))
            assertEquals(context.getString(R.string.widget_sync_offline),
                root.findViewById<TextView>(R.id.widget_month_sync_compact).text.toString())
            coVerify(exactly = 0) { api.getPeople() }

            online = true
            callback.captured.onAvailable(mockk())
            assertTrue(model().isOffline)
            MonthWidgetPrefs.setPeople(context, widgetId, emptySet())
            assertTrue(MonthWidgetStore.sync(context, widgetId))
            assertFalse(model().isOffline)
        } finally {
            unmockkObject(MonthCalendarWidget.Companion)
            unmockkStatic("com.timeleaf.ui.widgets.MonthWidgetConnectivityKt")
            unmockkObject(WorkManager.Companion)
        }
    }

    @Test
    fun `missing month snapshot falls back to Room with widget filters`() = runBlocking {
        val selectedDate = month.plusMonths(1).withDayOfMonth(17)
        MonthWidgetPrefs.setPeople(context, widgetId, setOf("child"), setOf("chosen"))
        MonthWidgetPrefs.toggleTasks(context, widgetId)
        MonthWidgetPrefs.setSelection(context, widgetId, 1, selectedDate.toEpochDay())
        val selection = MonthWidgetSnapshot(MonthWidgetStore.owner(context)!!, month.toString(), zone.id,
            listOf("child"), listOf(MonthWidgetPerson("child", "Emma")), emptyList(), System.currentTimeMillis(),
            listOf("chosen"), listOf("chosen"))
        context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE)
            .edit(commit = true) { putString("snapshot_$widgetId", gson.toJson(selection)) }

        fun roomEvent(id: String, calendarId: String, visibility: String = "full") = event(id, visibility, calendarId)
            .copy(startAt = selectedDate.atTime(10, 0).atZone(zone).toInstant().toString(),
                endAt = selectedDate.atTime(11, 0).atZone(zone).toInstant().toString())
            .toEntity()

        coEvery { eventDao.getEventsBetween(any(), any(), any()) } returns listOf(
            roomEvent("calendar-event", "chosen"),
            roomEvent("person-event", "other").copy(filterPersonIds = listOf("child")),
            roomEvent("other-person-event", "other").copy(filterPersonIds = listOf("stranger")),
            roomEvent("busy-event", "chosen", "busy"),
            roomEvent("deleted-event", "chosen").copy(isDeleted = true),
        )
        val assignedRoomTask = task("assigned-task", "child").copy(dueDate = selectedDate.toString()).toEntity()
        coEvery { taskDao.getActiveTasks() } returns listOf(
            assignedRoomTask,
            task("calendar-task", null, "chosen").copy(dueDate = selectedDate.toString()).toEntity(),
            task("unassigned-task", "stranger").copy(dueDate = selectedDate.toString()).toEntity(),
        )
        coEvery { calendarDao.getAllCalendarsOnce() } returns listOf(
            calendarEntity("chosen"), calendarEntity("other"),
        )

        assertEquals(1, projectMonthWidgetRoomTasks(listOf(assignedRoomTask), setOf("child"), emptySet(),
            month.plusMonths(1).minusDays(month.plusMonths(1).dayOfWeek.value - 1L), zone).size)
        assertNotNull(MonthWidgetStore.readSelection(context, widgetId))
        val model = model()
        val offlineSnapshot = checkNotNull(model.snapshot)
        assertNull(model.lastSyncedAt)
        assertEquals(setOf("calendar-event", "person-event", "busy-event", "assigned-task", "calendar-task"),
            offlineSnapshot.entries.map { it.id }.toSet())
        val busy = offlineSnapshot.entries.single { it.id == "busy-event" }
        assertEquals("Belegt", busy.title)
        assertNull(busy.color)
        assertTrue(busy.busy)
        assertEquals(setOf("calendar-event", "person-event", "busy-event", "assigned-task", "calendar-task"),
            model.selectedEvents.map { it.id }.toSet())
        coVerify(exactly = 1) { taskDao.getActiveTasks() }
        coVerify(exactly = 0) { api.getPeople() }
        coVerify(exactly = 0) { api.getPeopleEvents(any(), any(), any(), any()) }
        coVerify(exactly = 0) { api.getCalendars() }
        coVerify(exactly = 0) { api.getTasks() }
    }

    @Test
    fun `authorization rejection prevents Room fallback from restoring the cleared projection`() = runBlocking {
        val roomEvent = event("revoked-event", calendar = "chosen").copy(
            startAt = day.atTime(10, 0).atZone(zone).toInstant().toString(),
            endAt = day.atTime(11, 0).atZone(zone).toInstant().toString(),
        ).toEntity().copy(filterPersonIds = listOf("self"))
        coEvery { eventDao.getEventsBetween(any(), any(), any()) } returns listOf(roomEvent)
        coEvery { calendarDao.getAllCalendarsOnce() } returns listOf(calendarEntity("chosen"))
        MonthWidgetStore.blockProjectionAfterAuthorizationFailure(context, widgetId)

        val blockedModel = model()

        assertTrue(MonthWidgetStore.isProjectionBlocked(context, widgetId))
        assertNull(blockedModel.snapshot)
        assertTrue(blockedModel.selectedEvents.isEmpty())
        assertNull(MonthWidgetStore.readSelection(context, widgetId))
        coVerify(exactly = 0) { eventDao.getEventsBetween(any(), any(), any()) }

        coEvery { api.getPeopleEvents(any(), any(), any(), any()) } returns ApiResponse(emptyList(), null)
        assertTrue(MonthWidgetStore.sync(context, widgetId))
        assertFalse(MonthWidgetStore.isProjectionBlocked(context, widgetId))
    }

    @Test
    fun `people query uses Person ids and keeps attendance proof with redacted rosters`() = runBlocking {
        MonthWidgetPrefs.setPeople(context, widgetId, setOf("self", "child"))
        val busy = event("busy", "busy")
        val title = event("title", "title")
        val hiddenRoster = event("hidden-roster")
        val override = event("override").copy(parentEventId = "parent")
        val redactedOverride = event("redacted-override", "title").copy(parentEventId = "parent")
        // The backend query counts non-declined parent attendance, not created_by/owner_id.
        // Creator-only, owned-calendar-only and unrelated events are absent from this API;
        // the widget must not query owned calendars to add them back.
        coEvery { api.getPeopleEvents(any(), any(), any(), any()) } returns
            ApiResponse(listOf(busy, title, hiddenRoster, override, override, redactedOverride), null)
        coEvery { api.getEventAttendees("title") } returns ApiResponse(emptyList(), null)
        coEvery { api.getEventAttendees("hidden-roster") } returns ApiResponse(emptyList(), null)
        coEvery { api.getEventAttendees("redacted-override") } returns ApiResponse(emptyList(), null)
        coEvery { api.getEventAttendees("override") } returns
            ApiResponse(listOf(EventAttendeeDto("a", "parent", "child", "pending")), null)
        coEvery { api.getTasks() } returns ApiResponse(listOf(task("assigned", "child"), task("creator-only"),
            task("unrelated", "stranger"), task("account-id", "account"), task("owned-only", calendar = "chosen")), null)

        assertTrue(MonthWidgetStore.sync(context, widgetId))
        assertEquals(setOf("busy", "title", "hidden-roster", "override", "redacted-override", "assigned"),
            snapshot().entries.map { it.id }.toSet())
        val busyEntry = snapshot().entries.single { it.id == "busy" }
        assertEquals("Belegt", busyEntry.title)
        assertTrue(busyEntry.busy)
        assertNull(busyEntry.color)
        assertEquals("", busyEntry.people)
        assertFalse(busyEntry.pending)
        assertEquals("Emma (Offen)", snapshot().entries.single { it.id == "override" }.people)
        assertEquals("", snapshot().entries.single { it.id == "redacted-override" }.people)
        val gridStart = month.minusDays((month.dayOfWeek.value - 1).toLong())
        coVerify(exactly = 1) { api.getPeopleEvents("self,child", gridStart.atStartOfDay(zone).toInstant().toString(),
            gridStart.plusDays(42).atStartOfDay(zone).toInstant().toString(), "any") }
        coVerify(exactly = 0) { api.getEvents(any(), any(), any()) }
        coVerify(exactly = 0) { api.getEventAttendees("busy") }
        coVerify(exactly = 1) { api.getEventAttendees("override") }
        coVerify(exactly = 0) { api.getEventAttendees("parent") }
        assertEquals(5, model().selectedEvents.size)
    }

    @Test
    fun `calendar only includes unrelated and unassigned entries but respects event visibility`() = runBlocking {
        MonthWidgetPrefs.setPeople(context, widgetId, emptySet(), setOf("chosen"))
        val full = event("creator-only")
        coEvery { api.getEvents("chosen", any(), any()) } returns ApiResponse(listOf(full, full,
            event("unrelated"), event("busy", "busy"), event("title", "title"), event("hidden", "none"),
            event("unknown", "unknown"), event("cancelled").copy(status = "cancelled"),
            event("deleted").copy(deletedAt = "2026-01-01T00:00:00Z")), null)
        coEvery { api.getTasks() } returns ApiResponse(listOf(task("unassigned", calendar = "chosen"),
            task("unrelated-assignment", "stranger", "chosen"), task("not-chosen", "self"),
            task("done", calendar = "chosen").copy(status = "done"),
            task("undated", calendar = "chosen").copy(dueDate = null)), null)

        assertTrue(MonthWidgetStore.sync(context, widgetId))
        assertEquals(setOf("creator-only", "unrelated", "busy", "title", "unassigned", "unrelated-assignment"),
            snapshot().entries.map { it.id }.toSet())
        assertEquals("Belegt", snapshot().entries.single { it.id == "busy" }.title)
        assertNull(snapshot().entries.single { it.id == "busy" }.color)
        assertNull(snapshot().entries.single { it.id == "title" }.color)
        assertEquals(listOf("chosen"), snapshot().selectedCalendars)
        assertTrue(snapshot().selectedPeople.isEmpty())
        coVerify(exactly = 0) { api.getPeopleEvents(any(), any(), any(), any()) }
        coVerify(exactly = 0) { api.getEventAttendees(any()) }
        coVerify(exactly = 0) { api.getEvents("other", any(), any()) }
        assertEquals(4, model().selectedEvents.size)
        MonthWidgetPrefs.toggleTasks(context, widgetId)
        assertEquals(6, model().selectedEvents.size)
    }

    @Test
    fun `combined selection is a union and duplicates use authorized details independently of task toggle`() = runBlocking {
        MonthWidgetPrefs.setPeople(context, widgetId, setOf("child"), setOf("chosen"))
        val duplicate = event("duplicate")
        coEvery { api.getPeopleEvents(any(), any(), any(), any()) } returns ApiResponse(listOf(
            duplicate.copy(visibility = "busy"), event("person-only", "busy", "other")), null)
        coEvery { api.getEvents("chosen", any(), any()) } returns ApiResponse(listOf(
            duplicate, duplicate, event("calendar-only-creator"), event("unrelated-calendar")), null)
        val both = task("both", "child", "chosen")
        coEvery { api.getTasks() } returns ApiResponse(listOf(both, both, task("person-task", "child"),
            task("unassigned-calendar-task", calendar = "chosen"), task("unrelated-calendar-task", "stranger", "chosen"),
            task("creator-only"), task("outside", "stranger"), task("account-not-person", "account")), null)

        assertTrue(MonthWidgetStore.sync(context, widgetId))
        val stored = snapshot()
        assertEquals(8, stored.entries.size)
        assertEquals(setOf("both", "person-task", "unassigned-calendar-task", "unrelated-calendar-task"),
            stored.entries.filter { it.task }.map { it.id }.toSet())
        val merged = stored.entries.single { it.id == "duplicate" }
        assertEquals("Secret duplicate", merged.title)
        assertFalse(merged.busy)
        assertEquals("#368F6A", merged.color)
        val before = model()
        assertEquals(4, before.selectedEvents.size)
        MonthWidgetPrefs.toggleTasks(context, widgetId)
        val shown = model()
        assertEquals(8, shown.selectedEvents.size)
        assertEquals(before.selectedEvents, shown.selectedEvents.filterNot { it.isTask })
        MonthWidgetPrefs.toggleTasks(context, widgetId)
        assertEquals(before, model())
        assertEquals(stored, snapshot())
        coVerify(exactly = 1) { api.getPeopleEvents("child", any(), any(), "any") }
        coVerify(exactly = 1) { api.getEvents("chosen", any(), any()) }
        coVerify(exactly = 1) { api.getCalendars() }
        coVerify(exactly = 1) { api.getTasks() }
        coVerify(exactly = 0) { api.getEventAttendees(any()) }
    }

    @Test
    fun `recurring API tasks persist every grid occurrence while hidden and toggle without fetching`() = runBlocking {
        MonthWidgetPrefs.setPeople(context, widgetId, setOf("child"))
        coEvery { api.getPeopleEvents(any(), any(), any(), any()) } returns ApiResponse(emptyList(), null)
        val gridStart = month.minusDays((month.dayOfWeek.value - 1).toLong())
        val master = task("recurring", "child").copy(dueDate = gridStart.minusWeeks(2).toString(),
            recurrenceRule = "FREQ=DAILY")
        coEvery { api.getTasks() } returns ApiResponse(listOf(master, master), null)

        assertTrue(MonthWidgetStore.sync(context, widgetId))
        val stored = snapshot()
        assertEquals(MONTH_WIDGET_PROJECTION_VERSION, stored.projectionVersion)
        assertEquals(42, stored.entries.size)
        assertTrue(stored.entries.all { it.task && it.id == "recurring" })
        assertEquals(gridStart.atStartOfDay(zone).toInstant().toString(), stored.entries.first().start)
        assertEquals(gridStart.plusDays(41).atStartOfDay(zone).toInstant().toString(), stored.entries.last().start)
        assertTrue(model().selectedEvents.isEmpty())
        MonthWidgetPrefs.toggleTasks(context, widgetId)
        val visible = model()
        assertEquals(42, visible.occurrences.size)
        assertEquals(1, visible.selectedEvents.size)
        assertTrue(visible.dayCells.all { it.dotColors.size == 1 })
        assertEquals(stored, snapshot())
        coVerify(exactly = 1) { api.getTasks() }
    }

    @Test
    fun `unversioned and obsolete projections are not rendered offline or after toggling`() = runBlocking {
        MonthWidgetPrefs.setPeople(context, widgetId, setOf("child"))
        val old = MonthWidgetSnapshot(MonthWidgetStore.owner(context)!!, month.toString(), zone.id,
            listOf("child"), listOf(MonthWidgetPerson("child", "Emma")), listOf(
                MonthWidgetEntry("old-creator-only", "Must disappear", event("old").startAt,
                    event("old").endAt, false, null, false, "", false)), 1L)
        val preferences = context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE)
        for (version in listOf(null, MONTH_WIDGET_PROJECTION_VERSION - 1, MONTH_WIDGET_PROJECTION_VERSION + 1)) {
            val json = gson.toJsonTree(old).asJsonObject
            if (version == null) json.remove("projectionVersion") else json.addProperty("projectionVersion", version)
            preferences.edit(commit = true) { putString("snapshot_$widgetId", json.toString()) }
            assertNull(MonthWidgetStore.read(context, widgetId, month))
            assertTrue(model().selectedEvents.isEmpty())
            MonthWidgetPrefs.toggleTasks(context, widgetId)
            assertTrue(model().selectedEvents.isEmpty())
        }
        coEvery { api.getPeople() } throws java.io.IOException("offline")
        try {
            MonthWidgetStore.sync(context, widgetId)
            fail("Offline sync must fail")
        } catch (_: java.io.IOException) {
            assertNull(model().snapshot)
        }
        coEvery { api.getPeople() } returns ApiResponse(people, null)
        coEvery { api.getPeopleEvents(any(), any(), any(), any()) } returns ApiResponse(emptyList(), null)
        assertTrue(MonthWidgetStore.sync(context, widgetId))
        assertEquals(MONTH_WIDGET_PROJECTION_VERSION, snapshot().projectionVersion)
        assertTrue(snapshot().entries.isEmpty())
    }
}
