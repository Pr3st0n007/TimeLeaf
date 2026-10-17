package com.timeleaf.data.repository

import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.network.createApiClient
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Integration tests for [CalendarMembersRepository] against a [MockWebServer].
 * Covers the happy path, owner-only 403, and validation error mapping.
 */
class CalendarMembersRepositoryTest {

    private lateinit var server: MockWebServer
    private lateinit var api: TimeLeafApi
    private lateinit var repository: CalendarMembersRepository

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        api = createApiClient(server.url("/").toString()) { "test-token" }
        repository = CalendarMembersRepository(api)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `listMembers returns members on 200`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"data":{"calendar":{"id":"c1","owner_id":"u1","name":"Familie","color":"#2E6F40","description":null,"is_default":true,"created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z"},"members":[{"id":"m1","calendar_id":"c1","user_id":"u1","role":"owner","invited_at":"2026-01-01T00:00:00Z","accepted_at":"2026-01-01T00:00:00Z","display_name":"Anna","email":"a@b.de","avatar_url":null}]},"error":null}"""
            )
        )
        val r = repository.listMembers("c1")
        assertTrue(r is MembersResult.Success)
        val success = r as MembersResult.Success
        assertEquals(1, success.members.size)
        assertEquals("owner", success.members[0].role)
    }

    @Test
    fun `updateRole maps 403 to Failure with FORBIDDEN`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(403).setBody(
                """{"data":null,"error":{"code":"FORBIDDEN","message":"Only owners can update member roles"}}"""
            )
        )
        val r = repository.updateRole("c1", "m2", "owner")
        assertTrue(r is MemberMutationResult.Failure)
        assertEquals("FORBIDDEN", (r as MemberMutationResult.Failure).code)
    }

    @Test
    fun `updateRole returns Success on 200`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"data":{"id":"m2","calendar_id":"c1","user_id":"u2","role":"owner","invited_at":"2026-01-01T00:00:00Z","accepted_at":"2026-01-02T00:00:00Z","display_name":"Bob","email":"b@b.de","avatar_url":null},"error":null}"""
            )
        )
        val r = repository.updateRole("c1", "m2", "owner")
        assertEquals(MemberMutationResult.Success, r)
    }

    @Test
    fun `removeMember treats empty 204 body as success`() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        val r = repository.removeMember("c1", "m2")
        assertEquals(MemberMutationResult.Success, r)
    }

    @Test
    fun `updateCalendar maps validation error to Failure`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(400).setBody(
                """{"data":null,"error":{"code":"VALIDATION_ERROR","message":"Validation failed"}}"""
            )
        )
        val r = repository.updateCalendar("c1", description = "x", defaultDurationMinutes = 99999, defaultStartHour = null)
        assertTrue(r is CalendarUpdateResult.Failure)
        assertEquals("VALIDATION_ERROR", (r as CalendarUpdateResult.Failure).code)
    }

    @Test
    fun `updateCalendar without any changes does not call network`() = runTest {
        val r = repository.updateCalendar("c1", description = null, defaultDurationMinutes = null, defaultStartHour = null)
        assertTrue(r is CalendarUpdateResult.Failure)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `group roles use group membership endpoints and admin vocabulary`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":{"message":"Membership updated"},"error":null}"""))
        assertEquals(MemberMutationResult.Success, repository.updateRole("calendar", "member", "owner", "group"))
        val request = server.takeRequest()
        assertEquals("/api/v1/groups/group/members/member", request.path)
        assertEquals("PATCH", request.method)
        assertEquals("""{"role":"admin"}""", request.body.readUtf8())
    }

    @Test
    fun `personal calendar leave does not call the owner-only removal route`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":{"message":"Left"},"error":null}"""))
        assertEquals(MemberMutationResult.Success, repository.leaveCalendar("calendar"))
        val request = server.takeRequest()
        assertEquals("/api/v1/calendars/calendar/members/me", request.path)
        assertEquals("DELETE", request.method)
    }

    @Test
    fun `calendar edits send the selected visibility default`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"data":{"id":"calendar"},"error":null}"""))
        assertTrue(repository.updateCalendar("calendar", null, null, null, "busy") is CalendarUpdateResult.Success)
        val body = com.google.gson.JsonParser.parseString(server.takeRequest().body.readUtf8()).asJsonObject
        assertEquals("busy", body.get("default_visibility").asString)
    }
}
