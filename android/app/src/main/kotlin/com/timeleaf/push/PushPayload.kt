package com.timeleaf.push

import com.timeleaf.data.db.entity.NotificationEntity
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Pure parser for ntfy push payloads delivered through UnifiedPush. Kept
 * stateless so it can be unit-tested without an Android context.
 *
 * ntfy publishes a JSON envelope similar to:
 *   {"id":"abc", "time":..., "event":"message", "topic":"...",
 *    "title":"...", "message":"...", "priority":3,
 *    "tags":["calendar:cal-1","event:evt-1","type:reminder"]}
 *
 * The TimeLeaf backend (`packages/backend/src/notifications/ntfy.ts`) sends
 * the title via the `Title` header and the message as request body; ntfy may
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
        val payloadJson: String,
    )

    fun parse(bytes: ByteArray, nowMs: Long = System.currentTimeMillis()): Parsed {
        val raw = runCatching { String(bytes, Charsets.UTF_8) }.getOrNull().orEmpty()
        val json = runCatching { JSONObject(raw) }.getOrNull()
        return if (json != null) fromJson(json, raw, nowMs) else fromPlainText(raw, nowMs)
    }

    fun toEntity(parsed: Parsed, nowMs: Long = System.currentTimeMillis()): NotificationEntity =
        NotificationEntity(
            id = parsed.id,
            type = parsed.type,
            title = parsed.title,
            body = parsed.body,
            payloadJson = parsed.payloadJson,
            readAt = null,
            createdAt = nowMs,
            eventId = parsed.eventId,
            calendarId = parsed.calendarId,
            isDirty = false,
        )

    private fun fromJson(obj: JSONObject, raw: String, nowMs: Long): Parsed {
        val title = obj.optString("title").ifBlank { "TimeLeaf" }
        val body = obj.optString("message").ifBlank { obj.optString("body") }
        val tags = parseTags(obj.opt("tags"))
        val type = tagValue(tags, "type") ?: "push"
        val eventId = tagValue(tags, "event")
        val calendarId = tagValue(tags, "calendar")
        val id = obj.optString("id").ifBlank { "push-${nowMs}-${UUID.randomUUID()}" }
        return Parsed(
            id = id,
            title = title,
            body = body,
            type = type,
            eventId = eventId,
            calendarId = calendarId,
            payloadJson = raw,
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
}
