package com.timeleaf.push

import com.timeleaf.data.db.entity.NotificationEntity
import com.timeleaf.data.repository.Notification
import com.timeleaf.notifications.NotificationType
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.util.UUID

/**
 * Pure parser for Ntfy push payloads delivered through UnifiedPush. Kept
 * stateless so it can be unit-tested without an Android context.
 *
 * Ntfy publishes a JSON envelope similar to:
 *   {"id":"abc", "time":..., "event":"message", "topic":"...",
 *    "title":"...", "message":"...", "priority":3,
 *    "tags":["calendar:cal-1","event:evt-1","type:reminder"]}
 *
 * The TimeLeaf backend (`packages/backend/src/notifications/ntfy.ts`) sends
 * the title via the `Title` header and the message as request body; Ntfy may
 * additionally surface those as JSON fields. We tolerate both shapes plus a
 * plain-text fallback (some distributors deliver the raw body when no JSON
 * envelope is present).
 */
object PushPayload {

    /** Decoded fields used to render a system notification and an inbox row. */
    data class Parsed(
        val id: String,
        val title: String,
        val body: String,
        val type: String,
        val eventId: String?,
        val calendarId: String?,
        val targetType: String?,
        val targetId: String?,
        val inviteId: String?,
        val ownerUserId: String?,
        val occurrenceStart: String?,
        val payloadJson: String,
        /** Scheduled trigger of a per-item reminder; matches the local alarm for the same reminder. */
        val reminderTriggerAt: Long? = null,
    )

    fun parse(bytes: ByteArray, nowMs: Long = System.currentTimeMillis()): Parsed {
        val raw = runCatching { String(bytes, Charsets.UTF_8) }.getOrNull().orEmpty()
        val json = runCatching { JSONObject(raw) }.getOrNull()
        return if (json != null) fromJson(json, raw, nowMs) else fromPlainText(raw, nowMs)
    }

    /**
     * Inbox row for a push. TimeLeaf pushes only carry a generic, untranslated
     * text, so known types are stored without it and rendered from their type
     * until the next inbox sync fills in the item title.
     */
    fun toEntity(parsed: Parsed, nowMs: Long = System.currentTimeMillis()): NotificationEntity {
        val known = NotificationType.fromWire(parsed.type) != NotificationType.OTHER
        return NotificationEntity(
            id = parsed.id,
            type = parsed.type,
            title = if (known) "" else parsed.title,
            body = if (known) "" else parsed.body,
            payloadJson = parsed.payloadJson,
            readAt = null,
            createdAt = nowMs,
            eventId = parsed.eventId,
            calendarId = parsed.calendarId,
            ownerUserId = parsed.ownerUserId,
            targetType = parsed.targetType,
            targetId = parsed.targetId,
            inviteId = parsed.inviteId,
            occurrenceStart = parsed.occurrenceStart,
            isDirty = false,
        )
    }

    /** Inbox view of a push that has not been synced yet. */
    fun toNotification(entity: NotificationEntity): Notification =
        Notification(
            id = entity.id,
            type = entity.type,
            title = entity.title,
            body = entity.body,
            createdAt = entity.createdAt,
            readAt = entity.readAt,
            eventId = entity.eventId,
            calendarId = entity.calendarId,
            ownerUserId = entity.ownerUserId,
            targetType = entity.targetType,
            targetId = entity.targetId,
            inviteId = entity.inviteId,
            occurrenceStart = entity.occurrenceStart
                ?.let { value -> runCatching { Instant.parse(value).toEpochMilli() }.getOrNull() },
        )

    private fun fromJson(obj: JSONObject, raw: String, nowMs: Long): Parsed {
        val title = obj.optString("title").ifBlank { "TimeLeaf" }
        val body = obj.optString("message").ifBlank { obj.optString("body") }
        val tags = parseTags(obj.opt("tags"))
        val type = tagValue(tags, "type") ?: "push"
        val targetType = tagValue(tags, "target")?.takeIf { it in setOf("event", "task", "calendar") }
            ?: when {
                uuid(tagValue(tags, "event")) != null -> "event"
                uuid(tagValue(tags, "task")) != null -> "task"
                uuid(tagValue(tags, "calendar")) != null -> "calendar"
                else -> null
            }
        val targetId = targetType?.let { uuid(tagValue(tags, it)) }
        val eventId = targetId?.takeIf { targetType == "event" }
        val calendarId = targetId?.takeIf { targetType == "calendar" }
        val notificationId = uuid(tagValue(tags, "notification"))
        val ownerUserId = uuid(tagValue(tags, "account"))
        val inviteId = uuid(tagValue(tags, "invite"))
        val occurrenceStart = tagValue(tags, "occurrence")?.let(::isoInstant)
        val id = notificationId ?: obj.optString("id").takeIf { it.isNotBlank() }
            ?: "push-${nowMs}-${UUID.randomUUID()}"
        return Parsed(
            id = id,
            title = title,
            body = body,
            type = type,
            eventId = eventId,
            calendarId = calendarId,
            targetType = targetType?.takeIf { targetId != null },
            targetId = targetId,
            inviteId = inviteId,
            ownerUserId = ownerUserId,
            occurrenceStart = occurrenceStart?.takeIf { targetType == "event" },
            payloadJson = raw,
            reminderTriggerAt = tagValue(tags, "trigger")
                ?.let { value -> runCatching { Instant.parse(value).toEpochMilli() }.getOrNull() }
                ?.takeIf { type == "reminder" && targetId != null },
        )
    }

    private fun fromPlainText(raw: String, nowMs: Long): Parsed {
        val body = raw.ifBlank { "" }
        return Parsed(
            id = "push-${nowMs}-${UUID.randomUUID()}",
            title = "TimeLeaf",
            body = body,
            type = "push",
            eventId = null,
            calendarId = null,
            targetType = null,
            targetId = null,
            inviteId = null,
            ownerUserId = null,
            occurrenceStart = null,
            payloadJson = JSONObject().put("message", body).toString(),
        )
    }

    private fun parseTags(raw: Any?): List<String> = when (raw) {
        is JSONArray -> List(raw.length()) { idx -> raw.optString(idx) }.filter { it.isNotBlank() }
        is String -> raw.split(',').map { it.trim() }.filter { it.isNotBlank() }
        else -> emptyList()
    }

    /** Tags are encoded as `key:value`; returns the value for the first matching key. */
    private fun tagValue(tags: List<String>, key: String): String? {
        val prefix = "$key:"
        return tags.firstOrNull { it.startsWith(prefix) }?.removePrefix(prefix)?.takeIf { it.isNotBlank() }
    }

    private fun uuid(value: String?): String? =
        value?.takeIf { runCatching { UUID.fromString(it).toString() == it.lowercase() }.getOrDefault(false) }

    private fun isoInstant(value: String): String? =
        runCatching { Instant.parse(value).toString() }.getOrNull()
}
