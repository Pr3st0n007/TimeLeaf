package com.timeleaf.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.SessionStoreTestRule
import com.timeleaf.data.db.dao.NotificationDao
import com.timeleaf.data.db.entity.NotificationEntity
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.NotificationDto
import com.timeleaf.data.network.NotificationPageDto
import com.timeleaf.data.network.PushDeviceDto
import com.timeleaf.data.network.PushDeviceUpsertRequest
import com.timeleaf.data.network.SyncChanges
import com.timeleaf.data.network.UnreadCountDto
import com.timeleaf.notifications.NotificationType
import com.timeleaf.notifications.SystemNotifier
import com.timeleaf.notifications.notificationText
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import java.time.Instant
import com.google.gson.JsonParser
import com.timeleaf.data.network.ApiError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
class NotificationRepositoryTest {
    @get:Rule
    val sessionStore = SessionStoreTestRule()

    private lateinit var dao: FakeNotificationDao
    private lateinit var api: FakeApi
    private lateinit var repo: NotificationRepository
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        SessionStore.clear(context)
        SessionStore.saveSession(context, "token", "User", "", "u1")
        dao = FakeNotificationDao()
        api = FakeApi()
        repo = NotificationRepository(dao, api, context, SystemNotifier(context))
    }

    @Test
    fun `sync upserts notifications from api`() = runTest {
        api.notificationsResponse = ApiResponse(
            data = listOf(
                dto(id = "n1", type = "invite", title = "Invite"),
                dto(id = "n2", type = "reminder", title = "Reminder"),
            ),
            error = null,
        )

        val count = repo.sync()

        assertEquals(2, count)
        assertEquals(2, dao.storage.size)
    }

    @Test
    fun `markRead marks dirty and calls api`() = runTest {
        dao.storage["n1"] = entity("n1", readAt = null)

        repo.markRead("n1")

        assertNotNull(dao.storage["n1"]?.readAt)
        // After successful api call, dirty is cleared
        assertEquals(false, dao.storage["n1"]?.isDirty)
        assertEquals(listOf("n1"), api.markReadCalls)
    }

    @Test
    fun `reading an entry removes its system notification`() = runTest {
        dao.storage["n1"] = entity("n1", readAt = null)
        dao.storage["n2"] = entity("n2", readAt = null)
        showInTray("n1")
        showInTray("n2")

        repo.markRead("n1")

        assertEquals(listOf("inbox:n2"), trayTags())
    }

    @Test
    fun `an entry read on another device is removed from the tray on sync`() = runTest {
        dao.storage["n1"] = entity("n1", readAt = null)
        showInTray("n1")
        api.notificationsResponse = ApiResponse(
            data = listOf(dto(id = "n1", type = "invite", title = null).copy(readAt = "2026-05-01T11:00:00Z")),
            error = null,
        )

        repo.sync()

        assertTrue(trayTags().isEmpty())
    }

    @Test
    fun `opening an item from a local reminder reads its unread inbox reminders`() = runTest {
        dao.storage["r1"] = entity("r1", readAt = null).copy(type = "reminder", targetType = "task", targetId = "t1")
        dao.storage["r2"] = entity("r2", readAt = null).copy(type = "reminder", targetType = "task", targetId = "t2")

        repo.markTargetRemindersRead("task", "t1")

        assertNotNull(dao.storage["r1"]?.readAt)
        assertNull(dao.storage["r2"]?.readAt)
        assertEquals(listOf("r1"), api.markReadCalls)
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun showInTray(id: String) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        manager.notify("inbox:$id", 1, android.app.Notification())
    }

    private fun trayTags(): List<String?> {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        return manager.activeNotifications.map { it.tag }
    }

    @Test
    fun `markRead keeps dirty flag when api fails`() = runTest {
        dao.storage["n1"] = entity("n1", readAt = null)
        api.failMarkRead = true

        repo.markRead("n1")

        assertNotNull(dao.storage["n1"]?.readAt)
        assertEquals(true, dao.storage["n1"]?.isDirty)
        assertEquals(false, repo.flushPendingReads())
        api.failMarkRead = false
        assertEquals(true, repo.flushPendingReads())
        assertEquals(false, dao.storage["n1"]?.isDirty)
    }

    @Test
    fun `markAllRead updates every unread entry and calls api`() = runTest {
        dao.storage["n1"] = entity("n1", readAt = null)
        dao.storage["n2"] = entity("n2", readAt = null)
        dao.storage["n3"] = entity("n3", readAt = 123L)

        repo.markAllRead()

        assertNotNull(dao.storage["n1"]?.readAt)
        assertNotNull(dao.storage["n2"]?.readAt)
        assertEquals(123L, dao.storage["n3"]?.readAt)
        assertEquals(1, api.markAllReadCalls)
    }

    @Test
    fun `flushPendingReads retries dirty notifications`() = runTest {
        dao.storage["n1"] = entity("n1", readAt = 1L, dirty = true)
        dao.storage["n2"] = entity("n2", readAt = null, dirty = false)

        repo.flushPendingReads()

        assertEquals(listOf("n1"), api.markReadCalls)
        assertEquals(false, dao.storage["n1"]?.isDirty)
    }

    @Test
    fun `unread count flows from dao`() = runTest {
        dao.storage["n1"] = entity("n1", readAt = null)
        dao.storage["n2"] = entity("n2", readAt = null)
        dao.storage["n3"] = entity("n3", readAt = 99L)
        dao.refreshFlows()

        val value = repo.observeUnreadCount().firstValueBlocking()
        assertEquals(2, value)
    }

    @Test
    fun `dto without payload uses localized notification text without storing a default title`() = runTest {
        api.notificationsResponse = ApiResponse(
            data = listOf(dto(id = "n1", type = "update", title = null).copy(payload = null)),
            error = null,
        )
        repo.sync()
        assertEquals("", dao.storage["n1"]?.title)
        assertEquals("", dao.storage["n1"]?.body)
        assertNull(dao.storage["n1"]?.readAt)
        val text = notificationText(context, repo.observeAll().first().single(), nowMs = 0L)
        assertEquals(context.getString(NotificationType.EVENT_UPDATE.labelRes), text.title)
        assertEquals(context.getString(NotificationType.EVENT_UPDATE.summaryRes), text.text)
    }

    @Test
    fun `sync redacts cached event notifications when access is revoked`() = runTest {
        dao.storage["private"] = entity("private", readAt = 123L, dirty = true).copy(
            eventId = "private-event",
            title = "Private title",
            body = "Private body",
            payloadJson = """{"title":"Private title","body":"Private body"}""",
        )
        dao.storage["group"] = entity("group", readAt = null)
        api.failMarkRead = true
        api.notificationsResponse = ApiResponse(
            listOf(
                dto("private", "update", null).copy(referenceId = "private-event", targetUnavailable = true),
            ),
            null,
        )
        repo.sync()
        val redacted = dao.storage["private"]!!
        assertEquals("", redacted.title)
        assertEquals("", redacted.body)
        assertEquals(123L, redacted.readAt)
        assertTrue(redacted.isDirty)
        assertTrue(JsonParser.parseString(redacted.payloadJson).asJsonObject.get("_target_unavailable").asBoolean)
        assertTrue(!redacted.payloadJson.contains("Private"))
        assertTrue(repo.observeAll().first().single { it.id == "private" }.targetUnavailable)
        assertNotNull(dao.storage["group"])
    }

    @Test
    fun `notifications and read writes are isolated to the active account`() = runTest {
        dao.storage["old-account"] = entity("old-account", null).copy(ownerUserId = "u1")
        dao.storage["active-account"] = entity("active-account", null).copy(ownerUserId = "u2")
        dao.refreshFlows()
        SessionStore.saveSession(context, "token-2", "User 2", "", "u2")

        assertEquals(listOf("active-account"), repo.observeAll().first().map { it.id })
        assertEquals(false, repo.markRead("old-account"))
        assertNull(dao.storage["old-account"]?.readAt)
        assertTrue(api.markReadCalls.isEmpty())
    }

    @Test
    fun `markRead succeeds for an already synced entry but not a missing or pending entry`() = runTest {
        dao.storage["synced"] = entity("synced", readAt = 123L)
        dao.storage["pending"] = entity("pending", readAt = 123L, dirty = true)

        assertTrue(repo.markRead("synced"))
        assertEquals(false, repo.markRead("missing"))
        assertEquals(false, repo.markRead("pending"))
        assertTrue(api.markReadCalls.isEmpty())
    }

    // ---- helpers ----------------------------------------------------------
    @Test
    fun `calendar reminder state survives structured JSON cache roundtrip`() = runTest {
        val title = "Birthday \"Alex\"\nTomorrow"
        api.notificationsResponse = ApiResponse(listOf(dto("n1", "reminder", title).copy(payload = mapOf(
            "title" to title, "calendar_reminder" to true, "confirmed_at" to null,
            "next_reminder_at" to "2026-10-18T09:00:00Z", "occurrence_start" to "2026-10-19T00:00:00Z",
        ))), null)
        repo.sync()
        val notification = repo.observeAll().first().single()
        assertTrue(notification.calendarReminder)
        assertNull(notification.confirmedAt)
        assertEquals(Instant.parse("2026-10-18T09:00:00Z").toEpochMilli(), notification.nextReminderAt)
        assertEquals(title, notification.title)
        assertEquals(title, JsonParser.parseString(dao.storage["n1"]!!.payloadJson).asJsonObject.get("title").asString)
    }

    @Test
    fun `invitation outcome survives cache and drives a consistent domain state`() = runTest {
        api.notificationsResponse = ApiResponse(listOf(
            dto("n1", "calendar_invite", "Invite").copy(
                referenceType = "calendar",
                referenceId = "calendar-1",
                payload = mapOf("member_id" to "member-1"),
                targetUnavailable = true,
                invitationOutcome = "declined",
            ),
            dto("n2", "calendar_invite", "Invite").copy(
                referenceType = "calendar",
                referenceId = "calendar-1",
                payload = mapOf("member_id" to "member-1"),
                targetUnavailable = true,
                invitationOutcome = "declined",
            ),
        ), null)

        repo.sync()

        val notifications = repo.observeAll().first()
        assertTrue(notifications.all { it.invitationOutcome == "declined" })
        assertTrue(notifications.all { it.targetUnavailable })
    }

    @Test
    fun `confirm and snooze only update cache after server success`() = runTest {
        api.notificationsResponse = ApiResponse(listOf(dto("n1", "reminder", "Birthday").copy(payload = mapOf(
            "calendar_reminder" to true, "confirmed_at" to "2026-10-17T09:00:00Z",
        ))), null)
        repo.confirm("n1")
        assertEquals(listOf("n1"), api.confirmCalls)
        assertNotNull(repo.observeAll().first().single().confirmedAt)
        val until = Instant.parse("2026-10-18T09:00:00Z")
        repo.snooze("n1", until)
        assertEquals(mapOf("until" to until.toString()), api.snoozeBody)
    }

    @Test
    fun `failed confirmation preserves local reminder and reports failure`() = runTest {
        dao.storage["n1"] = entity("n1", null).copy(payloadJson = "{\"calendar_reminder\":true}")
        dao.refreshFlows()
        api.failConfirm = true
        val result = runCatching { repo.confirm("n1") }
        assertTrue(result.isFailure)
        assertNull(repo.observeAll().first().single().confirmedAt)
        assertNull(dao.storage["n1"]?.readAt)
    }

    private fun dto(id: String, type: String, title: String?) = NotificationDto(
        id = id,
        userId = "u1",
        referenceType = "event",
        referenceId = "e1",
        type = type,
        channel = "push",
        payload = if (title != null) mapOf("title" to title, "body" to "body") else emptyMap(),
        triggerAt = "2026-05-01T10:00:00Z",
        sentAt = null,
        readAt = null,
        createdAt = "2026-05-01T10:00:00Z",
        updatedAt = "2026-05-01T10:00:00Z",
    )

    private fun entity(id: String, readAt: Long?, dirty: Boolean = false) = NotificationEntity(
        id = id,
        type = "invite",
        title = "t",
        body = "b",
        payloadJson = "{}",
        readAt = readAt,
        createdAt = 1L,
        eventId = null,
        calendarId = null,
        isDirty = dirty,
        ownerUserId = "u1",
    )
}

private fun <T> Flow<T>.firstValueBlocking(): T = runBlocking { first() }

// The fake retains API parameters even when a test does not inspect them.
@Suppress("unused", "RedundantSuppression")
private class FakeApi : com.timeleaf.data.network.TimeLeafApiStub() {
    var notificationsResponse: ApiResponse<List<NotificationDto>> = ApiResponse(emptyList(), null)
    val markReadCalls = mutableListOf<String>()
    var markAllReadCalls = 0
    var failMarkRead = false
    var failConfirm = false
    val confirmCalls = mutableListOf<String>()
    var snoozeBody: Map<String, String>? = null

    override suspend fun confirmReminder(id: String): ApiResponse<Map<String, Boolean>> {
        if (failConfirm) return ApiResponse(null, ApiError("FORBIDDEN", "Denied", null))
        confirmCalls += id
        return ApiResponse(mapOf("success" to true), null)
    }

    override suspend fun snoozeReminder(id: String, body: Map<String, String>): ApiResponse<Map<String, Boolean>> {
        snoozeBody = body
        return ApiResponse(mapOf("success" to true), null)
    }

    override suspend fun register(request: com.timeleaf.data.network.RegisterRequest) = error("not used")
    override suspend fun login(request: com.timeleaf.data.network.LoginRequest) = error("not used")
    override suspend fun refresh(request: com.timeleaf.data.network.RefreshRequest) = error("not used")
    override suspend fun logout(request: com.timeleaf.data.network.LogoutRequest) = error("not used")
    override suspend fun getMe() = error("not used")
    override suspend fun getUsersMe() = error("not used")
    override suspend fun updateMe(changes: Map<String, @JvmSuppressWildcards Any?>) = error("not used")
    override suspend fun updateMe(changes: com.timeleaf.data.network.UpdateUserRequest) = error("not used")
    override suspend fun getCalendars() = error("not used")
    override suspend fun createCalendar(calendar: Map<String, @JvmSuppressWildcards Any?>) = error("not used")
    override suspend fun updateCalendar(id: String, changes: Map<String, @JvmSuppressWildcards Any?>) = error("not used")
    override suspend fun deleteCalendar(id: String): retrofit2.Response<Unit> = retrofit2.Response.success(null)
    override suspend fun getEvents(calendarId: String, start: String, end: String) = error("not used")
    override suspend fun searchEvents(query: String, limit: Int) = error("not used")
    override suspend fun createEvent(event: Map<String, Any?>) = error("not used")
    override suspend fun updateEvent(id: String, scope: String, occurrenceStart: String?, changes: Map<String, Any?>) = error("not used")
    override suspend fun deleteEvent(id: String, scope: String, occurrenceStart: String?, version: Int?) = error("not used")
    override suspend fun uploadEventAttachment(id: String, file: okhttp3.MultipartBody.Part) = error("not used")
    override suspend fun getEventAttachments(eventId: String) = error("not used")
    override suspend fun downloadEventAttachment(eventId: String, attachmentId: String) = error("not used")
    override suspend fun deleteEventAttachment(eventId: String, attachmentId: String) = error("not used")
    override suspend fun getTasks(status: String?, assignee: String?, calendarId: String?, due: String?) = error("not used")
    override suspend fun createTask(task: Map<String, Any?>) = error("not used")
    override suspend fun updateTask(
        id: String,
        scope: String,
        occurrenceDueDate: String?,
        changes: Map<String, @JvmSuppressWildcards Any?>,
    ) = error("not used")
    override suspend fun deleteTask(id: String, scope: String, occurrenceDueDate: String?, version: Int?) = error("not used")
    override suspend fun getSubtasks(taskId: String) = error("not used")
    override suspend fun createSubtask(taskId: String, body: Map<String, @JvmSuppressWildcards Any?>) = error("not used")
    override suspend fun updateSubtask(taskId: String, subId: String, body: Map<String, @JvmSuppressWildcards Any?>) = error("not used")
    override suspend fun deleteSubtask(taskId: String, subId: String) = error("not used")
    override suspend fun getTaskComments(taskId: String, limit: Int, offset: Int) = error("not used")
    override suspend fun createTaskComment(taskId: String, body: Map<String, @JvmSuppressWildcards Any?>) = error("not used")
    override suspend fun updateTaskComment(taskId: String, commentId: String, body: Map<String, @JvmSuppressWildcards Any?>) = error("not used")
    override suspend fun deleteTaskComment(taskId: String, commentId: String) = error("not used")
    override suspend fun getChanges(updatedAfter: String): ApiResponse<SyncChanges> = error("not used")
    override suspend fun getCalendarMembers(id: String) = error("not used")
    override suspend fun updateMemberRole(id: String, memberId: String, body: Map<String, String>) = error("not used")
    override suspend fun removeMember(id: String, memberId: String): retrofit2.Response<Unit> = retrofit2.Response.success(null)
    override suspend fun inviteUser(id: String, body: Map<String, String>) = error("not used")
    override suspend fun getPendingInvites() = error("not used")
    override suspend fun respondToInvite(id: String, inviteId: String, body: Map<String, String>) = error("not used")

    override suspend fun getNotifications(cursor: String?, limit: Int): ApiResponse<NotificationPageDto> =
        ApiResponse(notificationsResponse.data?.let { NotificationPageDto(it, null) }, notificationsResponse.error)

    override suspend fun markNotificationRead(id: String): ApiResponse<NotificationDto> {
        if (failMarkRead) throw RuntimeException("network down")
        markReadCalls += id
        return ApiResponse(data = null, error = null)
    }

    override suspend fun markAllNotificationsRead(): ApiResponse<Map<String, Any?>> {
        markAllReadCalls++
        return ApiResponse(data = mapOf("success" to true), error = null)
    }

    override suspend fun getUnreadNotificationCount(): ApiResponse<UnreadCountDto> =
        ApiResponse(data = UnreadCountDto(count = 0), error = null)

    override suspend fun putPushDevice(request: PushDeviceUpsertRequest): ApiResponse<PushDeviceDto> =
        throw UnsupportedOperationException("not used in tests")

    override suspend fun deletePushDevice(instanceId: String): retrofit2.Response<Unit> =
        retrofit2.Response.success(null)

    override suspend fun getEventComments(eventId: String, cursor: String?, limit: Int?): ApiResponse<com.timeleaf.data.network.EventCommentPageDto> =
        throw UnsupportedOperationException("not used in tests")
    override suspend fun createEventComment(eventId: String, request: com.timeleaf.data.network.CreateEventCommentRequest): ApiResponse<com.timeleaf.data.network.EventCommentDto> =
        throw UnsupportedOperationException("not used in tests")
    override suspend fun updateEventComment(eventId: String, commentId: String, request: com.timeleaf.data.network.UpdateEventCommentRequest): ApiResponse<com.timeleaf.data.network.EventCommentDto> =
        throw UnsupportedOperationException("not used in tests")
    override suspend fun deleteEventComment(eventId: String, commentId: String): ApiResponse<Map<String, String>> =
        throw UnsupportedOperationException("not used in tests")
    override suspend fun getEventReactions(eventId: String): ApiResponse<List<com.timeleaf.data.network.EventReactionAggregateDto>> =
        throw UnsupportedOperationException("not used in tests")
    override suspend fun addEventReaction(eventId: String, request: com.timeleaf.data.network.AddReactionRequest): ApiResponse<List<com.timeleaf.data.network.EventReactionAggregateDto>> =
        throw UnsupportedOperationException("not used in tests")
    override suspend fun removeEventReaction(eventId: String, emoji: String): ApiResponse<List<com.timeleaf.data.network.EventReactionAggregateDto>> =
        throw UnsupportedOperationException("not used in tests")
    override suspend fun getMemos(calendarId: String) = error("not used")
    override suspend fun createMemo(calendarId: String, request: com.timeleaf.data.network.CreateMemoRequest) = error("not used")
    override suspend fun updateMemo(id: String, request: com.timeleaf.data.network.UpdateMemoRequest) = error("not used")
    override suspend fun deleteMemo(id: String): retrofit2.Response<Unit> = retrofit2.Response.success(null)
}

private class FakeNotificationDao : NotificationDao {
    val storage = linkedMapOf<String, NotificationEntity>()
    private val allFlow = MutableStateFlow<List<NotificationEntity>>(emptyList())

    fun refreshFlows() { allFlow.value = storage.values.sortedByDescending { it.createdAt } }

    override fun observeAll(ownerUserId: String): Flow<List<NotificationEntity>> =
        allFlow.map { list -> list.filter { it.ownerUserId == ownerUserId } }
    override fun observeUnreadCount(ownerUserId: String): Flow<Int> =
        allFlow.map { list -> list.count { it.ownerUserId == ownerUserId && it.readAt == null } }
    override fun observePendingReadCount(ownerUserId: String): Flow<Int> =
        allFlow.map { list -> list.count { it.ownerUserId == ownerUserId && it.isDirty } }

    override suspend fun getById(id: String, ownerUserId: String): NotificationEntity? =
        storage[id]?.takeIf { it.ownerUserId == ownerUserId }
    override suspend fun getDirty(ownerUserId: String): List<NotificationEntity> =
        storage.values.filter { it.isDirty && it.ownerUserId == ownerUserId }
    override suspend fun getUnreadReminders(ownerUserId: String, targetType: String, targetId: String): List<NotificationEntity> =
        storage.values.filter {
            it.ownerUserId == ownerUserId && it.type == "reminder" && it.readAt == null &&
                it.targetType == targetType && it.targetId == targetId
        }

    override suspend fun upsertAll(items: List<NotificationEntity>) {
        items.forEach { storage[it.id] = it }
        refreshFlows()
    }
    override suspend fun upsert(item: NotificationEntity) {
        storage[item.id] = item; refreshFlows()
    }
    override suspend fun pruneRead(ownerUserId: String, keep: Int) {
        val newest = storage.values.filter { it.ownerUserId == ownerUserId }
            .sortedByDescending { it.createdAt }.take(keep).map { it.id }.toSet()
        storage.values.removeAll {
            it.ownerUserId == ownerUserId && it.readAt != null && !it.isDirty && it.id !in newest
        }
        refreshFlows()
    }
    override suspend fun insertIfAbsent(item: NotificationEntity): Long {
        if (storage.containsKey(item.id)) return -1L
        storage[item.id] = item
        refreshFlows()
        return 1L
    }

    override suspend fun markRead(id: String, ownerUserId: String, readAt: Long, dirty: Boolean): Int {
        val existing = storage[id]?.takeIf { it.ownerUserId == ownerUserId } ?: return 0
        if (existing.readAt != null) return 0
        storage[id] = existing.copy(readAt = readAt, isDirty = dirty)
        refreshFlows()
        return 1
    }

    override suspend fun markAllRead(ownerUserId: String, readAt: Long, dirty: Boolean): Int {
        var n = 0
        storage.entries.toList().forEach { (k, v) ->
            if (v.ownerUserId == ownerUserId && v.readAt == null) {
                storage[k] = v.copy(readAt = readAt, isDirty = dirty); n++
            }
        }
        refreshFlows()
        return n
    }

    override suspend fun clearDirty(id: String, ownerUserId: String) {
        storage[id]?.takeIf { it.ownerUserId == ownerUserId }?.let { storage[id] = it.copy(isDirty = false); refreshFlows() }
    }
    override suspend fun removeHiddenEventNotifications(ownerUserId: String, visibleIds: List<String>) {
        storage.entries.removeAll { it.value.ownerUserId == ownerUserId && it.value.eventId != null && it.key !in visibleIds }
        refreshFlows()
    }
}
