package com.timeleaf.ui.widgets

import android.app.Application
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.util.TypedValue
import android.widget.RemoteViews
import android.content.Intent
import android.content.res.Configuration
import android.appwidget.AppWidgetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.ConnectivityManager
import android.view.View
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.ImageView
import com.timeleaf.data.preferences.MonthDensity
import com.timeleaf.data.preferences.UserPreferencesRepository
import android.widget.ImageButton
import androidx.test.core.app.ApplicationProvider
import androidx.core.content.edit
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.core.view.isVisible
import com.google.gson.Gson
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.network.PersonDto
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.verify
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MonthWidgetRenderingTest {
    private lateinit var context: Context
    private var originalTimezone = "UTC"
    private var originalUseDeviceTimezone = false
    private val widgetId = 42
    private val day = LocalDate.now().withDayOfMonth(17)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        runBlocking {
            val preferences = UserPreferencesRepository(context)
            val original = preferences.prefsFlow.first()
            originalTimezone = original.timezone
            originalUseDeviceTimezone = original.useDeviceTimezone
            preferences.setMonthDensity(MonthDensity.STANDARD)
            preferences.setTimezone(ZoneId.systemDefault().id, true)
        }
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
            listOf(MonthWidgetPerson("self", "Alex", "account"), MonthWidgetPerson("child", "Emma")), entries + listOf(
                MonthWidgetEntry("task-1", "Aufgabe heute", day.atStartOfDay(ZoneId.systemDefault()).toInstant().toString(),
                    day.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toString(),
                    true, "#6B7280", false, "", false, task = true),
                MonthWidgetEntry("task-2", "Nur Aufgabe", day.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toString(),
                    day.plusDays(2).atStartOfDay(ZoneId.systemDefault()).toInstant().toString(),
                    true, "#6B7280", false, "", false, task = true)), System.currentTimeMillis(),
            projectionVersion = MONTH_WIDGET_PROJECTION_VERSION)
        context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE)
            .edit(commit = true) { putString("snapshot_$widgetId", Gson().toJson(snapshot)) }
    }

    @After
    fun tearDown() {
        runBlocking {
            UserPreferencesRepository(context).setMonthDensity(MonthDensity.STANDARD)
            UserPreferencesRepository(context).setTimezone(originalTimezone, originalUseDeviceTimezone)
        }
        unmockkObject(SessionStore)
        unmockkObject(MonthCalendarWidget.Companion)
        unmockkStatic("com.timeleaf.ui.widgets.WidgetEntryPointKt")
    }

    private fun model(): MonthWidgetModel =
        runBlocking { MonthWidgetDataSource.getModel(context, widgetId) }

    private suspend fun modelInCoroutine(): MonthWidgetModel =
        MonthWidgetDataSource.getModel(context, widgetId)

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
        val providerComponent = ComponentName(context, MonthCalendarWidget::class.java)
        val updates = mutableMapOf<Int, RemoteViews>()
        mockkStatic(AppWidgetManager::class)
        try {
            every { AppWidgetManager.getInstance(any()) } returns manager
            every { manager.getAppWidgetIds(providerComponent) } returns intArrayOf(widgetId, widgetId + 1)
            every { manager.getAppWidgetInfo(any()) } returns AppWidgetProviderInfo().apply { provider = providerComponent }
            every { manager.getAppWidgetOptions(any()) } returns Bundle()
            every { manager.updateAppWidget(any<Int>(), any<RemoteViews>()) } answers {
                updates[firstArg<Int>()] = secondArg<RemoteViews>()
            }
            UserPreferencesRepository(context).setMonthDensity(MonthDensity.COMPACT)
            MonthCalendarWidget.refreshAll(context, fetch = false)
            assertEquals(setOf(widgetId, widgetId + 1), updates.keys)
            verify(exactly = 1) { manager.updateAppWidget(widgetId, any<RemoteViews>()) }
            verify(exactly = 1) { manager.updateAppWidget(widgetId + 1, any<RemoteViews>()) }
        } finally {
            unmockkStatic(AppWidgetManager::class)
        }
        val root = updates.getValue(widgetId).apply(context, AppWidgetHostView(context))
        val list = root.findViewById<ListView>(R.id.widget_month_events)
        assertEquals(1, list.adapter.getView(0, null, list).findViewById<TextView>(R.id.widget_event_title).maxLines)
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
                true, "#368F6A", false, "", false,
                labelColor = if (index % 2 == 0) "#E74C3C" else "#E74C3C00")
        }
        context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE)
            .edit(commit = true) {
                putString("snapshot_$widgetId", Gson().toJson(snapshot.copy(entries = snapshot.entries + spans)))
            }
        for (scale in listOf(1f, 1.3f)) {
            context = baseContext.createConfigurationContext(Configuration(baseContext.resources.configuration).apply { fontScale = scale })
            val rowHeights = mutableListOf<Int>()
            val gridHeights = mutableListOf<Int>()
            for (density in MonthDensity.entries) {
                runBlocking { UserPreferencesRepository(context).setMonthDensity(density) }
                assertEquals(density, model().monthDensity)
                assertEquals(density, runBlocking { MonthWidgetDataSource.getModel(context, widgetId + 1).monthDensity })
                val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
                val root = render(480, "month-density-${density.name.lowercase()}-$width-${if (night) "dark" else "light"}-font$scale", width)
                val grid = root.findViewById<LinearLayout>(R.id.widget_month_grid)
                gridHeights += grid.height
                val dayIndex = model().dayCells.indexOfFirst { it.date == day }
                val cell = grid.getChildAt(dayIndex / 7).findViewById<LinearLayout>(R.id.widget_week_row).getChildAt(dayIndex % 7)
                // 12 events + 5 multi-day events: three dots, the rest counted.
                assertEquals("+14", cell.findViewById<TextView>(R.id.widget_day_more).text.toString())
                listOf(1, 2, 3).forEach { marker ->
                    val ring = cell.findViewById<ImageView>(
                        resourceIdForMarkerRing(marker),
                    )
                    val center = cell.findViewById<ImageView>(
                        resourceIdForMarkerCenter(marker),
                    )
                    assertEquals(View.VISIBLE, ring.visibility)
                    assertEquals(View.VISIBLE, center.visibility)
                    assertTrue(ring.left >= 0 && ring.right <= cell.width)
                    assertEquals(ring.left + ring.width / 2, center.left + center.width / 2)
                }
                val list = root.findViewById<ListView>(R.id.widget_month_events)
                assertEquals(17, list.adapter.count)
                val eventRow = list.adapter.getView(5, null, list)
                val title = eventRow.findViewById<TextView>(R.id.widget_event_title)
                assertEquals(if (density == MonthDensity.COMPACT) 1 else 2, title.maxLines)
                assertTrue(eventRow.minimumHeight >= 48)
                rowHeights += eventRow.minimumHeight
            }
            assertTrue(rowHeights[1] < rowHeights[0])
            assertEquals("Agenda density never changes the month grid", 1, gridHeights.distinct().size)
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
    fun `multi-day events are dots on every covered date and never resize the month`() {
        val plainHeights = listOf(320, 480, 680).associateWith { height ->
            render(height, "month-plain-$height").findViewById<LinearLayout>(R.id.widget_month_grid).height
        }
        val snapshot = checkNotNull(MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1)))
        val start = day.minusDays(2).atTime(18, 0).atZone(ZoneId.systemDefault()).toInstant()
        val entry = MonthWidgetEntry("trip", "Family trip across several dates", start.toString(),
            day.plusDays(3).atTime(10, 0).atZone(ZoneId.systemDefault()).toInstant().toString(),
            false, "#368F6A", false, "Alex", false)
        context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE)
            .edit(commit = true) {
                putString("snapshot_$widgetId", Gson().toJson(snapshot.copy(entries = snapshot.entries + entry)))
            }
        val tripColor = parseCalendarColorInt("#368F6A")
        val cells = model().dayCells
        for (offset in listOf(-2L, -1L, 1L, 2L, 3L)) {
            assertTrue("Day $offset shows the trip as a dot", tripColor in cells.single { it.date == day.plusDays(offset) }.dotColors)
        }
        assertEquals(1, model().selectedEvents.count { it.id == "trip" })
        assertTrue(cells.first { it.date == day }.hasMore)

        for ((height, name) in listOf(320 to "month-spanning-compact", 480 to "month-spanning-events", 680 to "month-spanning-tall")) {
            val root = render(height, name)
            val grid = root.findViewById<LinearLayout>(R.id.widget_month_grid)
            assertEquals("$name: the month keeps its height with multi-day events", plainHeights.getValue(height), grid.height)
            assertTrue(root.findViewById<ListView>(R.id.widget_month_events).height >= 56)
            val rowHeights = (0 until grid.childCount).map { grid.getChildAt(it).height }.distinct()
            assertTrue("$name: all weeks are equally tall, got $rowHeights", rowHeights.max() - rowHeights.min() <= 1)
            for (weekIndex in 0 until grid.childCount) {
                val dateRow = grid.getChildAt(weekIndex).findViewById<LinearLayout>(R.id.widget_week_row)
                for (dayIndex in 0 until dateRow.childCount) {
                    val cell = dateRow.getChildAt(dayIndex)
                    val content = cell.findViewById<View>(R.id.widget_day_root)
                    val number = cell.findViewById<TextView>(R.id.widget_day_number)
                    assertTrue("$name: dates are centered in their cell",
                        kotlin.math.abs((number.left + number.right) - content.width) <= 2)
                }
            }
        }
        val tall = render(680, "month-spanning-tall")
        assertTrue("Tall widgets show several agenda rows", tall.findViewById<ListView>(R.id.widget_month_events).height >= 4 * 56)
    }

    @Test
    fun `custom event color renders as one ringed calendar marker and on the selected agenda row`() {
        val snapshot = checkNotNull(MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1)))
        val customHex = "#E74C3C"
        val entry = MonthWidgetEntry("custom-color", "Custom color",
            day.atTime(6, 0).atZone(ZoneId.systemDefault()).toInstant().toString(),
            day.atTime(7, 0).atZone(ZoneId.systemDefault()).toInstant().toString(),
            false, "#368F6A", false, "", false, labelColor = customHex, calendarName = "Family")
        context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE)
            .edit(commit = true) {
                putString("snapshot_$widgetId", Gson().toJson(snapshot.copy(entries = snapshot.entries + entry)))
            }

        val model = model()
        val selected = model.selectedEvents.first { it.id == "custom-color" }
        assertEquals("#368F6A", "#%06X".format(selected.colorInt and 0xFFFFFF))
        assertEquals(0xFFE74C3C.toInt(), selected.labelColorInt)
        assertEquals(listOf("Family"), model.dayCells.single { it.date == day }.calendarNames)
        assertEquals(listOf(0xFFE74C3C.toInt(), null, null), model.dayCells.single { it.date == day }.labelDotColors)
        val root = render(480, "month-custom-event-color")
        val grid = root.findViewById<LinearLayout>(R.id.widget_month_grid)
        val dayIndex = model.dayCells.indexOfFirst { it.date == day }
        val cell = grid.getChildAt(dayIndex / 7)
            .findViewById<LinearLayout>(R.id.widget_week_row)
            .getChildAt(dayIndex % 7)
        val dot = cell.findViewById<ImageView>(R.id.widget_day_dot_1)
        val ring = cell.findViewById<ImageView>(R.id.widget_day_ring_1)
        val labelDot = cell.findViewById<ImageView>(R.id.widget_day_label_dot_1)
        val list = root.findViewById<ListView>(R.id.widget_month_events)
        val stripe = list.getChildAt(0).findViewById<ImageView>(R.id.widget_event_color)
        val labelMarker = list.getChildAt(0).findViewById<ImageView>(R.id.widget_event_label_color)

        assertEquals(View.GONE, dot.visibility)
        assertEquals(View.VISIBLE, ring.visibility)
        assertEquals(View.VISIBLE, labelDot.visibility)
        assertRingColor(ring, 0xFF368F6A.toInt())
        assertDotColor(labelDot, 0xFFE74C3C.toInt())
        assertEquals(0xFF368F6A.toInt(), renderedPixelAtCenter(stripe))
        assertEquals(0xFFE74C3C.toInt(), renderedPixelAtCenter(labelMarker))
        assertEquals("Combined calendar ring is 6dp", 6, ring.width)
        assertEquals("Combined event center is 2dp", 2, labelDot.width)
        assertEquals(ring.left + ring.width / 2, labelDot.left + labelDot.width / 2)
        assertEquals(ring.top + ring.height / 2, labelDot.top + labelDot.height / 2)
        assertEquals(View.VISIBLE, cell.findViewById<View>(R.id.widget_day_dot_2).visibility)
        assertEquals(View.GONE, cell.findViewById<View>(R.id.widget_day_ring_2).visibility)
        assertEquals(View.GONE, cell.findViewById<View>(R.id.widget_day_label_dot_2).visibility)
        assertEquals("Agenda calendar bar remains 4dp wide", 4, stripe.width)
        assertTrue("Agenda event marker is at least 4dp", labelMarker.width >= 4)
        assertTrue("Agenda colors are spatially separated", labelMarker.left - stripe.right >= 2)
        assertTrue(cell.findViewById<View>(R.id.widget_day_click_target).contentDescription.toString().contains("Family"))

        val unlabeledRow = MonthCalendarWidget.eventRow(
            context,
            selected.copy(labelColorInt = null, calendarName = null),
            day,
        ).apply(context, LinearLayout(context))
        assertEquals(View.GONE, unlabeledRow.findViewById<ImageView>(R.id.widget_event_label_color).visibility)

        val narrow = render(480, "month-custom-event-color-narrow", width = 250)
        val narrowGrid = narrow.findViewById<LinearLayout>(R.id.widget_month_grid)
        val narrowCell = narrowGrid.getChildAt(dayIndex / 7)
            .findViewById<LinearLayout>(R.id.widget_week_row)
            .getChildAt(dayIndex % 7)
        val narrowDots = narrowCell.findViewById<View>(R.id.widget_day_dots)
        assertTrue("Combined markers fit the minimum-width widget", narrowDots.width <= narrowCell.width)
    }

    @Test
    fun `partial and transparent custom event colors preserve calendar rings`() {
        val snapshot = checkNotNull(MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1)))
        val transparentEntry = MonthWidgetEntry(
            "transparent-color",
            "Transparent color",
            day.atTime(6, 0).atZone(ZoneId.systemDefault()).toInstant().toString(),
            day.atTime(7, 0).atZone(ZoneId.systemDefault()).toInstant().toString(),
            false,
            "#368F6A",
            false,
            "",
            false,
            labelColor = "#E74C3C00",
        )
        val partialEntry = transparentEntry.copy(
            id = "partial-color",
            title = "Partial color",
            start = day.atTime(6, 30).atZone(ZoneId.systemDefault()).toInstant().toString(),
            end = day.atTime(7, 30).atZone(ZoneId.systemDefault()).toInstant().toString(),
            labelColor = "#E74C3C80",
        )
        context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE)
            .edit(commit = true) {
                putString(
                    "snapshot_$widgetId",
                    Gson().toJson(snapshot.copy(entries = snapshot.entries + transparentEntry + partialEntry)),
                )
            }

        val model = model()
        val dayCell = model.dayCells.single { it.date == day }
        assertEquals(0x00E74C3C, dayCell.labelDotColors[0])
        assertEquals(0x80E74C3C.toInt(), dayCell.labelDotColors[1])
        val root = render(480, "month-transparent-event-color")
        val dayIndex = model.dayCells.indexOfFirst { it.date == day }
        val cell = root.findViewById<LinearLayout>(R.id.widget_month_grid)
            .getChildAt(dayIndex / 7)
            .findViewById<LinearLayout>(R.id.widget_week_row)
            .getChildAt(dayIndex % 7)
        val calendarRing = cell.findViewById<ImageView>(R.id.widget_day_ring_1)
        val transparentDot = cell.findViewById<ImageView>(R.id.widget_day_label_dot_1)
        val partialDot = cell.findViewById<ImageView>(R.id.widget_day_label_dot_2)
        assertEquals(View.VISIBLE, calendarRing.visibility)
        assertRingColor(calendarRing, 0xFF368F6A.toInt())
        assertDotColor(transparentDot, 0x00E74C3C)
        assertDotColor(partialDot, 0x80E74C3C.toInt())
        assertEquals(View.VISIBLE, transparentDot.visibility)
        assertEquals(View.VISIBLE, partialDot.visibility)

        val fadedModel = model.copy(dayCells = model.dayCells.map {
            if (it.date == day) it.copy(isCurrentMonth = false) else it
        })
        val fadedCell = render(480, "month-transparent-event-color-adjacent", widgetModel = fadedModel)
            .findViewById<LinearLayout>(R.id.widget_month_grid)
            .getChildAt(dayIndex / 7)
            .findViewById<LinearLayout>(R.id.widget_week_row)
            .getChildAt(dayIndex % 7)
        assertDotColor(fadedCell.findViewById<ImageView>(R.id.widget_day_label_dot_2), 0x80E74C3C.toInt(), 102)

        // The same tinting path is used by agenda rows, including launcher reapplication.
        val transparent = model.selectedEvents.first { it.id == "transparent-color" }
        val partial = model.selectedEvents.first { it.id == "partial-color" }
        val agendaRow = MonthCalendarWidget.eventRow(context, transparent, day)
            .apply(context, LinearLayout(context))
        agendaRow.measure(
            View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(56, View.MeasureSpec.EXACTLY),
        )
        agendaRow.layout(0, 0, 360, 56)
        val agendaDot = agendaRow.findViewById<ImageView>(R.id.widget_event_label_color)
        assertEquals(View.VISIBLE, agendaDot.visibility)
        assertDotColor(agendaDot, 0x00E74C3C)
        MonthCalendarWidget.eventRow(context, partial, day).reapply(context, agendaRow)
        assertDotColor(agendaDot, 0x80E74C3C.toInt())
        MonthCalendarWidget.eventRow(context, partial.copy(labelColorInt = 0xFFE74C3C.toInt()), day)
            .reapply(context, agendaRow)
        assertDotColor(agendaDot, 0xFFE74C3C.toInt())
    }

    @Test
    fun `pending custom event keeps a distinct outer calendar marker`() {
        val snapshot = checkNotNull(MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1)))
        val custom = MonthWidgetEntry(
            "pending-custom-color",
            "Pending custom color",
            day.atTime(6, 0).atZone(ZoneId.systemDefault()).toInstant().toString(),
            day.atTime(7, 0).atZone(ZoneId.systemDefault()).toInstant().toString(),
            false,
            "#368F6A",
            false,
            "",
            true,
            labelColor = "#E74C3C",
        )
        context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE)
            .edit(commit = true) {
                putString("snapshot_$widgetId", Gson().toJson(snapshot.copy(entries = snapshot.entries + custom)))
            }

        val model = model()
        val modelIndex = model.dayCells.indexOfFirst { it.date == day }
        fun marker(renderModel: MonthWidgetModel): IntArray {
            val root = render(480, "month-pending-custom-color", widgetModel = renderModel)
            val ring = root.findViewById<LinearLayout>(R.id.widget_month_grid)
                .getChildAt(modelIndex / 7)
                .findViewById<LinearLayout>(R.id.widget_week_row)
                .getChildAt(modelIndex % 7)
                .findViewById<ImageView>(R.id.widget_day_ring_1)
            val bitmap = createBitmap(ring.width, ring.height, Bitmap.Config.ARGB_8888)
            ring.draw(Canvas(bitmap))
            return IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
        }

        val confirmed = model.copy(
            dayCells = model.dayCells.map {
                if (it.date == day) it.copy(pendingDots = listOf(false) + it.pendingDots.drop(1)) else it
            },
        )
        val pending = model.copy(
            dayCells = model.dayCells.map {
                if (it.date == day) it.copy(pendingDots = listOf(true) + it.pendingDots.drop(1)) else it
            },
        )
        assertFalse(marker(confirmed).contentEquals(marker(pending)))
    }

    private fun renderedPixelAtCenter(view: View): Int {
        val bitmap = createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        return bitmap[bitmap.width / 2, bitmap.height / 2]
    }

    private fun assertDotColor(view: View, color: Int, viewAlpha: Int = 255) {
        val actual = createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(actual))
        // Use the untinted drawable as a coverage mask: a 2dp oval has no fully opaque pixel.
        val maskView = ImageView(context).apply {
            setImageResource(R.drawable.widget_dot)
            measure(
                View.MeasureSpec.makeMeasureSpec(view.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(view.height, View.MeasureSpec.EXACTLY),
            )
            layout(0, 0, view.width, view.height)
        }
        val mask = createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        maskView.draw(Canvas(mask))
        var hasCoverage = false
        for (y in 0 until view.height) for (x in 0 until view.width) {
            val coverage = android.graphics.Color.alpha(mask[x, y])
            hasCoverage = hasCoverage || coverage > 0
            val tintAlpha = ((color ushr 24) * viewAlpha + 127) / 255
            val expectedAlpha = (coverage * tintAlpha + 127) / 255
            val pixel = actual[x, y]
            val actualAlpha = android.graphics.Color.alpha(pixel)
            assertTrue("Dot alpha at ($x,$y)", kotlin.math.abs(actualAlpha - expectedAlpha) <= 1)
            if (expectedAlpha > 0) {
                listOf(16, 8, 0).forEach { shift ->
                    // Compare premultiplied channels to avoid amplification of rounding at soft edges.
                    val actualChannel = ((pixel ushr shift and 0xff) * actualAlpha + 127) / 255
                    val expectedChannel = ((color ushr shift and 0xff) * expectedAlpha + 127) / 255
                    assertTrue("Dot color at ($x,$y)", kotlin.math.abs(actualChannel - expectedChannel) <= 1)
                }
            } else {
                assertEquals("Transparent dot pixel at ($x,$y)", 0, pixel)
            }
        }
        assertTrue("Dot mask must have coverage", hasCoverage)
    }

    private fun assertRingColor(view: View, color: Int) {
        val bitmap = createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        // The 1dp oval stroke is antialiased, so even its strongest pixel need not be opaque.
        val reference = ImageView(context).apply {
            setImageResource(R.drawable.widget_dot_ring)
            setColorFilter(color)
            measure(
                View.MeasureSpec.makeMeasureSpec(view.width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(view.height, View.MeasureSpec.EXACTLY),
            )
            layout(0, 0, view.width, view.height)
        }
        val expected = createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        reference.draw(Canvas(expected))
        val expectedPixels = IntArray(expected.width * expected.height)
        expected.getPixels(expectedPixels, 0, expected.width, 0, 0, expected.width, expected.height)
        assertArrayEquals("The ring uses the expected tinted drawable", expectedPixels, pixels)
        val pixel = pixels.maxBy { android.graphics.Color.alpha(it) }
        assertTrue("Ring must be visible", android.graphics.Color.alpha(pixel) > 0)
        listOf(16, 8, 0).forEach { shift ->
            assertTrue("Ring color channel differs", kotlin.math.abs((pixel ushr shift and 0xff) - (color ushr shift and 0xff)) <= 3)
        }
    }

    private fun resourceIdForMarkerRing(position: Int): Int = when (position) {
        1 -> R.id.widget_day_ring_1
        2 -> R.id.widget_day_ring_2
        3 -> R.id.widget_day_ring_3
        else -> error("Unsupported marker position: $position")
    }

    private fun resourceIdForMarkerCenter(position: Int): Int = when (position) {
        1 -> R.id.widget_day_label_dot_1
        2 -> R.id.widget_day_label_dot_2
        3 -> R.id.widget_day_label_dot_3
        else -> error("Unsupported marker position: $position")
    }

    private fun render(height: Int, name: String, width: Int = 360, widgetModel: MonthWidgetModel = model()): View {
        val host = AppWidgetHostView(context)
        val views = MonthCalendarWidget.createViews(context, widgetId, widgetModel, height)
        val root = views.apply(context, host)
        host.addView(root)
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, width, height)
        val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        val output = File("build/reports/widget/$name.png")
        runBlocking(Dispatchers.IO) {
            val directory = requireNotNull(output.parentFile)
            assertTrue("Create widget screenshot directory", directory.isDirectory || directory.mkdirs())
            output.outputStream().use { stream ->
                assertTrue("Encode widget screenshot PNG", bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
            }
        }
        return root
    }

    @Test
    fun `compact widget has a complete event row without truncating the month grid`() {
        val root = render(320, "month-compact")
        val list = root.findViewById<ListView>(R.id.widget_month_events)
        assertTrue("The compact layout needs at least one full event row", list.height >= 56)
        assertEquals(model().dayCells.size / 7, root.findViewById<LinearLayout>(R.id.widget_month_grid).childCount)
        assertEquals(12, list.adapter.count)
        assertEquals(View.GONE, root.findViewById<View>(R.id.widget_month_sync).visibility)
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_month_sync_compact).visibility)
        assertTrue(list.getChildAt(0).height <= list.height)
    }

    @Test
    fun `320dp header preserves compact layout and exposes a stateful accessible task toggle`() {
        val hidden = render(320, "month-320-hidden", width = 320)
        val toggle = hidden.findViewById<ImageButton>(R.id.widget_month_tasks)
        assertEquals(R.drawable.widget_tasks_off, shadowOf(toggle.drawable).createdFromResId)
        assertEquals(context.getString(R.string.widget_tasks_hidden), toggle.contentDescription)
        val title = hidden.findViewById<TextView>(R.id.widget_month_title)
        assertTrue(title.width >= 100)
        assertTrue(toggle.width >= 48)
        assertTrue(toggle.height >= 48)
        assertTrue(toggle.isClickable)
        assertTrue(hidden.findViewById<ListView>(R.id.widget_month_events).height >= 56)
        assertHeaderSelection(hidden)
        MonthWidgetPrefs.toggleTasks(context, widgetId)
        val shownRoot = render(320, "month-320-shown", width = 320)
        val shown = shownRoot.findViewById<ImageButton>(R.id.widget_month_tasks)
        assertEquals(R.drawable.widget_tasks_on, shadowOf(shown.drawable).createdFromResId)
        assertEquals(context.getString(R.string.widget_tasks_shown), shown.contentDescription)
        assertHeaderSelection(shownRoot)
    }

    private fun assertHeaderSelection(root: View) {
        val model = model()
        val people = root.findViewById<TextView>(R.id.widget_month_people)
        assertEquals("Alex · Emma", people.text.toString())
        assertEquals(Gravity.START, people.gravity and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK)
        assertTrue(people.isClickable)
        val subtitle = root.findViewById<LinearLayout>(R.id.widget_month_subtitle)
        val compactSync = root.findViewById<TextView>(R.id.widget_month_sync_compact)
        assertEquals(2, subtitle.childCount)
        assertEquals(subtitle.paddingLeft, people.left)
        if (compactSync.isVisible) {
            assertEquals(compactSync.left, people.right)
            assertEquals(subtitle.width - subtitle.paddingRight, compactSync.right)
        } else {
            assertEquals(subtitle.width - subtitle.paddingRight, people.right)
        }
        val count = root.findViewById<TextView>(R.id.widget_month_selected_count).text.toString()
        val selected = model.selectedEvents.size
        val selectedLabel = context.resources.getQuantityString(R.plurals.widget_day_entry_count, selected, selected)
        assertEquals(if (selected > 0) selectedLabel else "", count)
        assertTrue(root.findViewById<View>(R.id.widget_month_selected_header).contentDescription.toString().contains(selectedLabel))
    }

    @Test
    fun `month week count matrix light 360`() = monthWeekCounts(360)

    @Test
    fun `month week count matrix light 480`() = monthWeekCounts(480)

    @Test
    @Config(qualifiers = "night-mdpi")
    fun `month week count matrix dark 360`() = monthWeekCounts(360)

    @Test
    @Config(qualifiers = "night-mdpi")
    fun `month week count matrix dark 480`() = monthWeekCounts(480)

    @Test
    @Config(sdk = [28])
    fun `legacy month grid shrinks with its week count`() = monthWeekCounts(360)

    private fun monthWeekCounts(width: Int) {
        val baseContext = context
        val snapshot = checkNotNull(model().snapshot)
        val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val months = listOf(
            LocalDate.of(2021, 2, 1) to 4,
            LocalDate.of(2024, 2, 1) to 5,
            LocalDate.of(2026, 10, 1) to 5,
            LocalDate.of(2026, 8, 1) to 6,
        )
        for (scale in listOf(1f, 1.3f)) {
            context = baseContext.createConfigurationContext(Configuration(baseContext.resources.configuration).apply { fontScale = scale })
            val heights = mutableMapOf<Int, Int>()
            for ((month, weeks) in months) {
                val offset = ChronoUnit.MONTHS.between(LocalDate.now().withDayOfMonth(1), month).toInt()
                MonthWidgetPrefs.setSelection(context, widgetId, offset, month.plusDays(16).toEpochDay())
                val dateShift = ChronoUnit.DAYS.between(day, month.plusDays(16))
                val entries = snapshot.entries.map { entry ->
                    entry.copy(
                        start = Instant.parse(entry.start).atZone(ZoneId.of(snapshot.zone)).plusDays(dateShift).toInstant().toString(),
                        end = Instant.parse(entry.end).atZone(ZoneId.of(snapshot.zone)).plusDays(dateShift).toInstant().toString(),
                    )
                }
                context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE)
                    .edit(commit = true) {
                        putString("snapshot_$widgetId", Gson().toJson(snapshot.copy(month = month.toString(), entries = entries)))
                    }
                val cells = model().dayCells
                assertEquals(weeks * 7, cells.size)
                assertEquals(month.minusDays((month.dayOfWeek.value - 1).toLong()), cells.first().date)
                assertEquals(cells.first().date.plusDays((weeks * 7 - 1).toLong()), cells.last().date)
                assertEquals(month.lengthOfMonth(), cells.count { it.isCurrentMonth })
                assertEquals(1, cells.count { it.isSelected })
                val root = render(680, "month-weeks-$month-$width-night$night-font$scale-sdk${android.os.Build.VERSION.SDK_INT}", width)
                val grid = root.findViewById<LinearLayout>(R.id.widget_month_grid)
                assertEquals(weeks, grid.childCount)
                heights[weeks] = grid.height
                assertHeaderSelection(root)
                assertTrue(root.findViewById<ListView>(R.id.widget_month_events).height >= 4 * 56)
                val rowHeights = (0 until weeks).map { grid.getChildAt(it).height }
                assertTrue(rowHeights.max() - rowHeights.min() <= 1)
            }
            assertTrue(heights.getValue(4) < heights.getValue(5))
            assertTrue(heights.getValue(5) < heights.getValue(6))
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                // Five old maximum-height rows were 5 * (44dp + 1dp divider).
                assertEquals(225f, heights.getValue(6).toFloat(), 5f)
            }
        }
    }

    @Test
    fun `day cells render dots as tinted images that fit inside their week row`() {
        val minimumTextSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            11f,
            context.resources.displayMetrics,
        )
        for ((height, name) in listOf(320 to "month-cells-320", 480 to "month-cells-480", 680 to "month-cells-680")) {
            val root = render(height, name)
            val grid = root.findViewById<LinearLayout>(R.id.widget_month_grid)
            var visibleDots = 0
            var visibleMore = 0
            for (weekIndex in 0 until grid.childCount) {
                val week = grid.getChildAt(weekIndex)
                val dateRow = week.findViewById<LinearLayout>(R.id.widget_week_row)
                for (dayIndex in 0 until dateRow.childCount) {
                    val cell = dateRow.getChildAt(dayIndex)
                    val content = cell.findViewById<LinearLayout>(R.id.widget_day_root)
                    val number = cell.findViewById<TextView>(R.id.widget_day_number)
                    val dots = cell.findViewById<View>(R.id.widget_day_dots)
                    assertTrue("$name week $weekIndex day $dayIndex overflows its row",
                        content.getChildAt(0).top >= 0 && dots.bottom <= content.height && number.bottom <= content.height)
                    assertTrue(number.textSize >= minimumTextSize - 0.5f)
                    listOf(R.id.widget_day_dot_1, R.id.widget_day_dot_2, R.id.widget_day_dot_3).forEach { id ->
                        val dot = cell.findViewById<ImageView>(id)
                        if (dot.isVisible) {
                            visibleDots++
                            assertNotNull(dot.colorFilter)
                            assertTrue(dot.width >= 5 && dot.height >= 5)
                        }
                    }
                    val more = cell.findViewById<TextView>(R.id.widget_day_more)
                    if (more.isVisible) {
                        visibleMore++
                        assertTrue(more.text.startsWith("+"))
                        assertTrue(more.textSize >= minimumTextSize - 0.5f)
                    }
                }
            }
            assertTrue("$name shows no dots", visibleDots >= 3)
            assertTrue("$name hides the overflow count", visibleMore >= 1)
        }
    }

    @Test
    fun `holiday corner stays visible in compact crowded cells at large text`() =
        holidayCornerRendering()

    @Test
    @Config(qualifiers = "night-mdpi")
    fun `holiday corner stays visible in dark compact crowded cells`() =
        holidayCornerRendering()

    private fun holidayCornerRendering() {
        val holiday = WidgetDayEvent(
            id = "holiday-$day",
            title = "Karfreitag",
            timeLabel = context.getString(R.string.widget_public_holiday),
            colorInt = context.getColor(R.color.widget_holiday),
            busy = false,
            people = "",
            pending = false,
            isHoliday = true,
        )
        val baseContext = context
        for (fontScale in listOf(1f, 1.3f)) {
            context = baseContext.createConfigurationContext(
                Configuration(baseContext.resources.configuration).apply {
                    this.fontScale = fontScale
                },
            )
            val current = model()
            val holidayModel = current.copy(
                dayCells = current.dayCells.map {
                    if (it.date == day) it.copy(holidayNames = listOf(holiday.title)) else it
                },
                selectedEvents = listOf(holiday) + current.selectedEvents,
            )
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
            for ((height, width) in listOf(320 to 250, 480 to 360, 480 to 480)) {
                val root = render(
                    height,
                    "month-holiday-$height-${width}dp-${if (night) "night" else "day"}-font$fontScale",
                    width,
                    holidayModel,
                )
                val modelIndex = holidayModel.dayCells.indexOfFirst { it.date == day }
                val cell = root.findViewById<LinearLayout>(R.id.widget_month_grid)
                    .getChildAt(modelIndex / 7)
                    .findViewById<LinearLayout>(R.id.widget_week_row)
                    .getChildAt(modelIndex % 7)
                val corner = cell.findViewById<ImageView>(R.id.widget_day_holiday)
                val number = cell.findViewById<TextView>(R.id.widget_day_number)
                val overflow = cell.findViewById<TextView>(R.id.widget_day_more)
                assertEquals(View.VISIBLE, corner.visibility)
                assertEquals(View.VISIBLE, overflow.visibility)
                assertEquals(6, corner.width)
                assertEquals(6, corner.height)
                assertTrue(corner.left >= 0 && corner.top >= 0)
                assertTrue(corner.right <= cell.width && corner.bottom <= cell.height)
                assertTrue(corner.left >= number.right || corner.bottom <= number.top)
                assertTrue(corner.bottom <= overflow.top || corner.top >= overflow.bottom ||
                    corner.right <= overflow.left || corner.left >= overflow.right)
                assertTrue(cell.contentDescription.toString().contains(holiday.title))
                val list = root.findViewById<ListView>(R.id.widget_month_events)
                assertTrue(
                    list.adapter
                        .getView(0, null, list)
                        .findViewById<TextView>(R.id.widget_event_title)
                        .text
                        .toString()
                        .contains(holiday.title),
                )
            }
        }
    }

    @Test
    fun `toggle filters both dots and day list without losing snapshot date or filters`() {
        val configured = model().snapshot!!.copy(selectedCalendars = listOf("shared-calendar"),
            calendarNames = listOf("Shared"))
        MonthWidgetPrefs.setPeople(context, widgetId, setOf("self", "child"), setOf("shared-calendar"))
        context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE)
            .edit(commit = true) { putString("snapshot_$widgetId", Gson().toJson(configured)) }
        val before = model()
        val snapshot = before.snapshot
        val version = MonthWidgetPrefs.getSelectionVersion(context, widgetId)
        assertEquals(12, before.selectedEvents.size)
        assertTrue(before.dayCells.single { it.date == day.plusDays(1) }.dotColors.isEmpty())

        MonthWidgetPrefs.toggleTasks(context, widgetId)
        val shown = model()
        assertEquals(13, shown.selectedEvents.size)
        assertEquals("task-1", shown.selectedEvents.single { it.isTask }.id)
        assertEquals(context.getString(R.string.widget_task_label), shown.selectedEvents.single { it.isTask }.timeLabel)
        assertEquals(1, shown.dayCells.single { it.date == day.plusDays(1) }.dotColors.size)
        assertEquals(snapshot, shown.snapshot)
        assertEquals(day, shown.selectedDate)
        assertEquals(before.currentMonth, shown.currentMonth)
        assertEquals(setOf("self", "child"), MonthWidgetPrefs.getPeople(context, widgetId))
        assertEquals(setOf("shared-calendar"), MonthWidgetPrefs.getCalendars(context, widgetId))
        assertTrue(MonthWidgetPrefs.getSelectionVersion(context, widgetId) > version)

        MonthWidgetPrefs.toggleTasks(context, widgetId)
        assertEquals(before, model())
        assertEquals(snapshot, MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1)))
    }

    @Test
    fun `task event and busy clicks use distinct safe deep links`() {
        MonthWidgetPrefs.toggleTasks(context, widgetId)
        val task = model().selectedEvents.single { it.isTask }
        assertEquals("timeleaf://task/task-1", task.deepLink(day).toString())
        val event = model().selectedEvents.first { !it.isTask }
        val eventLink = event.deepLink(day)
        assertEquals("event", eventLink.host)
        assertEquals(event.id, eventLink.pathSegments.single())
        assertEquals("true", eventLink.getQueryParameter("details"))
        assertEquals(day.toString(), eventLink.getQueryParameter("widgetDate"))
        assertEquals(event.occurrenceStart.toString(), eventLink.getQueryParameter("occurrenceStart"))
        assertEquals("timeleaf://calendar?date=$day", event.copy(busy = true).deepLink(day).toString())
        assertEquals("task%2Fid", task.copy(id = "task/id").deepLink(day).encodedPath!!.removePrefix("/"))
    }

    @Test
    fun `holiday click opens its calendar day`() {
        val holiday = WidgetDayEvent(
            id = "holiday-$day",
            title = "Karfreitag",
            timeLabel = "Public holiday",
            colorInt = 0xFFA15C00.toInt(),
            busy = false,
            people = "",
            pending = false,
            isHoliday = true,
        )

        assertEquals(
            "timeleaf://calendar?date=$day&openDay=true&monthView=true",
            holiday.deepLink(day).toString(),
        )
    }

    @Test
    fun `holiday day selection updates the widget without opening the app`() {
        val manager = AppWidgetManager.getInstance(context)
        shadowOf(manager).addBoundWidget(widgetId, AppWidgetProviderInfo().apply {
            provider = ComponentName(context, MonthCalendarWidget::class.java)
        })
        mockkObject(MonthCalendarWidget.Companion)
        coEvery { MonthCalendarWidget.refreshSingle(any(), any(), any()) } returns Unit
        MonthWidgetPrefs.setSelection(context, widgetId, 0, day.minusDays(1).toEpochDay())
        val selection = daySelectionIntent(context, widgetId, day.toEpochDay())
        assertEquals(MonthCalendarWidget.ACTION_SELECT_DATE, selection.action)
        assertEquals(day.toEpochDay(), selection.getLongExtra(MonthCalendarWidget.EXTRA_SELECTED_EPOCH_DAY, -1))
        assertFalse(selection.hasExtra("open_day_details"))

        MonthCalendarWidget().onReceive(
            context,
            Intent(MonthCalendarWidget.ACTION_SELECT_DATE).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                putExtra(MonthCalendarWidget.EXTRA_SELECTED_EPOCH_DAY, day.toEpochDay())
            },
        )

        assertEquals(day.toEpochDay(), MonthWidgetPrefs.getSelectedEpochDay(context, widgetId))
        assertNull(shadowOf(context as Application).nextStartedActivity)

        MonthWidgetPrefs.setSelection(context, widgetId, 0, day.minusDays(1).toEpochDay())
        MonthCalendarWidget().onReceive(
            context,
            Intent(MonthCalendarWidget.ACTION_SELECT_DATE).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                putExtra(MonthCalendarWidget.EXTRA_SELECTED_EPOCH_DAY, day.toEpochDay())
                putExtra("open_day_details", true)
            },
        )
        assertEquals(day.toEpochDay(), MonthWidgetPrefs.getSelectedEpochDay(context, widgetId))
        assertNull(shadowOf(context as Application).nextStartedActivity)

        val adjacentMonth = day.withDayOfMonth(1).plusMonths(1)
        MonthCalendarWidget().onReceive(
            context,
            Intent(MonthCalendarWidget.ACTION_SELECT_DATE).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                putExtra(MonthCalendarWidget.EXTRA_SELECTED_EPOCH_DAY, adjacentMonth.toEpochDay())
            },
        )
        assertEquals(1, MonthWidgetPrefs.getMonthOffset(context, widgetId))
        assertEquals(adjacentMonth.toEpochDay(), MonthWidgetPrefs.getSelectedEpochDay(context, widgetId))
        assertNull(shadowOf(context as Application).nextStartedActivity)
    }

    @Test
    fun `toggle broadcast accepts only this provider and twice preserves snapshot without fetching`() {
        val manager = AppWidgetManager.getInstance(context)
        shadowOf(manager).addBoundWidget(widgetId, AppWidgetProviderInfo().apply {
            provider = ComponentName(context, MonthCalendarWidget::class.java)
        })
        shadowOf(manager).addBoundWidget(widgetId + 1, AppWidgetProviderInfo().apply {
            provider = ComponentName(context, AgendaWidgetReceiver::class.java)
        })
        mockkObject(MonthCalendarWidget.Companion)
        coEvery { MonthCalendarWidget.refreshSingle(any(), any(), any()) } returns Unit
        val provider = MonthCalendarWidget()
        fun toggle(id: Int) = provider.onReceive(context, Intent(MonthCalendarWidget.ACTION_TOGGLE_TASKS)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        val snapshot = model().snapshot
        val version = MonthWidgetPrefs.getSelectionVersion(context, widgetId)
        toggle(AppWidgetManager.INVALID_APPWIDGET_ID)
        toggle(widgetId + 1)
        toggle(widgetId + 2)
        assertFalse(MonthWidgetPrefs.getShowTasks(context, widgetId + 1))
        assertFalse(MonthWidgetPrefs.getShowTasks(context, widgetId + 2))
        assertEquals(version, MonthWidgetPrefs.getSelectionVersion(context, widgetId))
        toggle(widgetId)
        assertTrue(MonthWidgetPrefs.getShowTasks(context, widgetId))
        toggle(widgetId)
        assertFalse(MonthWidgetPrefs.getShowTasks(context, widgetId))
        assertTrue(MonthWidgetPrefs.getSelectionVersion(context, widgetId) >= version + 2)
        assertEquals(snapshot, model().snapshot)
        assertEquals(day, model().selectedDate)
        assertEquals(setOf("self", "child"), MonthWidgetPrefs.getPeople(context, widgetId))
        coVerify(timeout = 3_000, exactly = 2) { MonthCalendarWidget.refreshSingle(context, widgetId, false) }
        coVerify(exactly = 0) { MonthCalendarWidget.refreshSingle(any(), any(), true) }
    }

    @Test
    fun `older event only snapshots stay usable with tasks shown or hidden`() {
        val projection = context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE)
        val json = Gson().toJsonTree(model().snapshot).asJsonObject
        json.remove("selectedCalendars")
        json.remove("calendarNames")
        val events = com.google.gson.JsonArray()
        json.getAsJsonArray("entries").filter { !it.asJsonObject.get("task").asBoolean }.forEach {
            it.asJsonObject.remove("task")
            events.add(it)
        }
        json.add("entries", events)
        projection.edit(commit = true) { putString("snapshot_$widgetId", json.toString()) }
        assertEquals(12, model().selectedEvents.size)
        MonthWidgetPrefs.toggleTasks(context, widgetId)
        assertEquals(12, model().selectedEvents.size)
        assertFalse(model().selectedEvents.any { it.isTask })
        MonthWidgetPrefs.toggleTasks(context, widgetId)
        assertNotNull(model().snapshot)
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
    fun `legacy list is invalidated by task toggle and refreshed with the new visibility`() {
        val service = org.robolectric.Robolectric.buildService(MonthWidgetListService::class.java).create().get()
        fun factory(): android.widget.RemoteViewsService.RemoteViewsFactory = service.onGetViewFactory(Intent()
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            .putExtra("selected_date", day.toString())
            .putExtra("selection_version", MonthWidgetPrefs.getSelectionVersion(context, widgetId)))
        val hidden = factory()
        hidden.onDataSetChanged()
        assertEquals(12, hidden.count)
        MonthWidgetPrefs.toggleTasks(context, widgetId)
        assertEquals(0, hidden.count)
        assertNull(hidden.getViewAt(0))
        val shown = factory()
        shown.onDataSetChanged()
        assertEquals(13, shown.count)
        // Inflating the provider on API 28 also guards against unsupported RemoteViews controls.
        val root = MonthCalendarWidget.createViews(context, widgetId, model(), 320)
            .apply(context, AppWidgetHostView(context))
        assertEquals(R.drawable.widget_tasks_on,
            shadowOf(root.findViewById<ImageButton>(R.id.widget_month_tasks).drawable).createdFromResId)
        MonthWidgetPrefs.toggleTasks(context, widgetId)
        assertEquals(0, shown.count)
        val hiddenAgain = factory()
        hiddenAgain.onDataSetChanged()
        assertEquals(12, hiddenAgain.count)
    }

    @Test
    fun `session clear resets visibility and removes snapshots for registered widgets`() {
        shadowOf(AppWidgetManager.getInstance(context)).addBoundWidget(widgetId, AppWidgetProviderInfo().apply {
            provider = ComponentName(context, MonthCalendarWidget::class.java)
        })
        MonthWidgetPrefs.toggleTasks(context, widgetId)
        val version = MonthWidgetPrefs.getSelectionVersion(context, widgetId)
        MonthCalendarWidget.clearSession(context)
        assertFalse(MonthWidgetPrefs.getShowTasks(context, widgetId))
        assertNull(MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1)))
        assertNull(MonthWidgetPrefs.getPeople(context, widgetId))
        assertTrue(MonthWidgetPrefs.getSelectionVersion(context, widgetId) > version)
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
        coEvery { api.getTasks() } returns ApiResponse(emptyList(), null)
        return api
    }

    @Test
    fun `normal sync caches authorized tasks even when hidden and toggle reveals them without querying`() = runBlocking {
        val api = api()
        coEvery { api.getPeopleEvents(any(), any(), any(), any()) } returns ApiResponse(emptyList(), null)
        val task = Gson().fromJson("""{"id":"authorized-task","calendar_id":"calendar","created_by":"account",
            "assigned_to":"child","title":"Homework","due_date":"$day","status":"in_progress",
            "priority":"medium","version":1}""", com.timeleaf.data.network.TaskDto::class.java)
        coEvery { api.getTasks() } returns ApiResponse(listOf(task), null)
        assertTrue(MonthWidgetStore.sync(context, widgetId))
        assertTrue(modelInCoroutine().selectedEvents.isEmpty())
        val snapshot = modelInCoroutine().snapshot!!
        assertTrue(snapshot.entries.single().task)
        MonthWidgetPrefs.toggleTasks(context, widgetId)
        assertEquals("authorized-task", modelInCoroutine().selectedEvents.single().id)
        MonthWidgetPrefs.toggleTasks(context, widgetId)
        assertTrue(modelInCoroutine().selectedEvents.isEmpty())
        assertEquals(snapshot, modelInCoroutine().snapshot)
        coVerify(exactly = 1) { api.getTasks() }
    }

    @Test
    fun `two toggles while syncing invalidate the old generation but preserve its usable snapshot`() = runBlocking {
        val api = api()
        val snapshot = modelInCoroutine().snapshot
        val version = MonthWidgetPrefs.getSelectionVersion(context, widgetId)
        coEvery { api.getPeopleEvents(any(), any(), any(), any()) } returns ApiResponse(emptyList(), null)
        coEvery { api.getTasks() } coAnswers {
            MonthWidgetPrefs.toggleTasks(context, widgetId)
            MonthWidgetPrefs.toggleTasks(context, widgetId)
            ApiResponse(emptyList(), null)
        }
        assertFalse(MonthWidgetStore.sync(context, widgetId))
        assertFalse(MonthWidgetPrefs.getShowTasks(context, widgetId))
        assertTrue(MonthWidgetPrefs.getSelectionVersion(context, widgetId) >= version + 2)
        assertEquals(snapshot, modelInCoroutine().snapshot)
        assertEquals(day, modelInCoroutine().selectedDate)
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
    fun `tasks checkbox filters both day dots and the selected day list`() = contentModes(360)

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
        for (fontScale in listOf(1f, 1.3f)) {
            context = context.createConfigurationContext(Configuration(context.resources.configuration).apply {
                this.fontScale = fontScale
            })
            listOf(MonthWidgetContent.EVENTS, MonthWidgetContent.BOTH).forEach { content ->
                MonthWidgetPrefs.setPeople(context, widgetId, setOf("self", "child"), content = content)
                context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE)
                    .edit(commit = true) { putString("snapshot_$widgetId", Gson().toJson(snapshot)) }
                val model = model()
                assertEquals(12, model.selectedEvents.count { !it.isTask })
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
                    assertEquals(context.getString(R.string.widget_task_label), taskRow.findViewById<TextView>(R.id.widget_event_time).text.toString())
                    assertTrue(taskRow.findViewById<TextView>(R.id.widget_event_title).text.startsWith("\u2611 "))
                }
            }
        }
        every { SessionStore.hasSession(any()) } returns false
        assertTrue(model().selectedEvents.isEmpty())
    }

    @Test
    fun `enabling tasks in configuration keeps event requests and selected people`() = runBlocking {
        val api = api()
        coEvery { api.getPeopleEvents(any(), any(), any(), any()) } returns ApiResponse(emptyList(), null)
        MonthWidgetPrefs.setPeople(context, widgetId, setOf("self"), content = MonthWidgetContent.BOTH)
        assertTrue(MonthWidgetStore.sync(context, widgetId))
        assertEquals("account", MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1))!!.people.single().userId)
        assertTrue(MonthWidgetPrefs.getShowTasks(context, widgetId))
        coVerify(exactly = 1) { api.getPeopleEvents("self", any(), any(), "any") }
    }

    @Test
    fun `month change keeps configured people visible without showing previous month entries`() {
        val nextMonth = day.withDayOfMonth(1).plusMonths(1)
        MonthWidgetPrefs.setSelection(context, widgetId, 1, nextMonth.toEpochDay())
        // A new month can start on a public holiday (for example January 1).
        val emptyDay = model().dayCells.first { it.isCurrentMonth && it.holidayNames.isEmpty() }.date
        MonthWidgetPrefs.setSelection(context, widgetId, 1, emptyDay.toEpochDay())

        val model = model()
        assertNull(model.snapshot)
        assertTrue(model.selectedEvents.isEmpty())

        val root = MonthCalendarWidget.createViews(context, widgetId, model, 320)
            .apply(context, AppWidgetHostView(context))
        assertEquals("Alex · Emma", root.findViewById<TextView>(R.id.widget_month_people).text.toString())
        assertEquals(View.GONE, root.findViewById<ListView>(R.id.widget_month_events).visibility)
        assertEquals(context.getString(R.string.widget_month_no_events),
            root.findViewById<TextView>(R.id.widget_month_empty).text.toString())
        assertEquals(View.GONE, root.findViewById<View>(R.id.widget_month_sync_compact).visibility)

        val version = MonthWidgetPrefs.getSelectionVersion(context, widgetId)
        MonthWidgetPrefs.setSyncStatus(context, widgetId, version, MonthWidgetSyncStatus.RETRYING)
        val retryingRoot = MonthCalendarWidget.createViews(context, widgetId, model, 320)
            .apply(context, AppWidgetHostView(context))
        assertEquals(context.getString(R.string.widget_month_no_events),
            retryingRoot.findViewById<TextView>(R.id.widget_month_empty).text.toString())
        assertEquals(context.getString(R.string.widget_sync_retrying),
            retryingRoot.findViewById<TextView>(R.id.widget_month_sync_compact).text.toString())
        assertEquals("Alex · Emma", retryingRoot.findViewById<TextView>(R.id.widget_month_people).text.toString())

        MonthWidgetPrefs.setSyncStatus(context, widgetId, version, MonthWidgetSyncStatus.FAILED)
        val failedRoot = MonthCalendarWidget.createViews(context, widgetId, model, 320)
            .apply(context, AppWidgetHostView(context))
        assertEquals(context.getString(R.string.widget_month_no_events),
            failedRoot.findViewById<TextView>(R.id.widget_month_empty).text.toString())
        assertEquals(context.getString(R.string.widget_sync_failed),
            failedRoot.findViewById<TextView>(R.id.widget_month_sync_compact).text.toString())
        assertEquals(View.VISIBLE, failedRoot.findViewById<View>(R.id.widget_month_sync_compact).visibility)
        assertEquals("Alex · Emma", failedRoot.findViewById<TextView>(R.id.widget_month_people).text.toString())
        assertEquals(View.GONE, failedRoot.findViewById<ListView>(R.id.widget_month_events).visibility)

        val cachedSnapshot = checkNotNull(MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1)))
            .copy(month = nextMonth.toString(), entries = emptyList())
        context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE)
            .edit(commit = true) { putString("snapshot_$widgetId", Gson().toJson(cachedSnapshot)) }
        val cachedModel = model()
        assertNotNull(cachedModel.snapshot)
        MonthWidgetPrefs.setSyncStatus(context, widgetId, version, MonthWidgetSyncStatus.FAILED)
        val cachedFailedRoot = MonthCalendarWidget.createViews(context, widgetId, cachedModel, 320)
            .apply(context, AppWidgetHostView(context))
        assertEquals(context.getString(R.string.widget_month_no_events),
            cachedFailedRoot.findViewById<TextView>(R.id.widget_month_empty).text.toString())
    }

    @Test
    fun `changing date does not show offline before repeated connection failures`() {
        mockkStatic("com.timeleaf.ui.widgets.MonthWidgetConnectivityKt")
        try {
            every { hasValidatedInternet(any<ConnectivityManager>()) } returns false
            MonthWidgetPrefs.setSelection(context, widgetId, 0, day.plusDays(1).toEpochDay())
            val root = MonthCalendarWidget.createViews(context, widgetId, model(), 320)
                .apply(context, AppWidgetHostView(context))

            assertFalse(root.findViewById<TextView>(R.id.widget_month_sync_compact).text.toString()
                .contains(context.getString(R.string.widget_sync_offline), ignoreCase = true))
        } finally {
            unmockkStatic("com.timeleaf.ui.widgets.MonthWidgetConnectivityKt")
        }
    }

    @Test
    fun `reconnection fetches even when the last snapshot is still fresh`() = runBlocking {
        val manager = mockk<AppWidgetManager>(relaxed = true)
        val provider = ComponentName(context, MonthCalendarWidget::class.java)
        val version = MonthWidgetPrefs.getSelectionVersion(context, widgetId)
        val owner = MonthWidgetStore.owner(context)
        repeat(3) { MonthWidgetStore.recordConnectionFailure(context, widgetId, version, owner) }
        mockkStatic(AppWidgetManager::class)
        mockkObject(MonthWidgetSyncWorker.Companion)
        try {
            every { AppWidgetManager.getInstance(context) } returns manager
            every { manager.getAppWidgetInfo(widgetId) } returns AppWidgetProviderInfo().apply { this.provider = provider }
            every { manager.getAppWidgetOptions(widgetId) } returns Bundle()
            every { MonthWidgetSyncWorker.enqueue(context, widgetId) } returns Unit

            MonthCalendarWidget.refreshSingle(context, widgetId, fetch = true)

            verify(exactly = 1) { MonthWidgetSyncWorker.enqueue(context, widgetId) }
        } finally {
            unmockkObject(MonthWidgetSyncWorker.Companion)
            unmockkStatic(AppWidgetManager::class)
        }
    }

    @Test
    fun `offline month without matching data has a neutral empty state and offline label`() {
        val nextMonth = day.withDayOfMonth(1).plusMonths(1)
        MonthWidgetPrefs.setSelection(context, widgetId, 1, nextMonth.toEpochDay())
        val offlineModel = model().copy(isOffline = true)

        val root = MonthCalendarWidget.createViews(context, widgetId, offlineModel, 320)
            .apply(context, AppWidgetHostView(context))

        assertEquals(context.getString(R.string.widget_month_no_events),
            root.findViewById<TextView>(R.id.widget_month_empty).text.toString())
        assertEquals(context.getString(R.string.widget_sync_offline),
            root.findViewById<TextView>(R.id.widget_month_sync_compact).text.toString())
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_month_sync_compact).visibility)
    }

    @Test
    fun `offline marker remains visible with the last known stand in compact widgets`() {
        val version = MonthWidgetPrefs.getSelectionVersion(context, widgetId)
        MonthWidgetPrefs.setSyncStatus(context, widgetId, version, MonthWidgetSyncStatus.RETRYING)
        val offlineModel = model().copy(isOffline = true)

        val root = MonthCalendarWidget.createViews(context, widgetId, offlineModel, 320)
            .apply(context, AppWidgetHostView(context))

        val timestamp = checkNotNull(offlineModel.lastSyncedAt)
        val formattedTime = android.text.format.DateFormat.getDateFormat(context).format(timestamp) + " " +
            android.text.format.DateFormat.getTimeFormat(context).format(timestamp)
        assertEquals(context.getString(R.string.widget_sync_time_offline, formattedTime),
            root.findViewById<TextView>(R.id.widget_month_sync_compact).text.toString())
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_month_sync_compact).visibility)
    }

    @Test
    fun `offline data without a reliable stand shows offline separately from the empty day`() {
        val version = MonthWidgetPrefs.getSelectionVersion(context, widgetId)
        MonthWidgetPrefs.setSyncStatus(context, widgetId, version, MonthWidgetSyncStatus.RETRYING)
        val offlineModel = model().copy(selectedEvents = emptyList(), isOffline = true, lastSyncedAt = null)

        val root = MonthCalendarWidget.createViews(context, widgetId, offlineModel, 320)
            .apply(context, AppWidgetHostView(context))

        assertEquals(context.getString(R.string.widget_month_no_events),
            root.findViewById<TextView>(R.id.widget_month_empty).text.toString())
        assertEquals(context.getString(R.string.widget_sync_offline),
            root.findViewById<TextView>(R.id.widget_month_sync_compact).text.toString())
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_month_sync_compact).visibility)
    }

    @Test
    fun `compact widget shows the last sync time even without a sync status`() {
        val current = model()
        val root = MonthCalendarWidget.createViews(context, widgetId, current, 320)
            .apply(context, AppWidgetHostView(context))

        assertNotNull(current.lastSyncedAt)
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_month_sync_compact).visibility)
    }

    @Test
    fun `compact offline status remains readable in light mode`() = checkCompactOfflineStatus()

    @Test
    @Config(qualifiers = "night-mdpi")
    fun `compact offline status remains readable in dark mode`() = checkCompactOfflineStatus()

    private fun checkCompactOfflineStatus() {
        val baseContext = context
        val night = baseContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        for (scale in listOf(1f, 1.3f)) {
            context = baseContext.createConfigurationContext(Configuration(baseContext.resources.configuration).apply {
                fontScale = scale
            })
            for (width in listOf(360, 480)) {
                val root = render(320, "month-offline-$width-night$night-font$scale", width, model().copy(isOffline = true))
                val status = root.findViewById<TextView>(R.id.widget_month_sync_compact)
                val people = root.findViewById<TextView>(R.id.widget_month_people)
                assertEquals(View.VISIBLE, status.visibility)
                assertEquals("Offline status must not be truncated", 0, status.layout.getEllipsisCount(0))
                assertTrue("Offline status must fit vertically", status.layout.height <= status.height)
                assertTrue("People and status must not overlap", people.right <= status.left)
            }
        }
    }

    @Test
    fun `loading keeps the current month data and timestamp without a loading label`() {
        val version = MonthWidgetPrefs.getSelectionVersion(context, widgetId)
        MonthWidgetPrefs.setSyncStatus(context, widgetId, version, MonthWidgetSyncStatus.LOADING)
        val current = model()
        val root = MonthCalendarWidget.createViews(context, widgetId, current, 320)
            .apply(context, AppWidgetHostView(context))
        val timestamp = checkNotNull(current.lastSyncedAt)
        val formattedTime = android.text.format.DateFormat.getDateFormat(context).format(timestamp) + " " +
            android.text.format.DateFormat.getTimeFormat(context).format(timestamp)

        assertEquals(View.VISIBLE, root.findViewById<ListView>(R.id.widget_month_events).visibility)
        assertEquals(context.getString(R.string.widget_sync_time, formattedTime),
            root.findViewById<TextView>(R.id.widget_month_sync_compact).text.toString())
    }

    @Test
    fun `connected sync errors are shown alongside the last known stand`() {
        val version = MonthWidgetPrefs.getSelectionVersion(context, widgetId)
        MonthWidgetPrefs.setSyncStatus(context, widgetId, version, MonthWidgetSyncStatus.FAILED)
        val current = model()
        val root = MonthCalendarWidget.createViews(context, widgetId, current, 320)
            .apply(context, AppWidgetHostView(context))
        val timestamp = checkNotNull(current.lastSyncedAt)
        val formattedTime = android.text.format.DateFormat.getDateFormat(context).format(timestamp) + " " +
            android.text.format.DateFormat.getTimeFormat(context).format(timestamp)

        assertEquals(context.getString(R.string.widget_sync_time_status, formattedTime,
            context.getString(R.string.widget_sync_failed)),
            root.findViewById<TextView>(R.id.widget_month_sync_compact).text.toString())
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_month_sync_compact).visibility)
    }

    @Test
    fun `empty state matches the selected content mode`() {
        val snapshot = checkNotNull(MonthWidgetStore.read(context, widgetId, day.withDayOfMonth(1))).copy(entries = emptyList())
        listOf(MonthWidgetContent.EVENTS, MonthWidgetContent.BOTH).forEach { content ->
            MonthWidgetPrefs.setPeople(context, widgetId, setOf("self", "child"), content = content)
            context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE)
                .edit(commit = true) { putString("snapshot_$widgetId", Gson().toJson(snapshot)) }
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