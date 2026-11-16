package com.timeleaf.ui.event

import androidx.lifecycle.SavedStateHandle
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.repository.CommentsRepository
import com.timeleaf.data.repository.ReactionsRepository
import com.timeleaf.data.sync.MutationQueue
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException

@OptIn(ExperimentalCoroutinesApi::class)
class EventDetailViewModelTest {
    private val eventDao = mockk<EventDao>(relaxed = true)
    private val api = mockk<TimeLeafApi>(relaxed = true)
    private val commentsRepository = mockk<CommentsRepository>()
    private val reactionsRepository = mockk<ReactionsRepository>()
    private val mutationQueue = mockk<MutationQueue>(relaxed = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
        every { commentsRepository.observe(any()) } returns MutableStateFlow(CommentsRepository.State())
        every { reactionsRepository.observe(any()) } returns MutableStateFlow(ReactionsRepository.State())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `opening an unsynced local draft does not ask the server or delete it`() = runTest {
        val draft = event(id = "draft", syncedAt = null, isDirty = true).copy(permissionBlocked = true)
        coEvery { eventDao.getEventById("draft") } returns draft
        every { eventDao.observeEvent("draft") } returns flowOf(draft)

        val viewModel = viewModel("draft")
        runCurrent()

        assertEquals("draft", viewModel.event.value?.id)
        assertTrue(viewModel.permissionBlocked.value)
        assertFalse(viewModel.eventLoading.value)
        coVerify(exactly = 0) { api.getEvent("draft") }
        coVerify(exactly = 0) { eventDao.delete("draft") }
    }

    @Test
    fun `not found still removes a synchronized cached event`() = runTest {
        val cached = event(id = "server-event", syncedAt = instant, isDirty = false)
        val notFound = mockk<HttpException>()
        every { notFound.code() } returns 404
        coEvery { eventDao.getEventById("server-event") } returns cached
        every { eventDao.observeEvent("server-event") } returns emptyFlow()
        coEvery { api.getEvent("server-event") } throws notFound

        val viewModel = viewModel("server-event")
        runCurrent()

        assertNull(viewModel.event.value)
        coVerify(exactly = 1) { eventDao.delete("server-event") }
    }

    private fun viewModel(id: String) = EventDetailViewModel(
        savedStateHandle = SavedStateHandle(mapOf("eventId" to id)),
        commentsRepository = commentsRepository,
        reactionsRepository = reactionsRepository,
        eventDao = eventDao,
        api = api,
        mutationQueue = mutationQueue,
    )

    private fun event(id: String, syncedAt: Instant?, isDirty: Boolean) = EventEntity(
        id = id,
        calendarId = "calendar",
        createdBy = "",
        title = "Offline draft",
        description = null,
        startAt = instant,
        endAt = instant.plusSeconds(3600),
        allDay = false,
        location = null,
        recurrenceRule = null,
        status = "confirmed",
        version = 1,
        syncedAt = syncedAt,
        isDirty = isDirty,
        createdAt = instant,
        updatedAt = instant,
        canEdit = true,
    )

    private companion object {
        val instant: Instant = Instant.parse("2026-01-01T10:00:00Z")
    }
}
