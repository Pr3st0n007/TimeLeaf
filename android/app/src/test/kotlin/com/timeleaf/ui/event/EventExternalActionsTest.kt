package com.timeleaf.ui.event

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.timeleaf.BuildConfig
import com.timeleaf.data.attachments.EventAttachmentRepository
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.SessionStoreTestRule
import com.timeleaf.data.network.EventAttachmentDto
import com.timeleaf.data.network.TimeLeafApi
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class EventExternalActionsTest {
    @get:Rule
    val sessionStore = SessionStoreTestRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val api = mockk<TimeLeafApi>(relaxed = true)
    private val server = "https://attachments.example/"

    @Before
    fun setUp() {
        SessionStore.clear(context)
        SessionStore.setServerBaseUrl(context, server)
        SessionStore.saveSession(context, "token", "User", "user@example.test", "user-1")
    }

    @After
    fun tearDown() {
        SessionStore.clear(context)
        SessionStore.setServerBaseUrl(context, BuildConfig.API_BASE_URL)
    }

    @Test
    fun `ordinary open download remains transient and does not create an offline copy`() = runBlocking {
        coEvery { api.downloadEventAttachment("event-1", "file-1") } returns Response.success(
            byteArrayOf(1, 2, 3).toResponseBody("application/pdf".toMediaType()),
        )

        val transient = downloadEventFile(context, api, attachment())

        assertNotNull(transient.file)
        assertNull(EventAttachmentRepository(context, api).savedCopy("event-1", "file-1"))
    }

    @Test
    fun `open and share resolve an existing offline copy without contacting the server`() = runBlocking {
        val bytes = byteArrayOf(1, 2, 3)
        coEvery { api.downloadEventAttachment("event-1", "file-1") } returns Response.success(
            bytes.toResponseBody("application/pdf".toMediaType()),
        )
        val repository = EventAttachmentRepository(context, api)
        val saved = repository.saveOffline(attachment())

        val resolved = eventFileForAction(context, api, repository, attachment())

        assertEquals(saved.file, resolved.file)
        assertEquals("application/pdf", resolved.mimeType)
        io.mockk.coVerify(exactly = 1) { api.downloadEventAttachment("event-1", "file-1") }
    }

    private fun attachment() = EventAttachmentDto(
        id = "file-1",
        eventId = "event-1",
        uploadedBy = "user-1",
        originalName = "agenda.pdf",
        mimeType = "application/pdf",
        sizeBytes = 3,
        checksumSha256 = null,
        createdAt = "2026-11-16T00:00:00Z",
    )
}
