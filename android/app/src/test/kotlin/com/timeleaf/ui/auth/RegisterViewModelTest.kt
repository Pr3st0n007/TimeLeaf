package com.timeleaf.ui.auth

import android.content.Context
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.ApiError
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.AuthResponse
import com.timeleaf.data.network.RegisterRequest
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.network.UserDto
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

class RegisterViewModelTest {

    private val api: TimeLeafApi = mockk()
    private val context: Context = mockk(relaxed = true)

    private fun buildViewModel() = RegisterViewModel(api, context)

    private fun sampleAuthResponse() = AuthResponse(
        user = UserDto(
            id = "user-1",
            username = "alice",
            email = "alice@example.com",
            display_name = "Alice",
            avatar_url = null,
            timezone = "UTC",
            use_browser_timezone = false,
            created_at = "2026-01-01T00:00:00Z",
            updated_at = "2026-01-01T00:00:00Z",
        ),
        access_token = "test-access-token",
        expires_in = 900,
        refresh_token = "test-refresh-token",
    )

    private fun httpException(code: Int, body: String = ""): HttpException {
        val responseBody = body.toResponseBody("application/json".toMediaType())
        return HttpException(Response.error<Any>(code, responseBody))
    }

    @Test
    fun `client validation rejects short password without calling api`() = runTest {
        val vm = buildViewModel()
        vm.register(username = "alice", email = "alice@example.com", password = "short", displayName = "Alice")

        val state = vm.state.value
        assertTrue("expected FieldErrors, got $state", state is RegisterUiState.FieldErrors)
        val errors = (state as RegisterUiState.FieldErrors).errors
        assertEquals(RegisterViewModel.ERROR_PASSWORD_TOO_SHORT, errors.password)
        // Ensure API was never invoked
        coVerify(exactly = 0) { api.register(any()) }
    }

    @Test
    fun `client validation rejects invalid email`() = runTest {
        val vm = buildViewModel()
        vm.register(username = "alice", email = "not-an-email", password = "password123", displayName = "Alice")

        val state = vm.state.value
        assertTrue(state is RegisterUiState.FieldErrors)
        val errors = (state as RegisterUiState.FieldErrors).errors
        assertEquals(RegisterViewModel.ERROR_EMAIL_INVALID, errors.email)
        coVerify(exactly = 0) { api.register(any()) }
    }

    @Test
    fun `successful register saves session and returns Success`() = runTest {
        val response = sampleAuthResponse()
        coEvery { api.register(any()) } returns ApiResponse(response, null)
        mockkObject(SessionStore)
        every { SessionStore.saveSession(any(), any(), any(), any(), any(), any()) } returns Unit
        try {
            val vm = buildViewModel()

            val result = vm.performRegister(
                username = "alice",
                email = "alice@example.com",
                password = "password123",
                displayName = "Alice",
            )

            assertEquals(RegisterUiState.Success, result)
            coVerify {
                api.register(RegisterRequest("alice", "alice@example.com", "password123", "Alice"))
            }
            verify {
                SessionStore.saveSession(
                    context = context,
                    accessToken = "test-access-token",
                    displayName = "Alice",
                    email = "alice@example.com",
                    userId = "user-1",
                    refreshToken = "test-refresh-token",
                )
            }
        } finally {
            unmockkObject(SessionStore)
        }
    }

    @Test
    fun `409 conflict maps to username_taken field error`() = runTest {
        coEvery { api.register(any()) } throws httpException(409, "{\"error\":\"conflict\"}")
        mockkObject(SessionStore)
        try {
            val vm = buildViewModel()

            val result = vm.performRegister(
                username = "alice",
                email = "alice@example.com",
                password = "password123",
                displayName = "Alice",
            )

            assertTrue(result is RegisterUiState.FieldErrors)
            val errors = (result as RegisterUiState.FieldErrors).errors
            assertEquals(RegisterViewModel.ERROR_USERNAME_TAKEN, errors.username)
            verify(exactly = 0) {
                SessionStore.saveSession(any(), any(), any(), any(), any(), any())
            }
        } finally {
            unmockkObject(SessionStore)
        }
    }

    @Test
    fun `422 unprocessable maps to field errors`() = runTest {
        coEvery { api.register(any()) } throws httpException(
            422,
            "{\"error\":{\"details\":{\"password\":\"too weak\"}}}",
        )
        val vm = buildViewModel()

        val result = vm.performRegister(
            username = "alice",
            email = "alice@example.com",
            password = "password123",
            displayName = "Alice",
        )

        assertTrue(result is RegisterUiState.FieldErrors)
        val errors = (result as RegisterUiState.FieldErrors).errors
        assertEquals(RegisterViewModel.ERROR_PASSWORD_INVALID, errors.password)
    }

    @Test
    fun `5xx server error maps to generic server message`() = runTest {
        coEvery { api.register(any()) } throws httpException(500)
        val vm = buildViewModel()

        val result = vm.performRegister(
            username = "alice",
            email = "alice@example.com",
            password = "password123",
            displayName = "Alice",
        )

        assertTrue(result is RegisterUiState.Error)
        assertEquals(RegisterViewModel.ERROR_SERVER, (result as RegisterUiState.Error).message)
    }

    @Test
    fun `IOException maps to network error`() = runTest {
        coEvery { api.register(any()) } throws IOException("offline")
        val vm = buildViewModel()

        val result = vm.performRegister(
            username = "alice",
            email = "alice@example.com",
            password = "password123",
            displayName = "Alice",
        )

        assertTrue(result is RegisterUiState.Error)
        assertEquals(RegisterViewModel.ERROR_NETWORK, (result as RegisterUiState.Error).message)
    }

    @Test
    fun `null response data with error returns Error state`() = runTest {
        coEvery { api.register(any()) } returns ApiResponse(
            data = null,
            error = ApiError(code = "VALIDATION", message = "Invalid input", details = null),
        )
        val vm = buildViewModel()

        val result = vm.performRegister(
            username = "alice",
            email = "alice@example.com",
            password = "password123",
            displayName = "Alice",
        )

        assertTrue(result is RegisterUiState.Error)
        assertEquals(RegisterViewModel.ERROR_GENERIC, (result as RegisterUiState.Error).message)
    }
}
