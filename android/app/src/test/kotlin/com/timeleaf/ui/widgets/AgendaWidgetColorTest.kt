package com.timeleaf.ui.widgets

import android.app.Application
import android.content.Context
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class AgendaWidgetColorTest {
    @Test
    fun `agenda color provider preserves opaque and alpha colors`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        assertEquals(0xFFE74C3C.toInt(), agendaEventColorProvider("#E74C3C").getColor(context).toArgb())
        assertEquals(0x80FF0000.toInt(), agendaEventColorProvider("#FF000080").getColor(context).toArgb())
    }

    @Test
    @Config(qualifiers = "night")
    fun `agenda color provider preserves opaque and alpha colors at night`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        assertEquals(0xFFE74C3C.toInt(), agendaEventColorProvider("#E74C3C").getColor(context).toArgb())
        assertEquals(0x80FF0000.toInt(), agendaEventColorProvider("#FF000080").getColor(context).toArgb())
    }
}