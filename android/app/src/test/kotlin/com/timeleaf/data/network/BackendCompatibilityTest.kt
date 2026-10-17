package com.timeleaf.data.network

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertTrue
import org.junit.Test

class BackendCompatibilityTest {
    @Test
    fun `missing modern route gives an actionable version mismatch instead of generic 404`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(404).setBody("Not found"))
            val api = createApiClient(server.url("/").toString()) { null }
            val failure = runCatching { api.getPeople() }.exceptionOrNull()
            assertTrue(failure is BackendCompatibilityException)
            assertTrue(failure?.message.orEmpty().contains("Update the TimeLeaf backend"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `an unconfirmed legacy event delta cannot replace an authoritative snapshot`() {
        val changes = SyncChanges(emptyList(), emptyList(), emptyList(), emptyList())
        assertTrue(runCatching { changes.requireEventSnapshot() }.exceptionOrNull() is BackendCompatibilityException)
        changes.copy(event_snapshot = true).requireEventSnapshot()
    }
}