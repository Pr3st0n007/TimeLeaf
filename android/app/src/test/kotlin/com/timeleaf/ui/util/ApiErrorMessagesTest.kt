package com.timeleaf.ui.util

import com.timeleaf.data.network.ApiFailureException
import com.timeleaf.R
import org.junit.Assert.assertEquals
import org.junit.Test

class ApiErrorMessagesTest {
    @Test
    fun `known API codes map to app-owned strings`() {
        assertEquals(R.string.api_error_unauthorized, apiErrorMessageResource("UNAUTHORIZED"))
        assertEquals(R.string.api_error_forbidden, apiErrorMessageResource("FORBIDDEN"))
        assertEquals(R.string.api_error_not_found, apiErrorMessageResource("RESOURCE_NOT_FOUND"))
        assertEquals(R.string.api_error_validation, apiErrorMessageResource("VALIDATION_ERROR"))
        assertEquals(R.string.api_error_conflict, apiErrorMessageResource("CONFLICT"))
        assertEquals(R.string.api_error_rate_limited, apiErrorMessageResource("RATE_LIMITED"))
    }

    @Test
    fun `unknown API codes use generic app-owned copy`() {
        assertEquals(R.string.common_error_generic, apiErrorMessageResource("FUTURE_SERVER_CODE"))
    }

    @Test
    fun `HTTP status codes map to known API categories`() {
        assertEquals("VALIDATION_ERROR", httpStatusApiErrorCode(400))
        assertEquals("VALIDATION_ERROR", httpStatusApiErrorCode(422))
        assertEquals("UNAUTHORIZED", httpStatusApiErrorCode(401))
        assertEquals("FORBIDDEN", httpStatusApiErrorCode(403))
        assertEquals("RESOURCE_NOT_FOUND", httpStatusApiErrorCode(404))
        assertEquals("CONFLICT", httpStatusApiErrorCode(409))
        assertEquals("RATE_LIMITED", httpStatusApiErrorCode(429))
        assertEquals(null, httpStatusApiErrorCode(500))
    }

    @Test
    fun `typed and unknown failures map to safe resources`() {
        assertEquals(R.string.api_error_forbidden, userFacingErrorResource(ApiFailureException("FORBIDDEN")))
        assertEquals(R.string.common_error_generic, userFacingErrorResource(IllegalStateException("private server detail")))
    }
}