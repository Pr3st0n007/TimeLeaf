package com.timeleaf.ui.settings

import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.network.CalendarMemberDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pure-logic tests for [CalendarDetailViewModel.inferRole]. We test the
 * derivation function directly rather than constructing the full view model,
 * because the role inference is the only piece of business logic that drives
 * the action-visibility gate in the UI.
 */
class CalendarDetailRoleInferenceTest {

    private val calendar = CalendarDto(
        id = "c1",
        ownerId = "u1",
        name = "Familie",
        color = "#2E6F40",
        description = null,
        isDefault = true,
        defaultEventDurationMinutes = 60,
        defaultEventStartHour = 12,
        createdAt = "2026-01-01T00:00:00Z",
        updatedAt = "2026-01-01T00:00:00Z",
    )

    private fun member(userId: String, role: String) = CalendarMemberDto(
        id = "m-$userId", calendarId = "c1", userId = userId, role = role,
        invitedAt = "2026-01-01T00:00:00Z", acceptedAt = "2026-01-01T00:00:00Z",
        displayName = userId, email = "$userId@x.de", avatarUrl = null,
    )

    @Test
    fun `inferRole returns owner when current user matches owner row`() {
        val role = inferCurrentUserRole(calendar, listOf(member("u1", "owner"), member("u2", "member")), "u1")
        assertEquals("owner", role)
    }

    @Test
    fun `inferRole returns member when current user is non-owner`() {
        val role = inferCurrentUserRole(calendar, listOf(member("u1", "owner"), member("u2", "member")), "u2")
        assertEquals("member", role)
    }

    @Test
    fun `inferRole returns null when user is not in members and not owner`() {
        val role = inferCurrentUserRole(calendar, listOf(member("u1", "owner")), "stranger")
        assertNull(role)
    }

    @Test
    fun `inferRole falls back to ownerId when user is owner but no membership row was returned yet`() {
        val role = inferCurrentUserRole(calendar, emptyList(), "u1")
        assertEquals("owner", role)
    }

    @Test
    fun `managed and group calendars use the effective server role without a personal owner`() {
        assertEquals("owner", inferCurrentUserRole(calendar.copy(ownerId = null, groupId = "group", role = "owner"), emptyList(), "manager"))
    }

    @Test
    fun `unknown users and pending memberships never inherit owner actions`() {
        assertNull(inferCurrentUserRole(calendar, listOf(member("u1", "owner")), null))
        assertNull(inferCurrentUserRole(calendar.copy(role = "owner"), listOf(member("u1", "owner").copy(acceptedAt = null)), "u1"))
    }
}
