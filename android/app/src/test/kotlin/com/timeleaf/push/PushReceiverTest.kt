package com.timeleaf.push

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.timeleaf.data.db.dao.NotificationDao
import com.timeleaf.data.db.entity.NotificationEntity
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.PushDeviceDto
import com.timeleaf.data.network.PushDeviceUpsertRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PushReceiverTest {

    @Test
    fun `onMessage upserts notification into repository`() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        SessionStore.saveSession(
            context = ctx,
            accessToken = "token",
            displayName = "Test",
            email = "test@example.invalid",
            userId = "10000000-0000-4000-8000-000000000002",
        )
        val fakeDao = FakeNotificationDao()
        val fakeApi = FakeApi()
        val receiver = PushReceiver().apply {
            notificationDao = fakeDao
            api = fakeApi
            pushRegistration = PushRegistration(ctx).apply { bridge = NoopBridge() }
        }
        val payload = """
            {"id":"msg-7","title":"Termin","message":"Beginnt jetzt",
             "tags":["notification:10000000-0000-4000-8000-000000000001",
             "account:10000000-0000-4000-8000-000000000002","type:reminder","target:event",
             "event:10000000-0000-4000-8000-000000000003","occurrence:2026-10-19T00:00:00Z"]}
        """.trimIndent().toByteArray()

        receiver.onMessage(
            ctx,
            org.unifiedpush.android.connector.data.PushMessage(payload, decrypted = true),
            instance = "inst-x",
        )

        // goAsync() runs on the Robolectric main thread executor; flush.
        org.robolectric.shadows.ShadowLooper.idleMainLooper()

        runBlocking {
            // Allow the IO dispatcher coroutine to finish.
            for (i in 0 until 50) {
                if (fakeDao.upserts.isNotEmpty()) break
                Thread.sleep(20)
            }
        }
        assertEquals(1, fakeDao.upserts.size)
        val stored = fakeDao.upserts.single()
        assertEquals("10000000-0000-4000-8000-000000000001", stored.id)
        assertEquals("reminder", stored.type)
        assertEquals("Termin", stored.title)
        assertEquals("Beginnt jetzt", stored.body)
        assertEquals("10000000-0000-4000-8000-000000000003", stored.eventId)
        assertEquals("10000000-0000-4000-8000-000000000002", stored.ownerUserId)
        assertEquals("2026-10-19T00:00:00Z", stored.occurrenceStart)
        assertNotNull(stored.payloadJson)
        assertTrue(stored.payloadJson.contains("10000000-0000-4000-8000-000000000003"))
    }

    @Test
    fun `onMessage ignores a push for another account`() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        SessionStore.saveSession(
            context = ctx,
            accessToken = "token",
            displayName = "Test",
            email = "test@example.invalid",
            userId = "10000000-0000-4000-8000-000000000099",
        )
        val fakeDao = FakeNotificationDao()
        val receiver = PushReceiver().apply {
            notificationDao = fakeDao
            api = FakeApi()
            pushRegistration = PushRegistration(ctx).apply { bridge = NoopBridge() }
        }
        val payload = """
            {"id":"msg-8","title":"Termin","message":"Andere Person",
             "tags":["account:10000000-0000-4000-8000-000000000002",
             "notification:10000000-0000-4000-8000-000000000001"]}
        """.trimIndent().toByteArray()

        receiver.onMessage(
            ctx,
            org.unifiedpush.android.connector.data.PushMessage(payload, decrypted = true),
            instance = "inst-x",
        )
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        runBlocking {
            for (i in 0 until 20) {
                if (fakeDao.upserts.isNotEmpty()) break
                Thread.sleep(10)
            }
        }

        assertTrue(fakeDao.upserts.isEmpty())
    }

    @Test
    fun `repeated delivery does not replace the existing inbox entry`() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        SessionStore.saveSession(
            context = ctx,
            accessToken = "token",
            displayName = "Test",
            email = "test@example.invalid",
            userId = "10000000-0000-4000-8000-000000000002",
        )
        val fakeDao = FakeNotificationDao()
        val receiver = PushReceiver().apply {
            notificationDao = fakeDao
            api = FakeApi()
            pushRegistration = PushRegistration(ctx).apply { bridge = NoopBridge() }
        }
        val payload = """
            {"id":"msg-9","title":"Termin","message":"Aktualisiert",
             "tags":["account:10000000-0000-4000-8000-000000000002",
             "notification:10000000-0000-4000-8000-000000000001"]}
        """.trimIndent().toByteArray()
        val message = org.unifiedpush.android.connector.data.PushMessage(payload, decrypted = true)

        receiver.onMessage(ctx, message, instance = "inst-x")
        receiver.onMessage(ctx, message, instance = "inst-x")
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        runBlocking {
            for (i in 0 until 50) {
                if (fakeDao.upserts.isNotEmpty()) break
                Thread.sleep(20)
            }
        }

        assertEquals(1, fakeDao.upserts.size)
    }

    @Test
    fun `system notification requires runtime permission on Android 13 and newer`() {
        assertTrue(canPostSystemNotification(32, permissionGranted = false))
        assertTrue(canPostSystemNotification(33, permissionGranted = true))
        org.junit.Assert.assertFalse(
            canPostSystemNotification(33, permissionGranted = false),
        )
    }
}

private class FakeNotificationDao : NotificationDao {
    val upserts = mutableListOf<NotificationEntity>()
    override fun observeAll(ownerUserId: String): Flow<List<NotificationEntity>> = flowOf(emptyList())
    override fun observeUnreadCount(ownerUserId: String): Flow<Int> = flowOf(0)
    override fun observePendingReadCount(ownerUserId: String): Flow<Int> = flowOf(0)
    override suspend fun getById(id: String, ownerUserId: String): NotificationEntity? = upserts.firstOrNull { it.id == id && it.ownerUserId == ownerUserId }
    override suspend fun getDirty(ownerUserId: String): List<NotificationEntity> = emptyList()
    override suspend fun upsertAll(items: List<NotificationEntity>) { upserts += items }
    override suspend fun upsert(item: NotificationEntity) { upserts += item }
    override suspend fun insertIfAbsent(item: NotificationEntity): Long = synchronized(upserts) {
        if (upserts.any { it.id == item.id && it.ownerUserId == item.ownerUserId }) -1L
        else {
            upserts += item
            1L
        }
    }
    override suspend fun markRead(id: String, ownerUserId: String, readAt: Long, dirty: Boolean): Int = 0
    override suspend fun markAllRead(ownerUserId: String, readAt: Long, dirty: Boolean): Int = 0
    override suspend fun clearDirty(id: String, ownerUserId: String) {}
    override suspend fun removeHiddenEventNotifications(ownerUserId: String, visibleIds: List<String>) {
        upserts.removeAll { it.ownerUserId == ownerUserId && it.eventId != null && it.id !in visibleIds }
    }
}

// The fake retains API parameters even when a test does not inspect them.
@Suppress("unused", "RedundantSuppression")
private class FakeApi : com.timeleaf.data.network.TimeLeafApiStub() {
    val pushDeviceUpserts = mutableListOf<PushDeviceUpsertRequest>()
    override suspend fun register(request: com.timeleaf.data.network.RegisterRequest) = error("nyi")
    override suspend fun login(request: com.timeleaf.data.network.LoginRequest) = error("nyi")
    override suspend fun refresh(request: com.timeleaf.data.network.RefreshRequest) = error("nyi")
    override suspend fun logout(request: com.timeleaf.data.network.LogoutRequest) = error("nyi")
    override suspend fun getMe() = error("nyi")
    override suspend fun getUsersMe() = error("nyi")
    override suspend fun updateMe(changes: Map<String, @JvmSuppressWildcards Any?>) = error("nyi")
    override suspend fun updateMe(changes: com.timeleaf.data.network.UpdateUserRequest) = error("nyi")
    override suspend fun getCalendars() = error("nyi")
    override suspend fun createCalendar(calendar: Map<String, @JvmSuppressWildcards Any?>) = error("nyi")
    override suspend fun updateCalendar(id: String, changes: Map<String, @JvmSuppressWildcards Any?>) = error("nyi")
    override suspend fun deleteCalendar(id: String): retrofit2.Response<Unit> = retrofit2.Response.success(null)
    override suspend fun getEvents(calendarId: String, start: String, end: String) = error("nyi")
    override suspend fun searchEvents(query: String, limit: Int) = error("nyi")
    override suspend fun createEvent(event: Map<String, Any?>) = error("nyi")
    override suspend fun updateEvent(id: String, scope: String, occurrenceStart: String?, changes: Map<String, Any?>) = error("nyi")
    override suspend fun deleteEvent(id: String, scope: String, occurrenceStart: String?, version: Int?) = error("nyi")
    override suspend fun uploadEventAttachment(id: String, file: okhttp3.MultipartBody.Part) = error("nyi")
    override suspend fun getEventAttachments(eventId: String) = error("nyi")
    override suspend fun downloadEventAttachment(eventId: String, attachmentId: String) = error("nyi")
    override suspend fun deleteEventAttachment(eventId: String, attachmentId: String) = error("nyi")
    override suspend fun getTasks(status: String?, assignee: String?, calendarId: String?, due: String?) = error("nyi")
    override suspend fun createTask(task: Map<String, Any?>) = error("nyi")
    override suspend fun updateTask(
        id: String,
        scope: String,
        occurrenceDueDate: String?,
        changes: Map<String, @JvmSuppressWildcards Any?>,
    ) = error("nyi")
    override suspend fun deleteTask(id: String, scope: String, occurrenceDueDate: String?, version: Int?) = error("nyi")
    override suspend fun getSubtasks(taskId: String) = error("nyi")
    override suspend fun createSubtask(taskId: String, body: Map<String, @JvmSuppressWildcards Any?>) = error("nyi")
    override suspend fun updateSubtask(taskId: String, subId: String, body: Map<String, @JvmSuppressWildcards Any?>) = error("nyi")
    override suspend fun deleteSubtask(taskId: String, subId: String) = error("nyi")
    override suspend fun getTaskComments(taskId: String, limit: Int, offset: Int) = error("nyi")
    override suspend fun createTaskComment(taskId: String, body: Map<String, @JvmSuppressWildcards Any?>) = error("nyi")
    override suspend fun updateTaskComment(taskId: String, commentId: String, body: Map<String, @JvmSuppressWildcards Any?>) = error("nyi")
    override suspend fun deleteTaskComment(taskId: String, commentId: String) = error("nyi")
    override suspend fun getChanges(updatedAfter: String) = error("nyi")
    override suspend fun getCalendarMembers(id: String) = error("nyi")
    override suspend fun updateMemberRole(id: String, memberId: String, body: Map<String, String>) = error("nyi")
    override suspend fun removeMember(id: String, memberId: String): retrofit2.Response<Unit> = retrofit2.Response.success(null)
    override suspend fun inviteUser(id: String, body: Map<String, String>) = error("nyi")
    override suspend fun getPendingInvites() = error("nyi")
    override suspend fun respondToInvite(id: String, inviteId: String, body: Map<String, String>) = error("nyi")
    override suspend fun getNotifications() = error("nyi")
    override suspend fun markNotificationRead(id: String) = error("nyi")
    override suspend fun markAllNotificationsRead() = error("nyi")
    override suspend fun getUnreadNotificationCount() = error("nyi")
    override suspend fun putPushDevice(request: PushDeviceUpsertRequest): ApiResponse<PushDeviceDto> {
        pushDeviceUpserts += request
        return ApiResponse(
            data = PushDeviceDto(
                id = "dev-1",
                endpoint = request.endpoint,
                instanceId = request.instanceId,
                createdAt = "2026-01-01T00:00:00Z",
                lastSeenAt = "2026-01-01T00:00:00Z",
            ),
            error = null,
        )
    }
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
    override suspend fun getMemos(calendarId: String) = error("nyi")
    override suspend fun createMemo(calendarId: String, request: com.timeleaf.data.network.CreateMemoRequest) = error("nyi")
    override suspend fun updateMemo(id: String, request: com.timeleaf.data.network.UpdateMemoRequest) = error("nyi")
    override suspend fun deleteMemo(id: String): retrofit2.Response<Unit> = retrofit2.Response.success(null)
}

private class NoopBridge : UnifiedPushBridge {
    override fun getDistributor(context: Context): String = ""
    override fun getDistributors(context: Context): List<String> = emptyList()
    override fun saveDistributor(context: Context, distributor: String) {}
    override fun registerApp(context: Context, instance: String) {}
    override fun unregisterApp(context: Context, instance: String) {}
    override fun openDialog(activity: android.app.Activity) {}
}
