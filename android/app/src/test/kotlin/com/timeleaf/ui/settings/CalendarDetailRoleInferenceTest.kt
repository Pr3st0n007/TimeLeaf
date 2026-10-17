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
        owner_id = "u1",
        name = "Familie",
        color = "#2E6F40",
        description = null,
        is_default = true,
        default_event_duration_minutes = 60,
        default_event_start_hour = 12,
        created_at = "2026-01-01T00:00:00Z",
        updated_at = "2026-01-01T00:00:00Z",
    )

    private fun member(userId: String, role: String) = CalendarMemberDto(
        id = "m-$userId", calendar_id = "c1", user_id = userId, role = role,
        invited_at = "2026-01-01T00:00:00Z", accepted_at = "2026-01-01T00:00:00Z",
        display_name = userId, email = "$userId@x.de", avatar_url = null,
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
    fun `inferRole falls back to owner_id when user is owner but no membership row was returned yet`() {
        val role = inferCurrentUserRole(calendar, emptyList(), "u1")
        assertEquals("owner", role)
    }

    @Test
    fun `managed and group calendars use the effective server role without a personal owner`() {
        assertEquals("owner", inferCurrentUserRole(calendar.copy(owner_id = null, group_id = "group", role = "owner"), emptyList(), "manager"))
    }

    @Test
    fun `unknown users and pending memberships never inherit owner actions`() {
        assertNull(inferCurrentUserRole(calendar, listOf(member("u1", "owner")), null))
        assertNull(inferCurrentUserRole(calendar.copy(role = "owner"), listOf(member("u1", "owner").copy(accepted_at = null)), "u1"))
    }
}
