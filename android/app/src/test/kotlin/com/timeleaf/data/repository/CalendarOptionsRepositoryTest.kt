package com.timeleaf.data.repository

import com.google.common.truth.Truth.assertThat
import com.timeleaf.data.db.dao.CalendarDao
import com.timeleaf.data.db.dao.CalendarInviteeDao
import com.timeleaf.data.db.dao.CollaborationDao
import com.timeleaf.data.db.entity.CalendarInviteeEntity
import com.timeleaf.data.network.ApiError
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.PersonDto
import com.timeleaf.data.network.TimeLeafApi
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Test

class CalendarOptionsRepositoryTest {
    private val stored = mutableMapOf<String, List<CalendarInviteeEntity>>()
    private val inviteeDao = mockk<CalendarInviteeDao> {
        coEvery { getForCalendar(any()) } answers { stored[firstArg()].orEmpty() }
        coEvery { replaceForCalendar(any(), any()) } answers { stored[firstArg()] = secondArg() }
    }
    private val api = mockk<TimeLeafApi>()
    private val repository = CalendarOptionsRepository(
        mockk(relaxed = true),
        mockk<CalendarDao>(),
        inviteeDao,
        mockk<CollaborationDao>(relaxed = true),
        mockk<OfflineCollaborationRepository>(),
        api,
    )

    @Test
    fun `priming stores people for every calendar so the editors can offer them offline`() = runTest {
        coEvery { api.getEventInvitees("family") } returns ApiResponse(listOf(person("alex")), null)
        coEvery { api.getEventInvitees("restricted") } returns ApiResponse(null, ApiError("FORBIDDEN", "No access", null))
        coEvery { api.getEventInvitees("work") } returns ApiResponse(listOf(person("morgan")), null)

        repository.primeInvitees(listOf("family", "restricted", "work"))
        repository.primeInvitees(listOf("family", "work"))

        coVerify(exactly = 1) { api.getEventInvitees("family") }
        coVerify(exactly = 1) { api.getEventInvitees("work") }
        coEvery { api.getEventInvitees(any()) } throws IOException("offline")
        val offline = repository.invitees("work")
        assertThat(offline.isCached).isTrue()
        assertThat(offline.values.map { it.id }).containsExactly("morgan")
    }

    @Test
    fun `priming stops at the first connection failure`() = runTest {
        coEvery { api.getEventInvitees(any()) } throws IOException("offline")

        repository.primeInvitees(listOf("family", "work"))

        coVerify(exactly = 1) { api.getEventInvitees(any()) }
        assertThat(stored).isEmpty()
    }

    private fun person(id: String) = PersonDto(id, id, id, true)
}
