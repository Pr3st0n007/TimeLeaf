package com.timeleaf.data.network

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertTrue
import org.junit.Test

class BackendCompatibilityTest {
    @Test
    fun `profile and group mutations use wrapped modern contracts`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val api = createApiClient(server.url("/").toString()) { null }
            server.enqueue(MockResponse().setBody("""{"data":{"id":"person","display_name":"Renamed","user_id":null,"can_manage":true},"error":null}"""))
            org.junit.Assert.assertEquals("Renamed", api.renamePerson("person", mapOf("display_name" to "Renamed")).data?.display_name)
            val profileRequest = server.takeRequest()
            org.junit.Assert.assertEquals("PATCH", profileRequest.method)
            org.junit.Assert.assertEquals("/api/v1/people/person", profileRequest.path)
            org.junit.Assert.assertEquals("{\"display_name\":\"Renamed\"}", profileRequest.body.readUtf8())
            server.enqueue(MockResponse().setBody("""{"data":{"deleted":true},"error":null}"""))
            org.junit.Assert.assertEquals(true, api.deletePerson("person").data?.get("deleted"))
            org.junit.Assert.assertEquals("DELETE", server.takeRequest().method)
            server.enqueue(MockResponse().setBody("""{"data":{"id":"group","name":"Family","role":"admin","accepted_at":"now"},"error":null}"""))
            org.junit.Assert.assertEquals("Family", api.renameGroup("group", mapOf("name" to "Family")).data?.name)
            val groupRequest = server.takeRequest()
            org.junit.Assert.assertEquals("PATCH", groupRequest.method)
            org.junit.Assert.assertEquals("/api/v1/groups/group", groupRequest.path)
            org.junit.Assert.assertEquals("{\"name\":\"Family\"}", groupRequest.body.readUtf8())
            server.enqueue(MockResponse().setBody("""{"data":{"deleted":true},"error":null}"""))
            org.junit.Assert.assertEquals(true, api.deleteGroup("group").data?.get("deleted"))
            org.junit.Assert.assertEquals("DELETE", server.takeRequest().method)
            server.enqueue(MockResponse().setBody("""{"data":{"released":true},"error":null}"""))
            org.junit.Assert.assertEquals(true, api.releasePerson("person").data?.get("released"))
            val releaseRequest = server.takeRequest()
            org.junit.Assert.assertEquals("POST", releaseRequest.method)
            org.junit.Assert.assertEquals("/api/v1/people/person/release", releaseRequest.path)
        } finally {
            server.shutdown()
        }
    }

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