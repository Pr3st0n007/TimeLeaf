package com.timeleaf.data.repository

import android.content.Context
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.db.dao.NotificationDao
import com.timeleaf.data.db.entity.NotificationEntity
import com.timeleaf.data.network.NotificationDto
import com.timeleaf.data.network.TimeLeafApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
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
) {
    val isUnread: Boolean get() = readAt == null
}

@Singleton
class NotificationRepository @Inject constructor(
    private val dao: NotificationDao,
    private val api: TimeLeafApi,
    @ApplicationContext private val context: Context,
) {
    private val gson = Gson()
    fun observeAll(): Flow<List<Notification>> =
        dao.observeAll(SessionStore.userId(context).orEmpty()).map { rows -> rows.map { it.toDomain() } }

    fun observeUnreadCount(): Flow<Int> = dao.observeUnreadCount(SessionStore.userId(context).orEmpty())
    fun observePendingReadCount(): Flow<Int> = dao.observePendingReadCount(SessionStore.userId(context).orEmpty())

    /**
     * Pulls the latest notifications from the server and upserts them into the
     * local store. Returns the number of notifications received from the server.
     * Throws on network error so the caller can surface it.
     */
    suspend fun sync(): Int {
        val ownerUserId = SessionStore.userId(context) ?: return 0
        val response = api.getNotifications()
        check(response.error == null) { response.error?.message ?: "Notification sync failed" }
        val dtos = response.data.orEmpty().filter { it.userId == ownerUserId }
        dao.removeHiddenEventNotifications(ownerUserId, dtos.map { it.id })
        if (dtos.isNotEmpty()) {
            dao.upsertAll(dtos.map { dto ->
                val remote = dto.toEntity(ownerUserId)
                dao.getById(dto.id, ownerUserId)?.takeIf { it.isDirty }?.let { local ->
                    remote.copy(readAt = local.readAt, isDirty = true)
                } ?: remote
            })
        }
        flushPendingReads()
        return dtos.size
    }

    /** Optimistically marks a notification as read locally and pushes to the server. */
    suspend fun markRead(id: String): Boolean {
        val ownerUserId = SessionStore.userId(context) ?: return false
        val now = Instant.now().toEpochMilli()
        val updated = dao.markRead(id, ownerUserId, now, dirty = true)
        if (updated == 0) return dao.getById(id, ownerUserId)?.isDirty != true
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

    /** Re-sends any locally-marked-read notifications that failed to reach the server. */
    suspend fun flushPendingReads(): Boolean {
        val ownerUserId = SessionStore.userId(context) ?: return false
        for (notification in dao.getDirty(ownerUserId)) {
            runCatching {
                check(SessionStore.userId(context) == ownerUserId) { "Account changed" }
                val response = api.markNotificationRead(notification.id)
                check(response.error == null) { response.error?.message ?: "Read synchronization failed" }
                if (SessionStore.userId(context) == ownerUserId) dao.clearDirty(notification.id, ownerUserId)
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
        )
    }

    private fun NotificationDto.toEntity(ownerUserId: String): NotificationEntity {
        val payloadMap = payload ?: emptyMap()
        val refType = referenceType
        val refId = referenceId
        val eventId = when (refType) { "event" -> refId; else -> null }
        val calendarId = when (refType) { "calendar" -> refId; else -> null }
        val title = (payloadMap["title"] as? String)
            ?: defaultTitleForType(type)
        val body = (payloadMap["body"] as? String)
            ?: (payloadMap["message"] as? String)
            ?: defaultBodyForType(type)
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

    private fun defaultTitleForType(type: String): String = when (type) {
        "reminder" -> "Reminder"
        "invite" -> "Calendar invitation"
        "update" -> "Calendar updated"
        "comment" -> "New comment"
        "reaction" -> "New reaction"
        else -> "TimeLeaf"
    }

    private fun defaultBodyForType(type: String): String = when (type) {
        "reminder" -> "You have an upcoming event."
        "invite" -> "You were invited to a shared calendar."
        "update" -> "A shared calendar was updated."
        else -> ""
    }
}
