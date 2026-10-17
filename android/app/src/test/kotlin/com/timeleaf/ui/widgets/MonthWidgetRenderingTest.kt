package com.timeleaf.ui.widgets

import android.app.Application
import android.appwidget.AppWidgetHostView
import android.content.Context
import android.content.Intent
import android.appwidget.AppWidgetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.google.gson.Gson
import com.timeleaf.R
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.network.PersonDto
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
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
            listOf(MonthWidgetPerson("self", "Alex"), MonthWidgetPerson("child", "Emma")), entries, System.currentTimeMillis())
        context.getSharedPreferences("month_widget_projection", Context.MODE_PRIVATE).edit()
            .putString("snapshot_$widgetId", Gson().toJson(snapshot)).commit()
    }

    @After
    fun tearDown() {
        unmockkObject(SessionStore)
        unmockkStatic("com.timeleaf.ui.widgets.WidgetEntryPointKt")
    }

    private fun model(): MonthWidgetModel = runBlocking { MonthWidgetDataSource.getModel(context, widgetId) }

    private fun render(height: Int, name: String): View {
        val host = AppWidgetHostView(context)
        val views = MonthCalendarWidget.createViews(context, widgetId, model(), height)
        val root = views.apply(context, host)
        host.addView(root)
        root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 360, height)
        val bitmap = Bitmap.createBitmap(360, height, Bitmap.Config.ARGB_8888)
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
}