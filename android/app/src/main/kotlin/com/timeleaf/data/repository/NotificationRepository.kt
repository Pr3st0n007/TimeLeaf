package com.timeleaf.data.repository

import android.content.Context
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.db.dao.NotificationDao
import com.timeleaf.data.db.entity.NotificationEntity
import com.timeleaf.data.network.NotificationDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.notifications.SystemNotifier
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import dagger.hilt.android.qualifiers.ApplicationContext
import com.google.gson.Gson
import com.google.gson.JsonParser

/** Domain model exposed to the UI layer. */
data class Notification(
    val id: String,
    val type: String,
    val title: String,
    val body: String,
    val createdAt: Long,
    val readAt: Long?,
    val eventId: String?,
    val calendarId: String?,
    val ownerUserId: String? = null,
    val targetType: String? = null,
    val targetId: String? = null,
    val inviteId: String? = null,
    val calendarReminder: Boolean = false,
    val confirmedAt: Long? = null,
    val nextReminderAt: Long? = null,
    val occurrenceStart: Long? = null,
    val recurrenceScope: String? = null,
    val targetUnavailable: Boolean = false,
    val invitationOutcome: String? = null,
    val participant: Boolean? = null,
    val responseStatus: String? = null,
) {
    val isUnread: Boolean get() = readAt == null
}

@Singleton
class NotificationRepository @Inject constructor(
    private val dao: NotificationDao,
    private val api: TimeLeafApi,
    @ApplicationContext private val context: Context,
    private val notifier: SystemNotifier,
) {
    private val gson = Gson()
    fun observeAll(): Flow<List<Notification>> =
        dao.observeAll(SessionStore.userId(context).orEmpty()).map { rows -> rows.map { it.toDomain() } }

    fun observeUnreadCount(): Flow<Int> = dao.observeUnreadCount(SessionStore.userId(context).orEmpty())
    fun observePendingReadCount(): Flow<Int> = dao.observePendingReadCount(SessionStore.userId(context).orEmpty())

    suspend fun resolveForIntent(id: String, ownerUserId: String): Notification? {
        if (SessionStore.userId(context) != ownerUserId) return null
        // The tap must not hang on a slow connection; the cached entry is the fallback.
        withTimeoutOrNull(INTENT_REFRESH_TIMEOUT_MS) { runCatching { sync() } }
        if (SessionStore.userId(context) != ownerUserId) return null
        return dao.getById(id, ownerUserId)?.toDomain()
    }

    /**
     * Pulls the newest notifications (at most [MAX_SYNCED]) from the server and upserts
     * them into the local store; older read entries are dropped locally. Returns the
     * number of notifications received from the server.
     * Throws on network error so the caller can surface it.
     */
    suspend fun sync(): Int {
        val ownerUserId = SessionStore.userId(context) ?: return 0
        val dtos = mutableListOf<NotificationDto>()
        var cursor: String? = null
        do {
            val response = api.getNotifications(cursor = cursor, limit = 100)
            check(response.error == null) { response.error?.message ?: "Notification sync failed" }
            val page = response.data ?: error("Notification response was empty")
            dtos += page.items.filter { it.userId == ownerUserId }
            cursor = page.nextCursor
        } while (cursor != null && dtos.size < MAX_SYNCED)
        upsertRemote(dtos, ownerUserId)
        dao.pruneRead(ownerUserId, keep = MAX_SYNCED)
        flushPendingReads()
        return dtos.size
    }

    /**
     * Pulls only the newest notifications. Used when a push arrives so its
     * system notification can show the item title without a full sync.
     */
    suspend fun syncLatest() {
        val ownerUserId = SessionStore.userId(context) ?: return
        val response = api.getNotifications(cursor = null, limit = LATEST_PAGE_SIZE)
        check(response.error == null) { response.error?.message ?: "Notification sync failed" }
        val page = response.data ?: error("Notification response was empty")
        upsertRemote(page.items.filter { it.userId == ownerUserId }, ownerUserId)
    }

    suspend fun find(id: String, ownerUserId: String): Notification? =
        dao.getById(id, ownerUserId)?.toDomain()

    private suspend fun upsertRemote(dtos: List<NotificationDto>, ownerUserId: String) {
        if (dtos.isEmpty()) return
        dao.upsertAll(dtos.map { dto ->
            val remote = dto.toEntity(ownerUserId)
            val local = dao.getById(dto.id, ownerUserId)
            when {
                local?.isDirty == true -> remote.copy(readAt = local.readAt, isDirty = true)
                else -> {
                    // Read elsewhere (e.g. on the web): the tray must not keep showing it.
                    if (local != null && local.readAt == null && remote.readAt != null) {
                        notifier.cancel(remote.toDomain())
                    }
                    remote
                }
            }
        })
    }

    /** Optimistically marks a notification as read locally and pushes to the server. */
    suspend fun markRead(id: String): Boolean {
        val ownerUserId = SessionStore.userId(context) ?: return false
        val now = Instant.now().toEpochMilli()
        dao.getById(id, ownerUserId)?.let { notifier.cancel(it.toDomain()) }
        val updated = dao.markRead(id, ownerUserId, now, dirty = true)
        if (updated == 0) return dao.getById(id, ownerUserId)?.let { !it.isDirty } ?: false
        val synced = runCatching {
            check(SessionStore.userId(context) == ownerUserId) { "Account changed" }
            val response = api.markNotificationRead(id)
            check(response.error == null) { response.error?.message ?: "Read synchronization failed" }
            if (SessionStore.userId(context) == ownerUserId) dao.clearDirty(id, ownerUserId)
        }.isSuccess
        return synced && dao.getById(id, ownerUserId)?.isDirty != true
    }

    /** Optimistically marks every notification as read. */
    suspend fun markAllRead() {
        val ownerUserId = SessionStore.userId(context) ?: return
        val now = Instant.now().toEpochMilli()
        notifier.cancelAll()
        val updated = dao.markAllRead(ownerUserId, now, dirty = true)
        if (updated == 0) return
        runCatching {
            val response = api.markAllNotificationsRead()
            check(response.error == null) { response.error?.message ?: "Read synchronization failed" }
        }
            .onSuccess {
                // Clear all dirty flags on success.
                if (SessionStore.userId(context) == ownerUserId) dao.getDirty(ownerUserId).forEach { dao.clearDirty(it.id, ownerUserId) }
            }
    }

    /**
     * Marks the inbox reminders of an event or task as read. Called when the
     * item is opened from a locally scheduled reminder, which has no inbox id
     * of its own.
     */
    suspend fun markTargetRemindersRead(targetType: String, targetId: String) {
        val ownerUserId = SessionStore.userId(context) ?: return
        runCatching { syncLatest() }
        if (SessionStore.userId(context) != ownerUserId) return
        dao.getUnreadReminders(ownerUserId, targetType, targetId).forEach { markRead(it.id) }
    }

    /** Re-sends any locally-marked-read notifications that failed to reach the server. */
    suspend fun flushPendingReads(): Boolean {
        val ownerUserId = SessionStore.userId(context) ?: return false
        for ((id) in dao.getDirty(ownerUserId)) {
            runCatching {
                check(SessionStore.userId(context) == ownerUserId) { "Account changed" }
                val response = api.markNotificationRead(id)
                check(response.error == null) { response.error?.message ?: "Read synchronization failed" }
                if (SessionStore.userId(context) == ownerUserId) dao.clearDirty(id, ownerUserId)
            }
        }
        return dao.getDirty(ownerUserId).isEmpty()
    }

    suspend fun hasPendingRead(id: String, ownerUserId: String): Boolean =
        SessionStore.userId(context) == ownerUserId && dao.getById(id, ownerUserId)?.isDirty == true

    suspend fun hasPendingReads(): Boolean =
        SessionStore.userId(context)?.let { dao.getDirty(it).isNotEmpty() } ?: false

    suspend fun confirm(id: String) {
        val response = api.confirmReminder(id)
        check(response.error == null && response.data?.get("success") == true) { response.error?.message ?: "Confirmation failed" }
        sync()
    }

    suspend fun snooze(id: String, until: Instant) {
        val response = api.snoozeReminder(id, mapOf("until" to until.toString()))
        check(response.error == null && response.data?.get("success") == true) { response.error?.message ?: "Snooze failed" }
        sync()
    }

    private fun NotificationEntity.toDomain(): Notification {
        val payload = runCatching { JsonParser.parseString(payloadJson).asJsonObject }.getOrNull()
        fun timestamp(key: String): Long? = payload?.get(key)?.takeUnless { it.isJsonNull }?.asString?.let { parseInstantOrNull(it) }
        return Notification(
            id = id,
            type = type,
            title = title,
            body = body,
            createdAt = createdAt,
            readAt = readAt,
            eventId = eventId,
            calendarId = calendarId,
            ownerUserId = ownerUserId,
            targetType = targetType,
            targetId = targetId,
            inviteId = inviteId,
            occurrenceStart = occurrenceStart?.let(::parseInstantOrNull) ?: timestamp("occurrence_start"),
            calendarReminder = payload?.get("calendar_reminder")?.takeUnless { it.isJsonNull }?.asBoolean == true,
            confirmedAt = timestamp("confirmed_at"),
            nextReminderAt = timestamp("next_reminder_at"),
            recurrenceScope = payload?.get("recurrence_scope")?.takeUnless { it.isJsonNull }?.asString,
            targetUnavailable = payload?.get("_target_unavailable")?.takeUnless { it.isJsonNull }?.asBoolean == true,
            invitationOutcome = payload?.get("invitation_outcome")?.takeUnless { it.isJsonNull }?.asString,
            participant = payload?.get("participant")?.takeUnless { it.isJsonNull }?.asBoolean,
            responseStatus = payload?.get("response_status")?.takeUnless { it.isJsonNull }?.asString,
        )
    }

    private fun NotificationDto.toEntity(ownerUserId: String): NotificationEntity {
        val payloadMap = (payload ?: emptyMap()).toMutableMap().apply {
            if (targetUnavailable) put("_target_unavailable", true)
            invitationOutcome?.let { put("invitation_outcome", it) }
        }
        val refType = referenceType
        val refId = referenceId
        val eventId = when (refType) { "event" -> refId; else -> null }
        val calendarId = when (refType) { "calendar" -> refId; else -> null }
        val title = (payloadMap["title"] as? String)
            ?: ""
        val body = (payloadMap["body"] as? String)
            ?: (payloadMap["message"] as? String)
            ?: ""
        return NotificationEntity(
            id = id,
            type = type,
            title = title,
            body = body,
            payloadJson = gson.toJson(payloadMap),
            readAt = readAt?.let { parseInstantOrNull(it) },
            createdAt = parseInstantOrNull(createdAt) ?: System.currentTimeMillis(),
            eventId = eventId,
            calendarId = calendarId,
            ownerUserId = ownerUserId,
            targetType = referenceType,
            targetId = referenceId,
            inviteId = (payloadMap["member_id"] as? String),
            occurrenceStart = (payloadMap["occurrence_start"] as? String) ?: occurrenceStart,
            isDirty = false,
        )
    }

    private fun parseInstantOrNull(value: String): Long? =
        runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()

    private companion object {
        const val INTENT_REFRESH_TIMEOUT_MS = 5_000L
        const val LATEST_PAGE_SIZE = 20
        /** Inbox entries kept on the device; the server keeps the full history. */
        const val MAX_SYNCED = 500
    }
}
