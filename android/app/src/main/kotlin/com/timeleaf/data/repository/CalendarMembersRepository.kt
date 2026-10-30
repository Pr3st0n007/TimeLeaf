package com.timeleaf.data.repository

import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import com.timeleaf.data.network.ApiError
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.CalendarDto
import com.timeleaf.data.network.CalendarMemberDto
import com.timeleaf.data.network.TimeLeafApi
import retrofit2.HttpException
import javax.inject.Inject
import javax.inject.Singleton

private val errorGson = Gson()

/**
 * Parses a raw `{"data":null,"error":{"code","message"}}` error body, falling
 * back to a code derived from the HTTP status when the body is missing/garbled.
 */
internal fun parseErrorBody(raw: String?, httpCode: Int): ApiError {
    if (!raw.isNullOrBlank()) {
        try {
            val parsed = errorGson.fromJson(raw, ApiResponse::class.java) as? ApiResponse<*>
            val err = parsed?.error
            if (err != null) return err
        } catch (_: JsonSyntaxException) {
            // fall through
        }
    }
    val fallback = when (httpCode) {
        400 -> "VALIDATION_ERROR"
        401 -> "UNAUTHORIZED"
        403 -> "FORBIDDEN"
        404 -> "RESOURCE_NOT_FOUND"
        409 -> "CONFLICT"
        else -> "HTTP_$httpCode"
    }
    return ApiError(fallback, "HTTP $httpCode", null)
}

/**
 * Parses an [HttpException]'s errorBody as `{"data":null,"error":{"code","message"}}`.
 * Falls back to a generic code derived from the HTTP status when the body is
 * missing or non-JSON.
 */
internal fun HttpException.toApiError(): ApiError {
    val raw = try { response()?.errorBody()?.string() } catch (_: Throwable) { null }
    return parseErrorBody(raw, code())
}

/**
 * Result of a members API call. Either [Success] with the calendar + members
 * snapshot, or [Failure] with a structured error code/message.
 */
sealed class MembersResult {
    data class Success(val calendar: CalendarDto, val members: List<CalendarMemberDto>) : MembersResult()
    data class Failure(val code: String, val message: String) : MembersResult()
}

sealed class MemberMutationResult {
    object Success : MemberMutationResult()
    data class Failure(val code: String, val message: String) : MemberMutationResult()
}

sealed class CalendarUpdateResult {
    data class Success(val calendar: CalendarDto) : CalendarUpdateResult()
    data class Failure(val code: String, val message: String) : CalendarUpdateResult()
}

/**
 * Network-backed repository for calendar membership operations.
 *
 * Online-only by design: membership changes affect cross-device authorization
 * and must reach the server before being reflected to other members. Errors
 * are mapped to [MemberMutationResult.Failure] so the UI can show targeted
 * messages (e.g. 403 when the current user is not the owner).
 */
@Singleton
class CalendarMembersRepository @Inject constructor(
    private val api: TimeLeafApi,
) {
    suspend fun listMembers(calendarId: String): MembersResult {
        return try {
            val response = api.getCalendarMembers(calendarId)
            val data = response.data
            when {
                data != null -> MembersResult.Success(data.calendar, data.members)
                else -> MembersResult.Failure(
                    response.error.code(),
                    response.error.messageOrDefault(),
                )
            }
        } catch (e: HttpException) {
            val err = e.toApiError()
            MembersResult.Failure(err.code, err.message)
        } catch (t: Throwable) {
            MembersResult.Failure("NETWORK_ERROR", t.message ?: "Network error")
        }
    }

    suspend fun updateRole(calendarId: String, memberId: String, role: String, groupId: String? = null): MemberMutationResult {
        return try {
            if (groupId != null) {
                val response = api.changeGroupRole(groupId, memberId, mapOf("role" to if (role == "owner") "admin" else "member"))
                return if (response.error == null && response.data != null) MemberMutationResult.Success
                else MemberMutationResult.Failure(response.error.code(), response.error.messageOrDefault())
            }
            val response = api.updateMemberRole(calendarId, memberId, mapOf("role" to role))
            if (response.data != null) MemberMutationResult.Success
            else MemberMutationResult.Failure(response.error.code(), response.error.messageOrDefault())
        } catch (e: HttpException) {
            val err = e.toApiError()
            MemberMutationResult.Failure(err.code, err.message)
        } catch (t: Throwable) {
            MemberMutationResult.Failure("NETWORK_ERROR", t.message ?: "Network error")
        }
    }

    suspend fun removeMember(calendarId: String, memberId: String, groupId: String? = null): MemberMutationResult {
        return try {
            if (groupId != null) {
                val response = api.removeGroupMember(groupId, memberId)
                return if (response.error == null && response.data != null) MemberMutationResult.Success
                else MemberMutationResult.Failure(response.error.code(), response.error.messageOrDefault())
            }
            val response = api.removeMember(calendarId, memberId)
            if (response.isSuccessful) MemberMutationResult.Success
            else {
                val err = parseErrorBody(response.errorBody()?.string(), response.code())
                MemberMutationResult.Failure(err.code, err.message)
            }
        } catch (t: Throwable) {
            MemberMutationResult.Failure("NETWORK_ERROR", t.message ?: "Network error")
        }
    }

    suspend fun updateCalendar(
        calendarId: String,
        description: String?,
        defaultDurationMinutes: Int?,
        defaultStartHour: Int?,
        defaultVisibility: String? = null,
        defaultEventAssignment: String? = null,
        defaultTaskAssignment: String? = null,
        name: String? = null,
        color: String? = null,
    ): CalendarUpdateResult {
        val body = buildMap<String, Any?> {
            if (name != null) put("name", name)
            if (color != null) put("color", color)
            if (description != null) put("description", description)
            if (defaultDurationMinutes != null) put("default_event_duration_minutes", defaultDurationMinutes)
            if (defaultStartHour != null) put("default_event_start_hour", defaultStartHour)
            if (defaultVisibility != null) put("default_visibility", defaultVisibility)
            if (defaultEventAssignment != null) put("default_event_assignment", defaultEventAssignment)
            if (defaultTaskAssignment != null) put("default_task_assignment", defaultTaskAssignment)
        }
        if (body.isEmpty()) {
            return CalendarUpdateResult.Failure("VALIDATION_ERROR", "No changes")
        }
        return try {
            val response = api.updateCalendar(calendarId, body)
            response.data?.let { CalendarUpdateResult.Success(it) }
                ?: CalendarUpdateResult.Failure(response.error.code(), response.error.messageOrDefault())
        } catch (e: HttpException) {
            val err = e.toApiError()
            CalendarUpdateResult.Failure(err.code, err.message)
        } catch (t: Throwable) {
            CalendarUpdateResult.Failure("NETWORK_ERROR", t.message ?: "Network error")
        }
    }

    suspend fun deleteCalendar(calendarId: String): MemberMutationResult {
        return try {
            val response = api.deleteCalendar(calendarId)
            if (response.isSuccessful) MemberMutationResult.Success
            else {
                val err = parseErrorBody(response.errorBody()?.string(), response.code())
                MemberMutationResult.Failure(err.code, err.message)
            }
        } catch (t: Throwable) {
            MemberMutationResult.Failure("NETWORK_ERROR", t.message ?: "Network error")
        }
    }

    suspend fun leaveCalendar(calendarId: String): MemberMutationResult = try {
        val response = api.leaveCalendar(calendarId)
        if (response.error == null && response.data != null) MemberMutationResult.Success
        else MemberMutationResult.Failure(response.error.code(), response.error.messageOrDefault())
    } catch (failure: HttpException) {
        val error = failure.toApiError()
        MemberMutationResult.Failure(error.code, error.message)
    } catch (failure: Exception) {
        MemberMutationResult.Failure("NETWORK_ERROR", failure.message ?: "Network error")
    }
}

internal fun ApiError?.code(): String = this?.code ?: "UNKNOWN_ERROR"
internal fun ApiError?.messageOrDefault(): String = this?.message ?: "Unknown error"
