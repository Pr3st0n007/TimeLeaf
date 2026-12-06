package com.timeleaf.data.repository

import com.timeleaf.data.network.TimeLeafApi
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import retrofit2.Response

class MemosRepositoryTest {
    @Test
    fun `deleting a calendar memo that is already deleted succeeds`() = runTest {
        val api = mock<TimeLeafApi>()
        whenever(api.deleteMemo("gone")).thenReturn(Response.error(404, "".toResponseBody()))
        whenever(api.deleteMemo("broken")).thenReturn(Response.error(500, "".toResponseBody()))
        val repository = MemosRepository(api)

        repository.delete("gone")

        assertTrue(runCatching { repository.delete("broken") }.isFailure)
    }
}
