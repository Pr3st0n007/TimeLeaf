package com.timeleaf.data.network

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiDtoJsonContractTest {
    private val gson = Gson()

    @Test
    fun `request properties keep snake case names and omit null optionals`() {
        val json = gson.toJson(
            UpdateUserRequest(
                displayName = "Ada",
                defaultEventCalendarId = "calendar",
            ),
        )

        assertEquals(
            """{"display_name":"Ada","default_event_calendar_id":"calendar"}""",
            json,
        )
        assertEquals("{}", gson.toJson(UpdateUserRequest()))
    }

    @Test
    fun `response properties keep snake case names and nullable defaults`() {
        val json = """{
            "id":"user",
            "username":"ada",
            "email":null,
            "display_name":"Ada",
            "is_admin":false,
            "avatar_url":null,
            "timezone":"UTC",
            "use_browser_timezone":true,
            "default_event_calendar_id":"calendar",
            "created_at":"2026-11-14T00:00:00Z",
            "updated_at":"2026-11-14T00:00:00Z"
        }"""

        val user = gson.fromJson(json, UserDto::class.java)

        assertEquals("Ada", user.displayName)
        assertTrue(user.useBrowserTimezone)
        assertEquals("calendar", user.defaultEventCalendarId)
        assertNull(user.defaultTaskCalendarId)
        assertEquals(user, gson.fromJson(gson.toJson(user), UserDto::class.java))
    }

    @Test
    fun `auth token DTOs preserve snake case wire names`() {
        val requestJson = gson.toJson(RefreshRequest(refreshToken = "refresh"))
        val response = gson.fromJson(
            """{"access_token":"access","expires_in":900,"refresh_token":"rotated"}""",
            TokenResponse::class.java,
        )

        assertEquals("""{"refresh_token":"refresh"}""", requestJson)
        assertEquals("access", response.accessToken)
        assertEquals(900, response.expiresIn)
        assertEquals("rotated", response.refreshToken)
    }
}
