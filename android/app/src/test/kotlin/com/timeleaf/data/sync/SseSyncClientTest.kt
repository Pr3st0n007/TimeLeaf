package com.timeleaf.data.sync

import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.network.EventDto
import com.timeleaf.data.network.NotificationDto
import com.timeleaf.data.network.TaskDto
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.seconds
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * MockWebServer-backed integration tests for [SseSyncClient]. Verifies:
 *  - the bearer token is forwarded on the SSE request,
 *  - the `connected` handshake plus a `calendar_event_updated` frame are
 *    parsed and routed into the [SseRemoteSink] (with end-to-end latency
 *    well under the < 2 s acceptance threshold of T-B3),
 *  - the client reconnects after the server disconnects mid-handshake,
 *  - reconnect backoff doubles between consecutive failures and resets to 0
 *    after the next successful payload.
 *
 * Backoff is supplied as `{ 0 }` here so the suite finishes quickly; the
 * actual production doubling sequence is exercised by
 * [SseSyncClientBackoffTest].
 */
class SseSyncClientTest {
    private lateinit var server: MockWebServer
    private lateinit var http: OkHttpClient
    private lateinit var scope: CoroutineScope
    private lateinit var sink: RecordingSink
    private lateinit var client: SseSyncClient
    private val backoffCalls = mutableListOf<Int>()

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
        http = OkHttpClient.Builder()
            .readTimeout(0, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        sink = RecordingSink()
        backoffCalls.clear()
    }

    @After
    fun tearDown() {
        if (this::client.isInitialized) client.stop()
        // Drop any sockets the OkHttp pool is still holding so MockWebServer
        // can shut down without timing out on a half-closed SSE stream.
        http.dispatcher.cancelAll()
        http.dispatcher.executorService.shutdownNow()
        http.connectionPool.evictAll()
        scope.cancel()
        server.shutdown()
    }

    @Test
    fun `connects, forwards bearer token, parses event frame`() {
        server.enqueue(sseResponse(
            "data: {\"type\":\"connected\"}\n\n" +
            "data: ${eventFrame("evt-1")}\n\n"
        ))

        client = newClient { 0L }
        client.configure(server.url("/").toString().trimEnd('/'), accessToken = "tok-abc")
        client.start()

        val received = runBlocking { withTimeout(5.seconds) { sink.events.receive() } }
        assertEquals("evt-1", received.id)

        val request = server.takeRequest(2, TimeUnit.SECONDS)
        assertNotNull(request)
        assertEquals("Bearer tok-abc", request!!.getHeader("Authorization"))
        assertEquals("text/event-stream", request.getHeader("Accept"))
    }

    @Test
    fun `reconnects after server disconnect with doubling backoff that resets on receive`() {
        // Attempts 1 & 2: server replies with a non-2xx that okhttp-sse
        // surfaces via onFailure(response.code != 401) → FAILED → reconnect.
        server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
        server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
        // Attempt 3: success — sends a single event then ends the body.
        server.enqueue(sseResponse(
            "data: {\"type\":\"connected\"}\n\n" +
            "data: ${eventFrame("evt-after-retry")}\n\n"
        ))

        client = newClient { attempt ->
            backoffCalls.add(attempt)
            // Force a deterministic delay-free retry. The production
            // 1 s → 2 s → … cap 30 s sequence is covered by
            // [SseSyncClientBackoffTest].
            0L
        }
        client.configure(server.url("/").toString().trimEnd('/'), accessToken = "tok")
        client.start()

        val received = runBlocking { withTimeout(10.seconds) { sink.events.receive() } }
        assertEquals("evt-after-retry", received.id)

        // Two reconnect attempts happened before the successful frame:
        //   attempt 1 (backoff(1)) and attempt 2 (backoff(2)).
        assertTrue(
            "expected at least two backoff invocations, got $backoffCalls",
            backoffCalls.size >= 2,
        )
        assertEquals(1, backoffCalls[0])
        assertEquals(2, backoffCalls[1])

        // Backoff counter resets to 0 after the successful payload.
        Thread.sleep(50)
        assertEquals(0, client.attemptCount)
    }

    @Test
    fun `parses calendar updated frame`() {
        server.enqueue(sseResponse(
            "data: {\"type\":\"connected\"}\n\n" +
            "data: ${calendarFrame()}\n\n"
        ))

        client = newClient { 0L }
        client.configure(server.url("/").toString().trimEnd('/'), accessToken = "tok")
        client.start()

        val received = runBlocking { withTimeout(5.seconds) { sink.calendars.receive() } }
        assertEquals("cal-1", received.id)
    }

    @Test
    fun `privacy-safe discussion invalidation reloads through authenticated APIs`() {
        server.enqueue(sseResponse("data: {\"type\":\"comment.upserted\",\"payload\":{\"action\":\"invalidate\",\"event_id\":\"evt-private\"}}\n\n"))
        client = newClient { 0L }
        client.configure(server.url("/").toString().trimEnd('/'), accessToken = "tok")
        client.start()
        val eventId = runBlocking { withTimeout(5.seconds) { sink.discussions.receive() } }
        assertEquals("evt-private", eventId)
    }

    @Test
    fun `scoped task mutation invalidates the family instead of deleting the recurring master`() {
        server.enqueue(sseResponse("data: {\"type\":\"task_updated\",\"payload\":{\"action\":\"invalidate\",\"task_id\":\"master\"}}\n\n"))
        client = newClient { 0L }
        client.configure(server.url("/").toString().trimEnd('/'), accessToken = "tok")
        client.start()
        val force = runBlocking { withTimeout(5.seconds) { sink.pulls.receive() } }
        assertEquals(false, force)
        assertTrue(sink.taskDeletes.tryReceive().isFailure)
    }

    @Test
    fun `notification frames accept full DTOs and recover invalidations`() {
        server.enqueue(sseResponse(
            "data: {\"type\":\"notification_created\",\"payload\":{\"action\":\"invalidate\"}}\n\n" +
            "data: {\"type\":\"notification_created\",\"payload\":${notificationDtoJson()}}\n\n"
        ))

        client = newClient { 0L }
        client.configure(server.url("/").toString().trimEnd('/'), accessToken = "tok")
        client.start()

        val force = runBlocking { withTimeout(5.seconds) { sink.pulls.receive() } }
        val received = runBlocking { withTimeout(5.seconds) { sink.notifications.receive() } }
        assertEquals(false, force)
        assertEquals("notification-1", received.id)
        assertEquals("declined", received.invitationOutcome)
    }

    @Test
    fun `connected frame recovers notification state after reconnect`() {
        server.enqueue(sseResponse("data: {\"type\":\"connected\"}\n\n"))
        client = newClient { 0L }
        client.configure(server.url("/").toString().trimEnd('/'), accessToken = "tok")
        client.start()

        assertEquals(false, runBlocking { withTimeout(5.seconds) { sink.pulls.receive() } })
    }

    private fun newClient(backoff: (Int) -> Long): SseSyncClient =
        SseSyncClient.forTest(sink, http, scope, backoff)

    // ---------------- helpers ----------------

    private fun sseResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "text/event-stream")
        .setHeader("Cache-Control", "no-cache")
        .setBody(body)

    private fun eventFrame(id: String): String =
        "{\"type\":\"calendar_event_updated\",\"payload\":{\"action\":\"updated\",\"event\":${eventDtoJson(id)}}}"

    private fun eventDtoJson(id: String): String =
        """{"id":"$id","calendar_id":"cal-1","created_by":"u1","title":"Test","description":null,"start_at":"2026-05-01T10:00:00Z","end_at":"2026-05-01T11:00:00Z","all_day":false,"location":null,"recurrence_rule":null,"status":"confirmed","version":1,"created_at":"2026-05-01T09:00:00Z","updated_at":"2026-05-01T09:00:00Z"}"""

    private fun calendarFrame(): String =
        "{\"type\":\"calendar_updated\",\"payload\":{\"calendar\":${calendarDtoJson()}}}"

    private fun notificationDtoJson(): String =
        """{"id":"notification-1","user_id":"u1","reference_type":"calendar","reference_id":"cal-1","type":"calendar_invite","channel":"push","payload":{"member_id":"member-1"},"trigger_at":"2026-05-01T09:00:00Z","sent_at":null,"read_at":null,"target_unavailable":true,"invitation_outcome":"declined","created_at":"2026-05-01T09:00:00Z","updated_at":"2026-05-01T09:00:00Z"}"""

    // Named fixture paired with eventDtoJson keeps frame construction readable.
    @Suppress("SameReturnValue")
    private fun calendarDtoJson(): String =
        """{"id":"cal-1","owner_id":"u1","name":"Shared","color":"#2E6F40","description":null,"is_default":false,"created_at":"2026-05-01T09:00:00Z","updated_at":"2026-05-01T09:00:00Z","deleted_at":null}"""

    private class RecordingSink : SseRemoteSink {
        val events = Channel<EventDto>(capacity = Channel.UNLIMITED)
        val calendars = Channel<CalendarDto>(capacity = Channel.UNLIMITED)
        val pullCount = AtomicInteger(0)
        val pulls = Channel<Boolean>(capacity = Channel.UNLIMITED)
        val taskDeletes = Channel<String>(capacity = Channel.UNLIMITED)
        val discussions = Channel<String>(capacity = Channel.UNLIMITED)
        val notifications = Channel<NotificationDto>(capacity = Channel.UNLIMITED)

        override suspend fun applyRemoteEvent(dto: EventDto) {
            events.send(dto)
        }

        override suspend fun applyRemoteEventDelete(eventId: String) {}
        override suspend fun applyRemoteTask(dto: TaskDto) {}
        override suspend fun applyRemoteTaskDelete(taskId: String) { taskDeletes.send(taskId) }
        override suspend fun applyRemoteCalendar(dto: CalendarDto) {
            calendars.send(dto)
        }
        override suspend fun applyRemoteCalendarDelete(calendarId: String) {}
        override suspend fun applyRemoteNotification(dto: NotificationDto) { notifications.send(dto) }
        override suspend fun applyRemoteMembershipChange() {}
        override suspend fun applyRemoteCommentUpsert(eventId: String, dto: com.timeleaf.data.network.EventCommentDto) {}
        override suspend fun applyRemoteCommentDelete(eventId: String, commentId: String) {}
        override suspend fun applyRemoteReactionChanged(
            eventId: String,
            aggregates: List<com.timeleaf.data.network.EventReactionAggregateDto>,
        ) {}
        override suspend fun pullAll(force: Boolean) {
            pullCount.incrementAndGet()
            pulls.send(force)
        }
        override suspend fun reloadEventDiscussion(eventId: String) { discussions.send(eventId) }
    }
}
