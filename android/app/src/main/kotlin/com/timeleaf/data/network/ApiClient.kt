package com.timeleaf.data.network

import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.*
import kotlin.jvm.JvmSuppressWildcards

data class ApiResponse<T>(
    val data: T?,
    val error: ApiError?
)

data class ApiError(
    val code: String,
    val message: String,
    val details: Map<String, Any>?
)

data class LoginRequest(val email: String, val password: String)
data class RegisterRequest(val email: String, val password: String, val display_name: String)
data class AuthResponse(val user: UserDto, val access_token: String, val expires_in: Int)
data class TokenResponse(val access_token: String, val expires_in: Int)

data class UserDto(
    val id: String,
    val email: String,
    val display_name: String,
    val avatar_url: String?,
    val timezone: String,
    val use_browser_timezone: Boolean = false,
    val created_at: String,
    val updated_at: String,
)

data class EventDto(
    val id: String,
    val calendar_id: String,
    val created_by: String,
    val title: String,
    val description: String?,
    val start_at: String,
    val end_at: String,
    val all_day: Boolean,
    val location: String?,
    val recurrence_rule: String?,
    val status: String,
    val version: Int,
    val created_at: String,
    val updated_at: String,
)

data class TaskDto(
    val id: String,
    val calendar_id: String?,
    val created_by: String,
    val assigned_to: String?,
    val title: String,
    val description: String?,
    val priority: String,
    val due_date: String?,
    val status: String,
    val version: Int,
    val created_at: String,
    val updated_at: String,
)

data class CalendarDto(
    val id: String,
    val owner_id: String,
    val name: String,
    val color: String,
    val description: String?,
    val is_default: Boolean,
    val default_event_duration_minutes: Int? = null,
    val default_event_start_hour: Int? = null,
    val created_at: String,
    val updated_at: String,
)

data class CalendarMemberDto(
    val id: String,
    val calendar_id: String,
    val user_id: String,
    val role: String,
    val invited_at: String,
    val accepted_at: String?,
    val display_name: String?,
    val email: String?,
    val avatar_url: String?,
)

data class PendingInviteDto(
    val id: String,
    val calendar_id: String,
    val user_id: String,
    val role: String,
    val invited_at: String,
    val accepted_at: String?,
    val display_name: String?,
    val email: String?,
    val avatar_url: String?,
    val calendar_name: String,
    val calendar_color: String,
)

data class MembersResponse(
    val calendar: CalendarDto,
    val members: List<CalendarMemberDto>,
)

data class PendingInvitesResponse(val items: List<PendingInviteDto>)

interface TimeLeafApi {
    @POST("api/v1/auth/register")
    suspend fun register(@Body request: RegisterRequest): ApiResponse<AuthResponse>

    @POST("api/v1/auth/login")
    suspend fun login(@Body request: LoginRequest): ApiResponse<AuthResponse>

    @POST("api/v1/auth/refresh")
    suspend fun refresh(): ApiResponse<TokenResponse>

    @POST("api/v1/auth/logout")
    suspend fun logout(): ApiResponse<Map<String, String>>

    @GET("api/v1/auth/me")
    suspend fun getMe(): ApiResponse<UserDto>

    @PATCH("api/v1/users/me")
        suspend fun updateMe(@Body changes: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<UserDto>

    @GET("api/v1/calendars")
    suspend fun getCalendars(): ApiResponse<List<CalendarDto>>

    @POST("api/v1/calendars")
        suspend fun createCalendar(@Body calendar: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<CalendarDto>

    @PATCH("api/v1/calendars/{id}")
    suspend fun updateCalendar(
        @Path("id") id: String,
           @Body changes: Map<String, @JvmSuppressWildcards Any?>,
    ): ApiResponse<CalendarDto>

    @DELETE("api/v1/calendars/{id}")
    suspend fun deleteCalendar(@Path("id") id: String): ApiResponse<Map<String, String>>

    @GET("api/v1/events")
    suspend fun getEvents(
        @Query("calendar_id") calendarId: String,
        @Query("start") start: String,
        @Query("end") end: String,
    ): ApiResponse<List<EventDto>>

    @POST("api/v1/events")
        suspend fun createEvent(@Body event: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<EventDto>

    @PATCH("api/v1/events/{id}")
    suspend fun updateEvent(
        @Path("id") id: String,
        @Query("scope") scope: String = "this",
           @Body changes: Map<String, @JvmSuppressWildcards Any?>,
    ): ApiResponse<EventDto>

    @DELETE("api/v1/events/{id}")
    suspend fun deleteEvent(@Path("id") id: String): ApiResponse<Map<String, String>>

    @GET("api/v1/tasks")
    suspend fun getTasks(
        @Query("status") status: String? = null,
        @Query("assignee") assignee: String? = null,
        @Query("calendar_id") calendarId: String? = null,
        @Query("due") due: String? = null,
    ): ApiResponse<List<TaskDto>>

    @POST("api/v1/tasks")
        suspend fun createTask(@Body task: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<TaskDto>

    @PATCH("api/v1/tasks/{id}")
    suspend fun updateTask(
        @Path("id") id: String,
           @Body changes: Map<String, @JvmSuppressWildcards Any?>,
    ): ApiResponse<TaskDto>

    @DELETE("api/v1/tasks/{id}")
    suspend fun deleteTask(@Path("id") id: String): ApiResponse<Map<String, String>>

    @GET("api/v1/sync/changes")
    suspend fun getChanges(@Query("updated_after") updatedAfter: String): ApiResponse<SyncChanges>

    // Calendar members & invites (T-B2)
    @PATCH("api/v1/calendars/{id}")
    suspend fun updateCalendar(
        @Path("id") id: String,
        @Body changes: @JvmSuppressWildcards Map<String, Any?>,
    ): ApiResponse<CalendarDto>

    @DELETE("api/v1/calendars/{id}")
    suspend fun deleteCalendar(@Path("id") id: String): retrofit2.Response<Unit>

    @GET("api/v1/calendars/{id}/members")
    suspend fun getCalendarMembers(@Path("id") id: String): ApiResponse<MembersResponse>

    @PATCH("api/v1/calendars/{id}/members/{memberId}")
    suspend fun updateMemberRole(
        @Path("id") id: String,
        @Path("memberId") memberId: String,
        @Body body: Map<String, String>,
    ): ApiResponse<CalendarMemberDto>

    @DELETE("api/v1/calendars/{id}/members/{memberId}")
    suspend fun removeMember(
        @Path("id") id: String,
        @Path("memberId") memberId: String,
    ): retrofit2.Response<Unit>

    @POST("api/v1/calendars/{id}/invites")
    suspend fun inviteUser(
        @Path("id") id: String,
        @Body body: Map<String, String>,
    ): ApiResponse<CalendarMemberDto>

    @GET("api/v1/calendars/invites/pending")
    suspend fun getPendingInvites(): ApiResponse<PendingInvitesResponse>

    @PATCH("api/v1/calendars/{id}/invites/{inviteId}")
    suspend fun respondToInvite(
        @Path("id") id: String,
        @Path("inviteId") inviteId: String,
        @Body body: Map<String, String>,
    ): ApiResponse<CalendarMemberDto>
}

data class SyncChanges(
    val events: List<EventDto>,
    val tasks: List<TaskDto>,
    val notifications: List<Any>,
)

fun createApiClient(baseUrl: String, tokenProvider: () -> String?): TimeLeafApi {
    val logging = HttpLoggingInterceptor().apply {
        level = HttpLoggingInterceptor.Level.BODY
    }
    val client = OkHttpClient.Builder()
        .addInterceptor(logging)
        .addInterceptor { chain ->
            val token = tokenProvider()
            val request = if (token != null) {
                chain.request().newBuilder()
                    .header("Authorization", "Bearer $token")
                    .build()
            } else {
                chain.request()
            }
            chain.proceed(request)
        }
        .build()

    return Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(TimeLeafApi::class.java)
}
