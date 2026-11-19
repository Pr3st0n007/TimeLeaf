package com.timeleaf.data.repository

import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.network.createApiClient
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class InvitesRepositoryTest {

    private lateinit var server: MockWebServer
    private lateinit var api: TimeLeafApi
    private lateinit var repository: InvitesRepository

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        api = createApiClient(server.url("/").toString()) { "test-token" }
        repository = InvitesRepository(api)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `isValidUsername accepts backend-compatible account names`() {
        assertTrue(repository.isValidUsername("alice"))
        assertTrue(repository.isValidUsername("a.b_c-123"))
    }

    @Test
    fun `isValidUsername rejects email addresses and invalid lengths`() {
        assertFalse(repository.isValidUsername(""))
        assertFalse(repository.isValidUsername("ab"))
        assertFalse(repository.isValidUsername("a@b.de"))
        assertFalse(repository.isValidUsername("a".repeat(41)))
    }

    @Test
    fun `sendInvite short-circuits on invalid username without network`() = runTest {
        val r = repository.sendInvite("c1", "@")
        assertEquals(InviteSendResult.InvalidUsername, r)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `sendInvite returns Success on 201`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(201).setBody(
                """{"data":{"id":"m9","calendar_id":"c1","user_id":"u9","role":"member","invited_at":"2026-01-01T00:00:00Z","accepted_at":null,"display_name":null,"email":"new@x.de","avatar_url":null},"error":null}"""
            )
        )
        val r = repository.sendInvite("c1", "new-user")
        assertTrue(r is InviteSendResult.Success)
        val sent = com.google.gson.JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertEquals("new-user", sent.get("username").asString)
        assertFalse(sent.has("email"))
    }

    @Test
    fun `sendInvite maps 409 CONFLICT to Failure`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(409).setBody(
                """{"data":null,"error":{"code":"CONFLICT","message":"User already invited or member"}}"""
            )
        )
        val r = repository.sendInvite("c1", "duplicate-user")
        assertTrue(r is InviteSendResult.Failure)
        assertEquals("CONFLICT", (r as InviteSendResult.Failure).code)
    }

    @Test
    fun `sendInvite maps 404 RESOURCE_NOT_FOUND to Failure`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(404).setBody(
                """{"data":null,"error":{"code":"RESOURCE_NOT_FOUND","message":"User not found"}}"""
            )
        )
        val r = repository.sendInvite("c1", "unknown-user")
        assertTrue(r is InviteSendResult.Failure)
        assertEquals("RESOURCE_NOT_FOUND", (r as InviteSendResult.Failure).code)
    }

    @Test
    fun `listPending returns parsed items`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"data":{"items":[{"id":"m1","calendar_id":"c1","user_id":"u1","role":"member","invited_at":"2026-01-01T00:00:00Z","accepted_at":null,"display_name":"Anna","email":"a@x.de","avatar_url":null,"calendar_name":"Familie","calendar_color":"#2E6F40"}]},"error":null}"""
            )
        )
        val r = repository.listPending()
        assertTrue(r is InvitesListResult.Success)
        assertEquals(1, (r as InvitesListResult.Success).invites.size)
    }

    @Test
    fun `respond accept returns Success on 200`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"data":{"id":"m1","calendar_id":"c1","user_id":"u1","role":"member","invited_at":"2026-01-01T00:00:00Z","accepted_at":"2026-01-02T00:00:00Z","display_name":null,"email":null,"avatar_url":null},"error":null}"""
            )
        )
        val r = repository.respond("c1", "m1", accept = true)
        assertEquals(InviteRespondResult.Success, r)
    }

    @Test
    fun `respond reports an error even when response also contains data`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"data":{"id":"m1","calendar_id":"c1","user_id":"u1","role":"member","invited_at":"2026-01-01T00:00:00Z","accepted_at":null,"display_name":null,"email":null,"avatar_url":null},"error":{"code":"FORBIDDEN","message":"Denied"}}"""
            )
        )
        assertEquals(InviteRespondResult.Failure("FORBIDDEN"), repository.respond("c1", "m1", accept = true))
    }
}
