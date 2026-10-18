package com.timeleaf.data.repository

import com.timeleaf.data.db.dao.NotificationDao
import com.timeleaf.data.db.entity.NotificationEntity
import com.timeleaf.data.network.NotificationDto
import com.timeleaf.data.network.TimeLeafApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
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
) {
    private val gson = Gson()
    fun observeAll(): Flow<List<Notification>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    fun observeUnreadCount(): Flow<Int> = dao.observeUnreadCount()

    /**
     * Pulls the latest notifications from the server and upserts them into the
     * local store. Returns the number of notifications received from the server.
     * Throws on network error so the caller can surface it.
     */
    suspend fun sync(): Int {
        val response = api.getNotifications()
        check(response.error == null) { response.error?.message ?: "Notification sync failed" }
        val dtos = response.data ?: return 0
        dao.removeHiddenEventNotifications(dtos.map { it.id })
        if (dtos.isNotEmpty()) {
            dao.upsertAll(dtos.map { it.toEntity() })
        }
        return dtos.size
    }

    /** Optimistically marks a notification as read locally and pushes to the server. */
    suspend fun markRead(id: String) {
        val now = Instant.now().toEpochMilli()
        val updated = dao.markRead(id, now, dirty = true)
        if (updated == 0) return
        runCatching { api.markNotificationRead(id) }
            .onSuccess { dao.clearDirty(id) }
            // On failure leave isDirty=1; a subsequent sync flush can retry.
    }

    /** Optimistically marks every notification as read. */
    suspend fun markAllRead() {
        val now = Instant.now().toEpochMilli()
        val updated = dao.markAllRead(now, dirty = true)
        if (updated == 0) return
        runCatching { api.markAllNotificationsRead() }
            .onSuccess {
                // Clear all dirty flags on success.
                dao.getDirty().forEach { dao.clearDirty(it.id) }
            }
    }

    /** Re-sends any locally-marked-read notifications that failed to reach the server. */
    suspend fun flushPendingReads() {
        for (dirty in dao.getDirty()) {
            runCatching { api.markNotificationRead(dirty.id) }
                .onSuccess { dao.clearDirty(dirty.id) }
        }
    }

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
            calendarReminder = payload?.get("calendar_reminder")?.takeUnless { it.isJsonNull }?.asBoolean == true,
            confirmedAt = timestamp("confirmed_at"),
            nextReminderAt = timestamp("next_reminder_at"),
            occurrenceStart = timestamp("occurrence_start"),
        )
    }

    private fun NotificationDto.toEntity(): NotificationEntity {
        val payloadMap = payload ?: emptyMap()
        val refType = reference_type
        val refId = reference_id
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
            readAt = read_at?.let { parseInstantOrNull(it) },
            createdAt = parseInstantOrNull(created_at) ?: System.currentTimeMillis(),
            eventId = eventId,
            calendarId = calendarId,
            isDirty = false,
        )
    }

    private fun parseInstantOrNull(value: String): Long? =
        runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()

    private fun defaultTitleForType(type: String): String = when (type) {
        "reminder" -> "Erinnerung"
        "invite" -> "Kalender-Einladung"
        "update" -> "Kalender aktualisiert"
        "comment" -> "Neuer Kommentar"
        "reaction" -> "Neue Reaktion"
        else -> "TimeLeaf"
    }

    private fun defaultBodyForType(type: String): String = when (type) {
        "reminder" -> "Du hast ein bevorstehendes Ereignis."
        "invite" -> "Du wurdest zu einem geteilten Kalender eingeladen."
        "update" -> "Ein geteilter Kalender wurde aktualisiert."
        else -> ""
    }
}
