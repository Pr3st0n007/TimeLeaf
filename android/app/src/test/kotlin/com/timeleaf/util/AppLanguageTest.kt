package com.timeleaf.util

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.timeleaf.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32, 33], application = Application::class, qualifiers = "en-rUS")
class AppLanguageTest {
    private lateinit var context: Context
    private lateinit var originalLocale: Locale

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        originalLocale = Locale.getDefault()
        AppLanguage.set(context, AppLanguage.SYSTEM)
    }

    @After
    fun tearDown() {
        AppLanguage.set(context, AppLanguage.SYSTEM)
        Locale.setDefault(originalLocale)
    }

    @Test
    fun `switching languages resolves packaged translations without a download`() {
        for ((tag, title) in listOf("de" to "Keine Dateien angehängt.", "es" to "Sin archivos adjuntos.", "en" to "No files attached.")) {
            AppLanguage.set(context, tag)
            val wrapped = AppLanguage.wrap(context)
            assertEquals(tag, wrapped.resources.configuration.locales[0].language)
            assertEquals(title, wrapped.getString(R.string.event_files_empty))
        }
    }

    @Test
    fun `German partial save message formats all details`() {
        AppLanguage.set(context, "de")
        val message = AppLanguage.wrap(context).getString(
            R.string.settings_partial_save, 2, 3, "Kalender", "Offline"
        )
        assertEquals(
            "Einstellungen gespeichert (2/3). Der Rest ist noch nicht gespeichert – tippe auf Speichern, um es erneut zu versuchen. „Kalender“ ist fehlgeschlagen: Offline",
            message
        )
    }
}
