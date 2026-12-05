package com.timeleaf.ui.event

import androidx.lifecycle.SavedStateHandle
import com.timeleaf.data.attachments.EventAttachmentRepository
import com.timeleaf.data.attachments.SavedEventAttachment
import com.timeleaf.data.network.EventAttachmentDto
import com.timeleaf.data.db.dao.EventDao
import com.timeleaf.data.db.entity.EventEntity
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.EventDto
import com.timeleaf.data.network.EventReactionAggregateDto
import com.timeleaf.data.network.CalendarMemberDto
import com.timeleaf.data.network.MembersResponse
import com.timeleaf.data.network.UserDto
import com.timeleaf.data.repository.CommentsRepository
import com.timeleaf.data.repository.ReactionsRepository
import com.timeleaf.data.sync.MutationQueue
import com.timeleaf.domain.model.EventComment
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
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
    private val attachmentRepository = mockk<EventAttachmentRepository>(relaxed = true)
    private val commentsRepository = mockk<CommentsRepository>()
    private val reactionsRepository = mockk<ReactionsRepository>()
    private val mutationQueue = mockk<MutationQueue>(relaxed = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
        every { commentsRepository.observe(any()) } returns MutableStateFlow(CommentsRepository.State())
        every { reactionsRepository.observe(any()) } returns MutableStateFlow(ReactionsRepository.State())
        every { commentsRepository.clearError(any()) } returns Unit
        coEvery { attachmentRepository.savedCopies(any()) } returns emptyList()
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

    @Test
    fun `private notes load only from a fresh full event and save through the note API`() = runTest {
        val (viewModel, _) = noteFixture()
        runCurrent()
        assertEquals("Personal reminder", viewModel.privateNote.value?.note)
        assertEquals("viewer", viewModel.privateNote.value?.ownerId)

        assertFalse(viewModel.savePrivateNote("x".repeat(4001)))
        runCurrent()
        coVerify(exactly = 0) { api.setEventNote(any(), any()) }
        val note = "x".repeat(4000)
        assertTrue(viewModel.savePrivateNote(note))
        runCurrent()
        coVerify(exactly = 1) { api.setEventNote("event", mapOf("private_note" to note)) }
        assertEquals(note, viewModel.privateNote.value?.note)
        assertFalse(viewModel.privateNote.value!!.saving)
    }

    @Test
    fun `comment reaction optimistically updates without entering a loading presentation`() = runTest {
        val (viewModel, _) = noteFixture()
        runCurrent()
        coEvery { api.getCommentReactions("event", "comment") } returns ApiResponse(emptyList(), null)
        viewModel.loadCommentReactions("comment")
        runCurrent()
        val pending = CompletableDeferred<ApiResponse<List<EventReactionAggregateDto>>>()
        coEvery { api.addCommentReaction("event", "comment", any()) } coAnswers { pending.await() }

        viewModel.toggleCommentReaction("comment", "👍")
        runCurrent()

        val optimistic = viewModel.commentReactions.value.getValue("comment")
        assertFalse(optimistic.loading)
        assertTrue(optimistic.pending)
        assertNull(optimistic.error)
        assertEquals(1, optimistic.aggregates.single().count)
        assertTrue(optimistic.aggregates.single().reactedByMe)

        pending.complete(ApiResponse(listOf(EventReactionAggregateDto("👍", 1, true, listOf("viewer"))), null))
        runCurrent()
        assertEquals(1, viewModel.commentReactions.value.getValue("comment").aggregates.single().count)
    }

    @Test
    fun `comment author names come from calendar members and the current profile`() = runTest {
        val (viewModel, _) = noteFixture()
        coEvery { api.getCalendarMembers("calendar") } returns ApiResponse(
            MembersResponse(
                mockk(relaxed = true),
                listOf(
                    CalendarMemberDto(
                        id = "member",
                        calendarId = "calendar",
                        userId = "comment-author",
                        role = "member",
                        invitedAt = instant.toString(),
                        acceptedAt = instant.toString(),
                        displayName = "Mina Lee",
                        email = null,
                        avatarUrl = "/api/v1/users/comment-author/avatar?v=member",
                    ),
                ),
            ),
            null,
        )
        runCurrent()

        assertEquals("Viewer", viewModel.currentUserDisplayName.value)
        assertEquals(mapOf("comment-author" to "Mina Lee"), viewModel.commentAuthorNames.value)
        assertEquals(
            mapOf("comment-author" to "/api/v1/users/comment-author/avatar?v=member"),
            viewModel.commentAuthorAvatarUrls.value,
        )
        assertEquals("/api/v1/users/viewer/avatar?v=own", viewModel.currentUserAvatarUrl.value)
    }

    @Test
    fun `comment composer stays locked with its draft until delayed send succeeds`() = runTest {
        val (viewModel, _) = noteFixture()
        runCurrent()
        val pending = CompletableDeferred<Result<EventComment>>()
        coEvery { commentsRepository.create("event", "viewer", "Send me") } coAnswers { pending.await() }

        viewModel.updateCommentDraft("Send me")
        viewModel.send(viewModel.commentComposer.value.draft)
        runCurrent()

        assertEquals("Send me", viewModel.commentComposer.value.draft)
        assertTrue(viewModel.commentComposer.value.sending)
        assertEquals(0, viewModel.commentComposer.value.successfulSends)
        viewModel.updateCommentDraft("Changed while sending")
        assertEquals("Send me", viewModel.commentComposer.value.draft)

        pending.complete(Result.success(comment("server-comment", "Send me")))
        runCurrent()

        assertEquals("", viewModel.commentComposer.value.draft)
        assertFalse(viewModel.commentComposer.value.sending)
        assertFalse(viewModel.commentComposer.value.error)
        assertEquals(1, viewModel.commentComposer.value.successfulSends)
    }

    @Test
    fun `failed comment keeps draft and can be retried`() = runTest {
        val (viewModel, _) = noteFixture()
        runCurrent()
        coEvery { commentsRepository.create("event", "viewer", "Retry me") } returnsMany listOf(
            Result.failure(IllegalStateException("offline")),
            Result.success(comment("server-comment", "Retry me")),
        )

        viewModel.updateCommentDraft("Retry me")
        viewModel.send("Retry me")
        runCurrent()

        assertEquals("Retry me", viewModel.commentComposer.value.draft)
        assertFalse(viewModel.commentComposer.value.sending)
        assertTrue(viewModel.commentComposer.value.error)
        assertEquals(0, viewModel.commentComposer.value.successfulSends)
        coVerify(exactly = 1) { commentsRepository.clearError("event") }

        viewModel.send(viewModel.commentComposer.value.draft)
        runCurrent()

        assertEquals("", viewModel.commentComposer.value.draft)
        assertFalse(viewModel.commentComposer.value.error)
        assertEquals(1, viewModel.commentComposer.value.successfulSends)
        coVerify(exactly = 2) { commentsRepository.create("event", "viewer", "Retry me") }
    }

    @Test
    fun `offline refresh clears notes instead of falling back to Room`() = runTest {
        val (viewModel, _) = noteFixture()
        runCurrent()
        coEvery { api.getEvent("event") } throws java.io.IOException()
        viewModel.reload()
        assertEquals("Personal reminder", viewModel.privateNote.value?.note)
        runCurrent()
        assertNull(viewModel.privateNote.value)
        assertTrue(viewModel.offline.value)
        viewModel.savePrivateNote("must not save")
        runCurrent()
        coVerify(exactly = 0) { api.setEventNote(any(), any()) }
    }

    @Test
    fun `restricted and deleted Room updates invalidate notes and in flight saves`() = runTest {
        val (viewModel, local) = noteFixture()
        runCurrent()
        val pending = CompletableDeferred<ApiResponse<Map<String, String>>>()
        coEvery { api.setEventNote(any(), any()) } coAnswers { pending.await() }
        viewModel.savePrivateNote("Changed")
        runCurrent()
        local.value = local.value!!.copy(visibility = "busy")
        runCurrent()
        assertNull(viewModel.privateNote.value)
        pending.complete(ApiResponse(mapOf("private_note" to "Changed"), null))
        runCurrent()
        assertNull(viewModel.privateNote.value)
    }

    @Test
    fun `none busy and title responses never expose even a supplied private note`() = runTest {
        for (visibility in listOf("none", "busy", "title")) {
            val (viewModel, _) = noteFixture(visibility)
            runCurrent()
            assertNull(viewModel.privateNote.value)
        }
    }

    @Test
    fun `saving rechecks the viewer and current full visibility`() = runTest {
        val (viewModel, _) = noteFixture()
        runCurrent()
        val otherUser = mockk<UserDto>()
        every { otherUser.id } returns "other-viewer"
        coEvery { api.getMe() } returns ApiResponse(otherUser, null)
        viewModel.savePrivateNote("Not for this user")
        runCurrent()
        assertNull(viewModel.privateNote.value)
        coVerify(exactly = 0) { api.setEventNote(any(), any()) }
    }

    @Test
    fun `save errors keep the draft retryable while forbidden access clears it`() = runTest {
        val (viewModel, _) = noteFixture()
        runCurrent()
        coEvery { api.setEventNote(any(), any()) } throws java.io.IOException()
        viewModel.savePrivateNote("Retry offline")
        runCurrent()
        assertEquals("Personal reminder", viewModel.privateNote.value!!.note)
        assertTrue(viewModel.privateNote.value!!.error)
        assertFalse(viewModel.privateNote.value!!.saving)

        coEvery { api.setEventNote(any(), any()) } throws IllegalStateException()
        viewModel.savePrivateNote("Retry")
        runCurrent()
        assertTrue(viewModel.privateNote.value!!.error)
        assertFalse(viewModel.privateNote.value!!.saving)

        coEvery { api.setEventNote(any(), any()) } returns ApiResponse(emptyMap(), null)
        viewModel.savePrivateNote("Retry")
        runCurrent()
        assertEquals("Retry", viewModel.privateNote.value!!.note)
        assertFalse(viewModel.privateNote.value!!.error)
        assertFalse(viewModel.privateNote.value!!.saving)

        val forbidden = mockk<HttpException>()
        every { forbidden.code() } returns 403
        coEvery { api.setEventNote(any(), any()) } throws forbidden
        viewModel.savePrivateNote("Retry")
        runCurrent()
        assertNull(viewModel.privateNote.value)
    }

    @Test
    fun `offline attachment list uses saved metadata without reconciling server access`() = runTest {
        val saved = SavedEventAttachment(
            attachment("saved"),
            java.io.File("saved.pdf"),
        )
        val (viewModel, _) = noteFixture()
        coEvery { api.getEventAttachments("event") } throws java.io.IOException()
        coEvery { attachmentRepository.savedCopies("event") } returns listOf(saved)

        runCurrent()

        assertEquals(listOf(saved.attachment), viewModel.attachments.value)
        assertEquals(setOf("saved"), viewModel.savedAttachmentIds.value)
        coVerify(exactly = 0) { attachmentRepository.reconcile(any(), any()) }
        coVerify(exactly = 0) { attachmentRepository.removeEventCopies(any()) }
    }

    @Test
    fun `only a successful attachment list reconciles saved copies`() = runTest {
        val (viewModel, _) = noteFixture()
        coEvery { api.getEventAttachments("event") } returns ApiResponse(emptyList(), null)

        runCurrent()

        assertTrue(viewModel.attachments.value.isEmpty())
        coVerify(exactly = 1) { attachmentRepository.reconcile("event", emptyList()) }
    }

    @Test
    fun `confirmed attachment access loss removes saved copies`() = runTest {
        val (viewModel, _) = noteFixture()
        coEvery { api.getEventAttachments("event") } returns ApiResponse(
            null,
            com.timeleaf.data.network.ApiError("FORBIDDEN", "Access denied", null),
        )

        runCurrent()

        assertTrue(viewModel.attachments.value.isEmpty())
        coVerify(exactly = 1) { attachmentRepository.removeEventCopies("event") }
        coVerify(exactly = 0) { attachmentRepository.reconcile(any(), any()) }
    }

    @Test
    fun `successful event refresh removes copies when attachment visibility is downgraded`() = runTest {
        val (viewModel, _) = noteFixture(visibility = "title")

        runCurrent()

        assertEquals("title", viewModel.event.value?.visibility)
        coVerify(exactly = 1) { attachmentRepository.removeEventCopies("event") }
    }

    @Test
    fun `offline save failures are surfaced and do not mark the attachment available`() = runTest {
        val (viewModel, _) = noteFixture()
        val item = attachment("file")
        coEvery { attachmentRepository.saveOffline(item) } throws java.io.IOException("disk full")
        runCurrent()

        viewModel.saveAttachmentOffline(item)
        runCurrent()

        assertTrue(viewModel.attachmentActionError.value)
        assertFalse("file" in viewModel.savedAttachmentIds.value)
        coVerify(exactly = 1) { attachmentRepository.saveOffline(item) }
    }

    private fun noteFixture(visibility: String = "full"): Pair<EventDetailViewModel, MutableStateFlow<EventEntity?>> {
        val cached = event("event", instant, false)
        val local = MutableStateFlow<EventEntity?>(cached)
        every { eventDao.observeEvent("event") } returns local
        coEvery { eventDao.getEventById("event") } answers { local.value }
        coEvery { eventDao.upsert(any()) } coAnswers { local.value = firstArg() }
        val user = mockk<UserDto>()
        every { user.id } returns "viewer"
        every { user.displayName } returns "Viewer"
        every { user.avatarUrl } returns "/api/v1/users/viewer/avatar?v=own"
        coEvery { api.getMe() } returns ApiResponse(user, null)
        coEvery { api.getEvent("event") } returns ApiResponse(EventDto(
            id = "event", calendarId = "calendar", createdBy = "organizer", title = "Synthetic event",
            description = null, startAt = instant.toString(), endAt = instant.plusSeconds(3600).toString(),
            allDay = false, location = null, url = null, labelColor = null, recurrenceRule = null,
            recurrenceUntil = null, reminderOffsets = emptyList(), status = "confirmed", version = 1,
            createdAt = instant.toString(), updatedAt = instant.toString(), visibility = visibility,
            privateNote = "Personal reminder",
        ), null)
        coEvery { api.getPeople() } returns ApiResponse(emptyList(), null)
        coEvery { api.getEventAttendees("event") } returns ApiResponse(emptyList(), null)
        coEvery { api.getEventAttachments("event") } returns ApiResponse(emptyList(), null)
        coEvery { api.getCalendarMembers(any()) } returns ApiResponse(null, null)
        coEvery { api.setEventNote(any(), any()) } returns ApiResponse(emptyMap(), null)
        coEvery { commentsRepository.loadInitial(any()) } returns Unit
        coEvery { reactionsRepository.loadInitial(any()) } returns Unit
        return viewModel("event") to local
    }

    private fun viewModel(id: String) = EventDetailViewModel(
        savedStateHandle = SavedStateHandle(mapOf("eventId" to id)),
        commentsRepository = commentsRepository,
        reactionsRepository = reactionsRepository,
        eventDao = eventDao,
        api = api,
        mutationQueue = mutationQueue,
        attachmentRepository = attachmentRepository,
    )

    private fun attachment(id: String) = EventAttachmentDto(
        id = id,
        eventId = "event",
        uploadedBy = "viewer",
        originalName = "$id.pdf",
        mimeType = "application/pdf",
        sizeBytes = 10,
        checksumSha256 = null,
        createdAt = instant.toString(),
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

    private fun comment(id: String, body: String) = EventComment(
        id = id,
        eventId = "event",
        authorId = "viewer",
        body = body,
        createdAt = instant,
        updatedAt = instant,
    )

    private companion object {
        val instant: Instant = Instant.parse("2026-01-01T10:00:00Z")
    }
}
