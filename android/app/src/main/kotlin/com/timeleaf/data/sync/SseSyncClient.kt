package com.timeleaf.data.sync

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.timeleaf.BuildConfig
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.network.EventCommentDto
import com.timeleaf.data.network.EventDto
import com.timeleaf.data.network.EventReactionAggregateDto
import com.timeleaf.data.network.NotificationDto
import com.timeleaf.data.network.TaskDto
import com.timeleaf.data.repository.SyncRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources

/**
 * Computes the reconnect backoff in milliseconds.
 *
 * Sequence (default base 1 s, cap 30 s): 1000, 2000, 4000, 8000, 16_000, 30_000, 30_000, …
 * Attempt 0 means "no retry yet" and yields 0.
 */
internal fun computeBackoffMs(
    attempt: Int,
    baseMs: Long = 1_000L,
    capMs: Long = 30_000L,
): Long {
    if (attempt <= 0) return 0L
    val shift = (attempt - 1).coerceAtMost(31)
    val raw = baseMs shl shift
    return if (raw <= 0L) capMs else min(capMs, raw)
}

/**
 * Narrow sink applied by [SseSyncClient] when SSE frames arrive. Implemented
 * in production by [SyncRepository]; tests provide an in-memory fake so the
 * client can be exercised without Room/SharedPreferences.
 */
interface SseRemoteSink {
    suspend fun applyRemoteEvent(dto: EventDto)
    suspend fun applyRemoteEventDelete(eventId: String)
    suspend fun applyRemoteTask(dto: TaskDto)
    suspend fun applyRemoteTaskDelete(taskId: String)
    suspend fun applyRemoteCalendar(dto: CalendarDto)
    suspend fun applyRemoteCalendarDelete(calendarId: String)
    suspend fun applyRemoteNotification(dto: NotificationDto)
    suspend fun applyRemoteMembershipChange()
    suspend fun applyRemoteCommentUpsert(eventId: String, dto: EventCommentDto)
    suspend fun applyRemoteCommentDelete(eventId: String, commentId: String)
    suspend fun applyRemoteReactionChanged(eventId: String, aggregates: List<EventReactionAggregateDto>)
    suspend fun pullAll(force: Boolean)
    suspend fun reloadEventDiscussion(eventId: String) { pullAll(force = false) }
}

/**
 * Subscribes to the server's `/api/v1/sync/stream` endpoint and dispatches
 * incoming events into a [SseRemoteSink]. Lifecycle:
 *
 *  - [start] opens an SSE connection if one is not already active and resets
 *    the backoff counter every time data is received.
 *  - [stop] closes the active connection and cancels any pending reconnect.
 *  - On HTTP 401 the registered [setTokenRefresher] coroutine (if any) is
 *    invoked once and the connection is re-attempted.
 *  - On any other failure the client waits [computeBackoffMs] before
 *    reconnecting; cap is 30 s.
 *
 * Lifecycle owner ([com.timeleaf.ui.MainActivity]) calls [start] in onStart
 * and [stop] after 30 s of background time.
 */
@Singleton
class SseSyncClient internal constructor(
    private val sink: SseRemoteSink,
    private val httpClient: OkHttpClient,
    private val scope: CoroutineScope,
    private val backoff: (Int) -> Long,
) {
    @Inject constructor(
        @ApplicationContext context: Context,
        syncRepository: SyncRepository,
    ) : this(
        sink = syncRepository,
        httpClient = OkHttpClient.Builder()
            .readTimeout(0, java.util.concurrent.TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build(),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        backoff = ::computeBackoffMs,
    ) {
        val baseUrl = SessionStore.serverBaseUrl(context, BuildConfig.API_BASE_URL)
        val token = SessionStore.accessToken(context)
        configure(baseUrl, token)
    }

    private val gson = Gson()

    @Volatile private var connectionJob: Job? = null
    @Volatile private var activeSource: EventSource? = null
    @Volatile private var config: SseConfig = SseConfig(DEFAULT_BASE_URL, null)
    @Volatile private var tokenRefresher: (suspend () -> String?)? = null

    /** Updates the SSE endpoint and bearer token. If a connection is active,
     *  it is restarted with the new configuration. */
    fun configure(baseUrl: String, accessToken: String?) {
        config = SseConfig(baseUrl, accessToken)
        if (connectionJob?.isActive == true) {
            stop()
            start()
        }
    }

    /** Registers a coroutine that returns a fresh access token. Invoked once
     *  on HTTP 401 before reconnecting. */
    fun setTokenRefresher(refresher: (suspend () -> String?)?) {
        tokenRefresher = refresher
    }

    fun start() {
        if (connectionJob?.isActive == true) return
        connectionJob = scope.launch { runLoop() }
    }

    fun stop() {
        connectionJob?.cancel()
        connectionJob = null
        activeSource?.cancel()
        activeSource = null
    }

    /** Test hook: how many reconnect attempts have happened since the last
     *  successful payload. */
    @Volatile internal var attemptCount: Int = 0
        private set

    private suspend fun runLoop() {
        attemptCount = 0
        while (true) {
            if (attemptCount > 0) delay(backoff(attemptCount).milliseconds)
            val outcome = connectOnce()
            when (outcome) {
                ConnectOutcome.RECEIVED -> attemptCount = 0
                ConnectOutcome.UNAUTHORIZED -> {
                    val refreshed = try {
                        tokenRefresher?.invoke()
                    } catch (_: Throwable) {
                        null
                    }
                    if (refreshed != null) {
                        config = config.copy(accessToken = refreshed)
                        attemptCount = 0
                    } else {
                        attemptCount++
                    }
                }
                ConnectOutcome.FAILED,
                ConnectOutcome.CLOSED_BY_SERVER -> attemptCount++
            }
        }
    }

    private suspend fun connectOnce(): ConnectOutcome {
        val current = config
        val request = Request.Builder()
            .url("${current.baseUrl.trimEnd('/')}/api/v1/sync/stream")
            .header("Accept", "text/event-stream")
            .header("Cache-Control", "no-cache")
            .apply {
                current.accessToken?.let { header("Authorization", "Bearer $it") }
            }
            .build()

        val factory = EventSources.createFactory(httpClient)
        val outcome = CompletableDeferred<ConnectOutcome>()
        // The connection must stay open for its full lifetime; completing the
        // outcome on the first frame would cancel the stream after every event
        // and turn the client into a tight reconnect loop.
        val receivedData = java.util.concurrent.atomic.AtomicBoolean(false)

        val listener = object : EventSourceListener() {
            override fun onOpen(eventSource: EventSource, response: Response) {
                activeSource = eventSource
            }

            override fun onEvent(
                eventSource: EventSource,
                id: String?,
                type: String?,
                data: String,
            ) {
                receivedData.set(true)
                scope.launch {
                    try {
                        dispatch(data)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        try {
                            sink.pullAll(force = false)
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                        }
                    }
                }
            }

            override fun onClosed(eventSource: EventSource) {
                if (!outcome.isCompleted) {
                    outcome.complete(
                        if (receivedData.get()) ConnectOutcome.RECEIVED
                        else ConnectOutcome.CLOSED_BY_SERVER,
                    )
                }
            }

            override fun onFailure(
                eventSource: EventSource,
                t: Throwable?,
                response: Response?,
            ) {
                if (outcome.isCompleted) return
                outcome.complete(
                    when {
                        response?.code == 401 -> ConnectOutcome.UNAUTHORIZED
                        receivedData.get() -> ConnectOutcome.RECEIVED
                        else -> ConnectOutcome.FAILED
                    },
                )
            }
        }

        val source = factory.newEventSource(request, listener)
        activeSource = source
        return try {
            outcome.await()
        } finally {
            source.cancel()
            activeSource = null
        }
    }

    private suspend fun dispatch(rawData: String) {
        val payload = try {
            gson.fromJson(rawData, JsonObject::class.java) ?: return
        } catch (_: Throwable) {
            return
        }
        val type = payload.get("type")?.asString ?: return
        val invalidation = payload.getAsJsonObject("payload")
        if (invalidation?.get("action")?.asString == "invalidate" && type in listOf(TYPE_COMMENT_UPSERTED, TYPE_COMMENT_DELETED, TYPE_REACTION_CHANGED)) {
            invalidation.get("event_id")?.asString?.let { sink.reloadEventDiscussion(it) }
            return
        }
        when (type) {
            TYPE_CONNECTED -> sink.pullAll(force = false)
            TYPE_CALENDAR_EVENT_UPDATED ->
                handleEventPayload(payload.getAsJsonObject("payload"))
            TYPE_TASK_UPDATED ->
                handleTaskPayload(payload.getAsJsonObject("payload"))
            TYPE_NOTIFICATION_CREATED ->
                handleNotificationPayload(payload.getAsJsonObject("payload"))
            TYPE_MEMBERSHIP_CHANGED -> sink.applyRemoteMembershipChange()
            TYPE_CALENDAR_UPDATED,
            TYPE_CALENDAR_UPSERTED ->
                handleCalendarPayload(payload.getAsJsonObject("payload"))
            TYPE_CALENDAR_DELETED ->
                handleCalendarDeletePayload(payload.getAsJsonObject("payload"))
            TYPE_COMMENT_UPSERTED ->
                handleCommentUpsertPayload(payload.getAsJsonObject("payload"))
            TYPE_COMMENT_DELETED ->
                handleCommentDeletePayload(payload.getAsJsonObject("payload"))
            TYPE_REACTION_CHANGED ->
                handleReactionChangedPayload(payload.getAsJsonObject("payload"))
            else -> runCatching { sink.pullAll(force = false) }
        }
    }

    private suspend fun handleEventPayload(payload: JsonObject?) {
        if (payload == null) return
        if (payload.get("action")?.asString == "invalidate") {
            sink.pullAll(force = false)
            return
        }
        if (payload.get("action")?.asString == "deleted") {
            val id = payload.get("event_id")?.asString ?: return
            sink.applyRemoteEventDelete(id)
            return
        }
        val eventNode = payload.getAsJsonObject("event") ?: return
        val dto = runCatching { gson.fromJson(eventNode, EventDto::class.java) }.getOrNull()
            ?: return
        sink.applyRemoteEvent(dto)
    }

    private suspend fun handleTaskPayload(payload: JsonObject?) {
        if (payload == null) return
        if (payload.get("action")?.asString == "invalidate") {
            sink.pullAll(force = false)
            return
        }
        if (payload.get("action")?.asString == "deleted") {
            val id = payload.get("task_id")?.asString ?: return
            sink.applyRemoteTaskDelete(id)
            return
        }
        val taskNode = payload.getAsJsonObject("task") ?: return
        val dto = runCatching { gson.fromJson(taskNode, TaskDto::class.java) }.getOrNull()
            ?: return
        sink.applyRemoteTask(dto)
    }

    private suspend fun handleCalendarPayload(payload: JsonObject?) {
        if (payload == null) return
        val calNode = payload.getAsJsonObject("calendar") ?: return
        val dto = runCatching { gson.fromJson(calNode, CalendarDto::class.java) }.getOrNull()
            ?: return
        sink.applyRemoteCalendar(dto)
    }

    private suspend fun handleCalendarDeletePayload(payload: JsonObject?) {
        if (payload == null) return
        val id = payload.get("calendar_id")?.asString ?: return
        sink.applyRemoteCalendarDelete(id)
    }

    private suspend fun handleNotificationPayload(payload: JsonObject?) {
        if (payload == null || payload.get("action")?.asString == "invalidate") {
            sink.pullAll(force = false)
            return
        }
        val dto = runCatching { gson.fromJson(payload, NotificationDto::class.java) }.getOrNull()
        if (dto != null && dto.id.isNotBlank()) {
            sink.applyRemoteNotification(dto)
        } else {
            runCatching { sink.pullAll(force = false) }
        }
    }

    private suspend fun handleCommentUpsertPayload(payload: JsonObject?) {
        if (payload == null) return
        val commentNode = payload.getAsJsonObject("comment") ?: return
        val dto = runCatching { gson.fromJson(commentNode, EventCommentDto::class.java) }.getOrNull()
            ?: return
        val eventId = payload.get("event_id")?.asString ?: dto.eventId
        sink.applyRemoteCommentUpsert(eventId, dto)
    }

    private suspend fun handleCommentDeletePayload(payload: JsonObject?) {
        if (payload == null) return
        val eventId = payload.get("event_id")?.asString ?: return
        val commentId = payload.get("comment_id")?.asString ?: return
        sink.applyRemoteCommentDelete(eventId, commentId)
    }

    private suspend fun handleReactionChangedPayload(payload: JsonObject?) {
        if (payload == null) return
        val eventId = payload.get("eventId")?.asString ?: return
        val aggregateNode = payload.getAsJsonArray("aggregate") ?: return
        val list = aggregateNode.mapNotNull { element ->
            runCatching { gson.fromJson(element, EventReactionAggregateDto::class.java) }.getOrNull()
        }
        sink.applyRemoteReactionChanged(eventId, list)
    }

    private enum class ConnectOutcome { RECEIVED, UNAUTHORIZED, FAILED, CLOSED_BY_SERVER }

    data class SseConfig(val baseUrl: String, val accessToken: String?)

    companion object {
        const val TYPE_REACTION_CHANGED = "reaction.changed"
        const val DEFAULT_BASE_URL = "http://127.0.0.1/"

        const val TYPE_CONNECTED = "connected"
        const val TYPE_CALENDAR_EVENT_UPDATED = "calendar_event_updated"
        const val TYPE_TASK_UPDATED = "task_updated"
        const val TYPE_NOTIFICATION_CREATED = "notification_created"
        const val TYPE_MEMBERSHIP_CHANGED = "membership_changed"
        const val TYPE_CALENDAR_UPDATED = "calendar_updated"
        const val TYPE_CALENDAR_UPSERTED = "calendar_upserted"
        const val TYPE_CALENDAR_DELETED = "calendar_deleted"
        const val TYPE_COMMENT_UPSERTED = "comment.upserted"
        const val TYPE_COMMENT_DELETED = "comment.deleted"

        /** Test factory that lets unit tests inject a fake sink, a custom
         *  scope, and a deterministic backoff function. */
        internal fun forTest(
            sink: SseRemoteSink,
            httpClient: OkHttpClient,
            scope: CoroutineScope,
            backoff: (Int) -> Long = { 0L },
        ): SseSyncClient = SseSyncClient(sink, httpClient, scope, backoff)
    }
}
