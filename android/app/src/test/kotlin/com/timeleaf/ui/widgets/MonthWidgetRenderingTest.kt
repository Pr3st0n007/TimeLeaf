package com.timeleaf.ui.widgets

import android.app.Application
import android.appwidget.AppWidgetHostView
import android.content.Context
import android.content.ComponentName
import android.appwidget.AppWidgetProviderInfo
import android.os.Bundle
import android.widget.RemoteViews
import android.content.Intent
import android.content.res.Configuration
import android.appwidget.AppWidgetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.ImageView
import android.graphics.drawable.BitmapDrawable
import com.timeleaf.data.preferences.MonthDensity
import com.timeleaf.data.preferences.UserPreferencesRepository
import com.timeleaf.ui.calendar.widgetSpanMetrics
import androidx.test.core.app.ApplicationProvider
import com.google.gson.Gson
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.network.PersonDto
import com.timeleaf.domain.model.Task
import com.timeleaf.domain.model.TaskPriority
import com.timeleaf.domain.model.TaskStatus
import kotlinx.coroutines.flow.flowOf
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.verify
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
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MonthWidgetRenderingTest {
    private lateinit var context: Context
    private val widgetId = 42
    private val day = LocalDate.now().withDayOfMonth(17)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        runBlocking { UserPreferencesRepository(context).setMonthDensity(MonthDensity.STANDARD) }
        mockkObject(SessionStore)
        every { SessionStore.hasSession(any()) } returns true
        every { SessionStore.userId(any()) } returns "account"
        every { SessionStore.serverBaseUrl(any(), any()) } returns "https://example.invalid/"
        MonthWidgetPrefs.clear(context, widgetId)
        MonthWidgetStore.clearAll(context)
        MonthWidgetPrefs.setSelection(context, widgetId, 0, day.toEpochDay())
        MonthWidgetPrefs.setPeople(context, widgetId, setOf("self", "child"))
        val entries = (1..12).map { index ->
            MonthWidgetEntry("event-$index", if (index == 1) "Gemeinsamer Termin mit einem langen, gut lesbaren Titel" else "Termin $index",
                day.atTime(8 + index, 0).atZone(ZoneId.systemDefault()).toInstant().toString(),
                day.atTime(9 + index, 0).atZone(ZoneId.systemDefault()).toInstant().toString(),
                false, listOf("#368F6A", "#C47838", "#4877BC")[index % 3], false, "Alex · Emma", false)
        }
        val snapshot = MonthWidgetSnapshot(MonthWidgetStore.owner(context)!!, day.withDayOfMonth(1).toString(),
            ZoneId.systemDefault().id, listOf("self", "child"),
            listOf(MonthWidgetPerson("self", "Alex", "account"), MonthWidgetPerson("child", "Emma")), entries, System.currentTimeMillis())
        context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE).edit()
            .putString("snapshot_$widgetId", Gson().toJson(snapshot)).commit()
    }

    @After
    fun tearDown() {
        runBlocking { UserPreferencesRepository(context).setMonthDensity(MonthDensity.STANDARD) }
        unmockkObject(SessionStore)
        unmockkStatic("com.timeleaf.ui.widgets.WidgetEntryPointKt")
    }

    private fun model(): MonthWidgetModel = runBlocking { MonthWidgetDataSource.getModel(context, widgetId) }

    @Test
    fun `standard restores density when a launcher recycles a compact agenda row`() {
        val event = model().selectedEvents.first()
        val compact = MonthCalendarWidget.eventRow(context, event, day, MonthDensity.COMPACT)
        val root = compact.apply(context, LinearLayout(context))
        assertEquals(48, root.minimumHeight)
        assertEquals(1, root.findViewById<TextView>(R.id.widget_event_title).maxLines)
        MonthCalendarWidget.eventRow(context, event, day, MonthDensity.STANDARD).reapply(context, root)
        assertEquals(56, root.minimumHeight)
        assertEquals(6, root.paddingTop)
        assertEquals(2, root.findViewById<TextView>(R.id.widget_event_title).maxLines)
        assertEquals(14f, root.findViewById<TextView>(R.id.widget_event_title).textSize, 0.01f)
    }

    @Test
    fun `density change refreshes every existing widget without a network fetch`() = runBlocking {
        val manager = mockk<AppWidgetManager>()
        val provider = ComponentName(context, MonthCalendarWidget::class.java)
        val updates = mutableMapOf<Int, RemoteViews>()
        mockkStatic(AppWidgetManager::class)
        try {
            every { AppWidgetManager.getInstance(any()) } returns manager
            every { manager.getAppWidgetIds(provider) } returns intArrayOf(widgetId, widgetId + 1)
            every { manager.getAppWidgetInfo(any()) } returns AppWidgetProviderInfo().apply { this.provider = provider }
            every { manager.getAppWidgetOptions(any()) } returns Bundle()
            every { manager.updateAppWidget(any<Int>(), any<RemoteViews>()) } answers {
                updates[firstArg<Int>()] = secondArg<RemoteViews>()
                Unit
            }
            UserPreferencesRepository(context).setMonthDensity(MonthDensity.COMPACT)
            MonthCalendarWidget.refreshAll(context, fetch = false)
            assertEquals(setOf(widgetId, widgetId + 1), updates.keys)
            verify(exactly = 1) { manager.updateAppWidget(widgetId, any<RemoteViews>()) }
            verify(exactly = 1) { manager.updateAppWidget(widgetId + 1, any<RemoteViews>()) }
            val root = updates.getValue(widgetId).apply(context, LinearLayout(context))
            val list = root.findViewById<ListView>(R.id.widget_month_events)
            assertEquals(1, list.adapter.getView(0, null, list).findViewById<TextView>(R.id.widget_event_title).maxLines)
        } finally {
            unmockkStatic(AppWidgetManager::class)
        }
    }

    @Test
    fun `density widget matrix light 360`() = densityWidgets(360)

    @Test
    @Config(qualifiers = "night-mdpi")
    fun `density widget matrix dark 360`() = densityWidgets(360)

    @Test
    fun `density widget matrix light 480`() = densityWidgets(480)

    @Test
    @Config(qualifiers = "night-mdpi")
    fun `density widget matrix dark 480`() = densityWidgets(480)

    private fun densityWidgets(width: Int) {
        val baseContext = context
        val snapshot = checkNotNull(MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1)))
        val spans = (1..5).map { index ->
            MonthWidgetEntry("span-$index", "Family trip $index with a long title",
                day.atStartOfDay(ZoneId.systemDefault()).toInstant().toString(),
                day.plusDays(3).atStartOfDay(ZoneId.systemDefault()).toInstant().toString(),
                true, "#368F6A", false, "", false)
        }
        context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE).edit()
            .putString("snapshot_$widgetId", Gson().toJson(snapshot.copy(entries = snapshot.entries + spans))).commit()
        for (scale in listOf(1f, 1.3f)) {
            context = baseContext.createConfigurationContext(Configuration(baseContext.resources.configuration).apply { fontScale = scale })
            val laneCounts = mutableListOf<Int>()
            val rowHeights = mutableListOf<Int>()
            for (density in MonthDensity.entries) {
                runBlocking { UserPreferencesRepository(context).setMonthDensity(density) }
                assertEquals(density, model().monthDensity)
                assertEquals(density, runBlocking { MonthWidgetDataSource.getModel(context, widgetId + 1).monthDensity })
                val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
                val root = render(480, "month-density-${density.name.lowercase()}-$width-${if (night) "dark" else "light"}-font$scale", width)
                val grid = root.findViewById<LinearLayout>(R.id.widget_month_grid)
                val dayIndex = model().dayCells.indexOfFirst { it.date == day }
                val week = grid.getChildAt(dayIndex / 7)
                val cell = week.findViewById<LinearLayout>(R.id.widget_week_row).getChildAt(dayIndex % 7)
                val image = week.findViewById<ImageView>(R.id.widget_week_span_image)
                val bitmap = (image.drawable as BitmapDrawable).bitmap
                val rowPixels = kotlin.math.ceil(density.widgetSpanMetrics().pitch(scale) * 2).toInt()
                val lanes = bitmap.height / rowPixels
                laneCounts += lanes
                assertEquals("+${9 + 5 - lanes}", cell.findViewById<TextView>(R.id.widget_day_more).text.toString())
                assertTrue("Date header and spans must not overlap", week.findViewById<View>(R.id.widget_week_row).bottom <=
                    week.findViewById<View>(R.id.widget_week_spans).top)
                val list = root.findViewById<ListView>(R.id.widget_month_events)
                assertEquals(17, list.adapter.count)
                val eventRow = list.adapter.getView(5, null, list)
                val title = eventRow.findViewById<TextView>(R.id.widget_event_title)
                assertEquals(if (density == MonthDensity.COMPACT) 1 else 2, title.maxLines)
                assertTrue(eventRow.minimumHeight >= 48)
                rowHeights += eventRow.minimumHeight
            }
            assertTrue(rowHeights[1] < rowHeights[0])
            assertTrue(laneCounts[1] >= laneCounts[0])
            if (scale > 1f) assertTrue("Compact fits an extra span at large fonts", laneCounts[1] > laneCounts[0])
        }
    }

    @Test
    @Config(sdk = [28])
    fun `legacy factory applies compact density without changing event navigation`() {
        val service = org.robolectric.Robolectric.buildService(MonthWidgetListService::class.java).create().get()
        val factory = service.onGetViewFactory(Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            .putExtra("selected_date", day.toString())
            .putExtra("selection_version", MonthWidgetPrefs.getSelectionVersion(context, widgetId))
            .putExtra("month_density", MonthDensity.COMPACT.name))
        factory.onDataSetChanged()
        val root = checkNotNull(factory.getViewAt(0)).apply(context, LinearLayout(context))
        assertEquals(1, root.findViewById<TextView>(R.id.widget_event_title).maxLines)
        assertEquals(48, root.minimumHeight)
        assertEquals(12, factory.count)
    }

    @Test
    fun `multi-day widget bars span dates without duplicating agenda entries`() {
        val snapshot = checkNotNull(MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1)))
        val start = day.minusDays(2).atTime(18, 0).atZone(ZoneId.systemDefault()).toInstant()
        val entry = MonthWidgetEntry("trip", "Family trip across several dates", start.toString(),
            day.plusDays(3).atTime(10, 0).atZone(ZoneId.systemDefault()).toInstant().toString(),
            false, "#368F6A", false, "Alex", false)
        context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE).edit()
            .putString("snapshot_$widgetId", Gson().toJson(snapshot.copy(entries = snapshot.entries + entry))).commit()
        val root = render(480, "month-spanning-events")
        val grid = root.findViewById<LinearLayout>(R.id.widget_month_grid)
        assertTrue((0 until grid.childCount).any { grid.getChildAt(it).findViewById<View>(R.id.widget_week_spans).visibility == View.VISIBLE })
        assertEquals(1, model().selectedEvents.count { it.id == "trip" })
        assertTrue(model().dayCells.first { it.date == day }.hasMore)
        assertTrue(root.findViewById<ListView>(R.id.widget_month_events).height >= 56)
        val compact = render(320, "month-spanning-compact")
        assertTrue(compact.findViewById<ListView>(R.id.widget_month_events).height >= 56)
        val compactGrid = compact.findViewById<LinearLayout>(R.id.widget_month_grid)
        for (weekIndex in 0 until compactGrid.childCount) {
            val week = compactGrid.getChildAt(weekIndex)
            val dateRow = week.findViewById<LinearLayout>(R.id.widget_week_row)
            for (dayIndex in 0 until dateRow.childCount) {
                val number = dateRow.getChildAt(dayIndex).findViewById<TextView>(R.id.widget_day_number)
                assertEquals("Dates stay start-aligned with or without events", 0, number.left)
            }
            if (week.findViewById<View>(R.id.widget_week_spans).visibility == View.VISIBLE) {
                val number = dateRow.getChildAt(0).findViewById<TextView>(R.id.widget_day_number)
                assertTrue("Date numbers must fit above spanning bars", dateRow.height >= number.height)
            }
        }
    }

    private fun render(height: Int, name: String, width: Int = 360): View {
        val host = AppWidgetHostView(context)
        val views = MonthCalendarWidget.createViews(context, widgetId, model(), height)
        val root = views.apply(context, host)
        host.addView(root)
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val output = File("build/reports/widget/$name.png")
        requireNotNull(output.parentFile).mkdirs()
        output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return root
    }

    @Test
    fun `compact widget has a complete event row without truncating the month grid`() {
        val root = render(320, "month-compact")
        val list = root.findViewById<ListView>(R.id.widget_month_events)
        assertTrue("The compact layout needs at least one full event row", list.height >= 56)
        assertEquals(6, root.findViewById<LinearLayout>(R.id.widget_month_grid).childCount)
        assertEquals(12, list.adapter.count)
        assertEquals(View.GONE, root.findViewById<View>(R.id.widget_month_sync).visibility)
        assertTrue(list.getChildAt(0).height <= list.height)
    }

    @Test
    fun `tall widget gives its extra space to a scrollable uncapped event list`() {
        val root = render(680, "month-tall-light")
        val list = root.findViewById<ListView>(R.id.widget_month_events)
        assertEquals(12, list.adapter.count)
        assertTrue(list.height > 250)
        assertTrue(list.canScrollVertically(1))
        assertEquals(2, list.adapter.getView(0, null, list).findViewById<TextView>(R.id.widget_event_title).maxLines)
    }

    @Test
    @Config(qualifiers = "night-mdpi")
    fun `dark mode uses a dark surface and readable foreground`() {
        render(680, "month-tall-dark")
        val surface = context.getColor(R.color.widget_surface)
        val text = context.getColor(R.color.widget_text)
        assertTrue(android.graphics.Color.luminance(surface) < 0.1)
        assertTrue(android.graphics.Color.luminance(text) > 0.6)
    }

    @Test
    fun `snapshot is rejected after logout account change filter change and session invalidation`() {
        assertNotNull(MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1)))
        every { SessionStore.hasSession(any()) } returns false
        assertNull(MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1)))
        every { SessionStore.hasSession(any()) } returns true
        every { SessionStore.userId(any()) } returns "other-account"
        assertNull(MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1)))
        every { SessionStore.userId(any()) } returns "account"
        MonthWidgetPrefs.setPeople(context, widgetId, setOf("self"))
        assertNull(MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1)))
        MonthWidgetPrefs.setPeople(context, widgetId, setOf("self", "child"))
        assertNull(MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1)))
        MonthWidgetStore.clearAll(context)
        assertNull(MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1)))
    }

    @Test
    fun `absolute selected date survives a month boundary`() {
        val future = LocalDate.now().plusMonths(2).withDayOfMonth(10)
        MonthWidgetPrefs.setSelection(context, widgetId, -7, future.toEpochDay())
        val state = MonthWidgetDataSource.resolveWidgetState(context, widgetId)
        assertEquals(2, state.monthOffset)
        assertEquals(future.toEpochDay(), state.selectedEpochDay)
    }

    @Test
    @Config(sdk = [28])
    fun `legacy list factory rejects stale selection and logged out sessions`() {
        val service = org.robolectric.Robolectric.buildService(MonthWidgetListService::class.java).create().get()
        val intent = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            .putExtra("selected_date", day.toString())
            .putExtra("selection_version", MonthWidgetPrefs.getSelectionVersion(context, widgetId))
        val factory = service.onGetViewFactory(intent)
        factory.onDataSetChanged()
        assertEquals(12, factory.count)
        assertNotNull(factory.getViewAt(0))
        MonthWidgetPrefs.setSelection(context, widgetId, 0, day.plusDays(1).toEpochDay())
        assertEquals(0, factory.count)
        assertNull(factory.getViewAt(0))
        every { SessionStore.hasSession(any()) } returns false
        assertEquals(0, factory.count)
    }

    private fun api(): TimeLeafApi {
        val api = mockk<TimeLeafApi>()
        val deps = mockk<WidgetEntryPoint>()
        mockkStatic("com.timeleaf.ui.widgets.WidgetEntryPointKt")
        every { any<Context>().widgetDeps() } returns deps
        every { deps.api() } returns api
        coEvery { api.getPeople() } returns ApiResponse(listOf(PersonDto("self", "account", "Alex", true),
            PersonDto("child", null, "Emma", true)), null)
        return api
    }

    @Test
    fun `successful empty server response removes previously visible events`() = runBlocking {
        val api = api()
        coEvery { api.getPeopleEvents(any(), any(), any(), any()) } returns ApiResponse(emptyList(), null)
        assertTrue(MonthWidgetStore.sync(context, widgetId))
        assertTrue(MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1))!!.entries.isEmpty())
    }

    @Test
    fun `an in flight query cannot restore data after session invalidation`() = runBlocking {
        val api = api()
        coEvery { api.getPeopleEvents(any(), any(), any(), any()) } coAnswers {
            MonthWidgetStore.clearAll(context)
            ApiResponse(emptyList(), null)
        }
        assertFalse(MonthWidgetStore.sync(context, widgetId))
        assertNull(MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1)))
    }

    @Test
    fun `an in flight query cannot overwrite a newer person filter`() = runBlocking {
        val api = api()
        coEvery { api.getPeopleEvents(any(), any(), any(), any()) } coAnswers {
            MonthWidgetPrefs.setPeople(context, widgetId, setOf("self"))
            ApiResponse(emptyList(), null)
        }
        assertFalse(MonthWidgetStore.sync(context, widgetId))
        assertEquals(setOf("self"), MonthWidgetPrefs.getPeople(context, widgetId))
        assertNull(MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1)))
    }

    @Test
    fun `content modes filter both day dots and the selected day list`() = contentModes(360)

    @Test
    @Config(qualifiers = "night-mdpi")
    fun `compact dark content modes remain readable with large text`() = contentModes(360)

    @Test
    fun `wide content modes remain readable with large text`() = contentModes(480)

    @Test
    @Config(qualifiers = "night-mdpi")
    fun `wide dark content modes remain readable with large text`() = contentModes(480)

    private fun contentModes(width: Int) {
        val snapshot = checkNotNull(MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1)))
        val deps = mockk<WidgetEntryPoint>()
        mockkStatic("com.timeleaf.ui.widgets.WidgetEntryPointKt")
        every { any<Context>().widgetDeps() } returns deps
        every { deps.taskRepository().getAllTasks() } returns flowOf(listOf(
            Task("task", "personal-calendar", "account", null, emptyList(), "Einkaufen für das gemeinsame Wochenende", null,
                TaskPriority.MEDIUM, day, TaskStatus.OPEN, 1),
            Task("done", "personal-calendar", "account", null, emptyList(), "Already done", null,
                TaskPriority.MEDIUM, day, TaskStatus.DONE, 1),
        ))
        for (fontScale in listOf(1f, 1.3f)) {
            context = context.createConfigurationContext(Configuration(context.resources.configuration).apply {
                this.fontScale = fontScale
            })
            MonthWidgetContent.entries.forEach { content ->
                MonthWidgetPrefs.setPeople(context, widgetId, setOf("self", "child"), content = content)
                context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE).edit()
                    .putString("snapshot_$widgetId", Gson().toJson(snapshot)).commit()
                val model = model()
                assertEquals(if (content.includesEvents) 12 else 0, model.selectedEvents.count { !it.isTask })
                assertEquals(if (content.includesTasks) 1 else 0, model.selectedEvents.count { it.isTask })
                val dayCell = model.dayCells.single { it.date == day }
                assertEquals(minOf(3, model.selectedEvents.size), dayCell.dotColors.size)
                assertEquals(model.selectedEvents.size > 3, dayCell.hasMore)
                val theme = if ((context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES) "dark" else "light"
                val root = render(680, "month-content-${content.name.lowercase()}-$width-$theme-font$fontScale", width)
                assertEquals(model.selectedEvents.size, root.findViewById<ListView>(R.id.widget_month_events).adapter.count)
                if (content.includesTasks) {
                    val list = root.findViewById<ListView>(R.id.widget_month_events)
                    val taskRow = list.adapter.getView(0, null, list)
                    assertEquals("Aufgabe", taskRow.findViewById<TextView>(R.id.widget_event_time).text.toString())
                    assertTrue(taskRow.findViewById<TextView>(R.id.widget_event_title).text.startsWith("\u2611 "))
                }
            }
        }
        every { SessionStore.hasSession(any()) } returns false
        assertTrue(model().selectedEvents.isEmpty())
    }

    @Test
    fun `task only sync avoids event requests`() = runBlocking {
        val api = api()
        MonthWidgetPrefs.setPeople(context, widgetId, setOf("self"), content = MonthWidgetContent.TASKS)
        assertTrue(MonthWidgetStore.sync(context, widgetId))
        assertEquals("account", MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1))!!.people.single().userId)
        io.mockk.coVerify(exactly = 0) { api.getPeopleEvents(any(), any(), any(), any()) }
    }

    @Test
    fun `empty state matches the selected content mode`() {
        val snapshot = checkNotNull(MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1))).copy(entries = emptyList())
        val deps = mockk<WidgetEntryPoint>()
        mockkStatic("com.timeleaf.ui.widgets.WidgetEntryPointKt")
        every { any<Context>().widgetDeps() } returns deps
        every { deps.taskRepository().getAllTasks() } returns flowOf(emptyList())
        MonthWidgetContent.entries.forEach { content ->
            MonthWidgetPrefs.setPeople(context, widgetId, setOf("self", "child"), content = content)
            context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE).edit()
                .putString("snapshot_$widgetId", Gson().toJson(snapshot)).commit()
            val root = render(320, "month-empty-${content.name.lowercase()}")
            assertEquals(View.GONE, root.findViewById<View>(R.id.widget_month_events).visibility)
            val empty = root.findViewById<TextView>(R.id.widget_month_empty)
            assertEquals(View.VISIBLE, empty.visibility)
            val expected = when (content) {
                MonthWidgetContent.EVENTS -> R.string.widget_month_no_events
                MonthWidgetContent.TASKS -> R.string.widget_month_no_tasks
                MonthWidgetContent.BOTH -> R.string.widget_month_no_items
            }
            assertEquals(context.getString(expected), empty.text.toString())
        }
    }
}