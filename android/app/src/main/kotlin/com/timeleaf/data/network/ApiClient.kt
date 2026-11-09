package com.timeleaf.data.network

import okhttp3.OkHttpClient
import okhttp3.MultipartBody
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

class ApiFailureException(val errorCode: String) : RuntimeException()

data class PersonDto(val id: String, val user_id: String?, val display_name: String, val can_manage: Boolean, val can_release: Boolean = false)
data class GroupDto(val id: String, val name: String, val role: String, val accepted_at: String?)
data class GroupMemberDto(val id: String, val person_id: String, val display_name: String, val role: String, val calendar_role: String = "editor", val accepted_at: String?)
data class PersonShareDto(val recipient_id: String, val visibility: String)
data class PersonManagerDto(val manager_id: String, val display_name: String, val can_revoke: Boolean)
data class EventAttendeeDto(
    val id: String,
    val event_id: String,
    val user_id: String,
    val response_status: String? = null,
    val display_name: String? = null,
    val is_optional: Boolean = true,
)
data class EventPermissionDto(val person_id: String, val visibility: String?, val can_edit: Boolean?)

data class LoginRequest(val username: String, val password: String)
data class RegisterRequest(
    val username: String,
    val email: String? = null,
    val password: String,
    val display_name: String,
)
data class AuthResponse(
    val user: UserDto,
    val access_token: String,
    val expires_in: Int,
    val refresh_token: String? = null,
)
data class TokenResponse(
    val access_token: String,
    val expires_in: Int,
    val refresh_token: String? = null,
)
data class RefreshRequest(val refresh_token: String)
data class LogoutRequest(val refresh_token: String)

data class UserDto(
    val id: String,
    val username: String,
    val email: String?,
    val display_name: String,
    val is_admin: Boolean = false,
    val avatar_url: String?,
    val timezone: String,
    val use_browser_timezone: Boolean = false,
    val language: String = "en",
    val date_format: String = "auto",
    val time_format: String = "auto",
    val week_start: Int = 1,
    val default_event_calendar_id: String? = null,
    val default_task_calendar_id: String? = null,
    val default_memo_calendar_id: String? = null,
    val created_at: String,
    val updated_at: String,
)

data class UpdateUserRequest(
    val display_name: String? = null,
    val avatar_url: String? = null,
    val timezone: String? = null,
    val use_browser_timezone: Boolean? = null,
    val language: String? = null,
    val date_format: String? = null,
    val time_format: String? = null,
    val week_start: Int? = null,
    val default_event_calendar_id: String? = null,
    val default_task_calendar_id: String? = null,
    val default_memo_calendar_id: String? = null,
)

// ---- First-run setup / bootstrap -------------------------------------------

data class SetupStatusDto(val needs_setup: Boolean, val allow_self_registration: Boolean = false)

data class BootstrapRequest(
    val username: String,
    val email: String? = null,
    val password: String,
    val display_name: String,
    val timezone: String? = null,
    val language: String? = null,
    val calendar_color: String = "#2E6F40",
    val allow_self_registration: Boolean = false,
)

// ---- Admin -----------------------------------------------------------------

data class AdminSettingsDto(val allow_self_registration: Boolean)
data class AdminSettingsRequest(val allow_self_registration: Boolean)

data class AdminUserDto(
    val id: String,
    val username: String,
    val email: String?,
    val display_name: String,
    val is_admin: Boolean = false,
    val created_at: String,
    val updated_at: String,
)

data class AdminUserListDto(val items: List<AdminUserDto>)

data class AdminCreateUserRequest(
    val username: String,
    val email: String? = null,
    val password: String,
    val display_name: String,
    val timezone: String? = null,
    val language: String? = null,
    val is_admin: Boolean = false,
)

data class AdminResetPasswordRequest(val password: String)

// ---- User search (calendar invites) ----------------------------------------

data class UserSearchItemDto(
    val id: String,
    val username: String,
    val display_name: String,
    val email: String? = null,
    val avatar_url: String? = null,
)

data class UserSearchPageDto(val items: List<UserSearchItemDto>)

/** Body for `POST /events/:id/restore`; null bounds mean "unbounded". */
data class RestoreOccurrencesRequest(val from: String?, val to: String?)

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
    val url: String?,
    val label_color: String?,
    val recurrence_rule: String?,
    val recurrence_until: String?,
    val parent_event_id: String? = null,
    val reminder_offsets: List<Int>?,
    val pinned: Boolean = false,
    val status: String,
    val version: Int,
    val created_at: String,
    val updated_at: String,
    val deleted_at: String? = null,
    val can_edit: Boolean = false,
    val can_manage_permissions: Boolean = false,
    val visibility: String? = null,
    val response_status: String? = null,
    val private_note: String? = null,
    val attendee_group_id: String? = null,
)

data class EventAttachmentDto(
    val id: String,
    val event_id: String,
    val uploaded_by: String,
    val original_name: String,
    val mime_type: String,
    val size_bytes: Long,
    val checksum_sha256: String?,
    val created_at: String,
)

data class TaskDto(
    val id: String,
    val calendar_id: String,
    val created_by: String,
    val assigned_to: String?,
    val assignee_ids: List<String>? = null,
    val title: String,
    val description: String?,
    val priority: String,
    val due_date: String?,
    val status: String,
    val version: Int,
    val created_at: String,
    val updated_at: String,
    val deleted_at: String? = null,
    val recurrence_rule: String? = null,
    val recurrence_until: String? = null,
    val parent_task_id: String? = null,
    val reminder_offsets: List<Int>? = null,
    val next_task: TaskDto? = null,
    val recurrence_series_id: String? = null,
    val occurrence_due_date: String? = null,
    val series_order_date: String? = null,
    val recurrence_exceptions: List<String>? = null,

    val assignee_group_id: String? = null,
)

// ---- Phase 4: task subtasks ------------------------------------------------

data class SubtaskDto(
    val id: String,
    val task_id: String,
    val title: String,
    val is_done: Boolean,
    val position: Int,
    val created_by: String,
    val created_at: String,
    val updated_at: String,
)

typealias SubtasksResponse = List<SubtaskDto>

// ---- Phase 4: task comments ------------------------------------------------

data class TaskCommentDto(
    val id: String,
    val task_id: String,
    val created_by: String,
    val body: String,
    val created_at: String,
    val updated_at: String,
    val deleted_at: String? = null,
    val author_display_name: String? = null,
    val author_avatar_url: String? = null,
)

data class TaskCommentsResponse(val comments: List<TaskCommentDto>, val total: Int)

data class CalendarDto(
    val id: String,
    val owner_id: String?,
    val personal_user_id: String? = null,
    val name: String,
    val color: String,
    val description: String?,
    val is_default: Boolean,
    val default_event_duration_minutes: Int? = null,
    val default_event_start_hour: Int? = null,
    val default_event_assignment: String? = null,
    val default_task_assignment: String? = null,
    val created_at: String,
    val updated_at: String,
    val deleted_at: String? = null,
    val group_id: String? = null,
    val default_visibility: String? = null,
    val role: String? = null,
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
    val username: String? = null,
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

data class NotificationDto(
    val id: String,
    val user_id: String,
    val reference_type: String?,
    val reference_id: String?,
    val type: String,
    val channel: String?,
    val payload: Map<String, Any?>?,
    val trigger_at: String?,
    val sent_at: String?,
    val read_at: String?,
    val created_at: String,
    val updated_at: String?,
)

data class UnreadCountDto(val count: Int)

data class CalendarReminderDefaultsDto(val days_before: Int?, val time_of_day: String, val repeat_minutes: Int?)
data class ReminderSubscriptionDto(val enabled: Boolean, val timezone: String)
data class CalendarReminderSettingsDto(val defaults: CalendarReminderDefaultsDto, val subscription: ReminderSubscriptionDto)
data class EventReminderPreferenceDto(val mode: String, val days_before: Int, val time_of_day: String, val repeat_minutes: Int?)

data class PushDeviceUpsertRequest(val endpoint: String, val instanceId: String)

data class PushDeviceDto(
    val id: String,
    val endpoint: String,
    val instanceId: String,
    val createdAt: String,
    val lastSeenAt: String,
)

// ---- T-D1: event comments ------------------------------------------------

data class EventCommentDto(
    val id: String,
    val event_id: String,
    val author_id: String,
    val body: String,
    val created_at: String,
    val updated_at: String,
    val deleted_at: String?,
)

data class EventCommentPageDto(
    val items: List<EventCommentDto>,
    val next_cursor: String?,
)

data class CreateEventCommentRequest(val body: String)
data class UpdateEventCommentRequest(val body: String)

// ---- T-D2: event reactions -----------------------------------------------

data class EventReactionAggregateDto(
    val emoji: String,
    val count: Int,
    val reactedByMe: Boolean,
    val users: List<String>,
)

data class AddReactionRequest(val emoji: String)
data class ReactionPersonDto(val id: String, val display_name: String)
data class ReactionPeoplePageDto(val people: List<ReactionPersonDto>, val next_cursor: String?)

// ---- T-E2: calendar memos (Keep) -------------------------------------------

data class MemoCommentDto(
    val id: String,
    val memo_id: String,
    val author_id: String,
    val author_name: String,
    val body: String,
    val created_at: String,
    val updated_at: String,
    val deleted_at: String?,
)

data class MemoCommentPageDto(val items: List<MemoCommentDto>, val next_cursor: String?)

data class MemoDto(
    val id: String,
    val calendar_id: String,
    val author_id: String,
    val author_name: String,
    val body: String,
    val created_at: String,
    val updated_at: String,
    val comments_count: Int = 0,
)

data class CreateMemoRequest(val body: String)
data class UpdateMemoRequest(val body: String)

interface TimeLeafApi {
    @POST("api/v1/auth/register")
    suspend fun register(@Body request: RegisterRequest): ApiResponse<AuthResponse>

    @POST("api/v1/auth/login")
    suspend fun login(@Body request: LoginRequest): ApiResponse<AuthResponse>

    @POST("api/v1/auth/refresh")
    suspend fun refresh(@Body request: RefreshRequest): ApiResponse<TokenResponse>

    @POST("api/v1/auth/logout")
    suspend fun logout(@Body request: LogoutRequest): ApiResponse<Map<String, String>>

    @GET("api/v1/auth/me")
    suspend fun getMe(): ApiResponse<UserDto>

    @GET("api/v1/setup/status")
    suspend fun getSetupStatus(): ApiResponse<SetupStatusDto>

    @POST("api/v1/setup/bootstrap")
    suspend fun bootstrap(@Body request: BootstrapRequest): ApiResponse<AuthResponse>

    @GET("api/v1/admin/settings")
    suspend fun getAdminSettings(): ApiResponse<AdminSettingsDto>

    @PATCH("api/v1/admin/settings")
    suspend fun updateAdminSettings(@Body request: AdminSettingsRequest): ApiResponse<AdminSettingsDto>

    @GET("api/v1/admin/users")
    suspend fun getAdminUsers(): ApiResponse<AdminUserListDto>

    @POST("api/v1/admin/users")
    suspend fun createAdminUser(@Body request: AdminCreateUserRequest): ApiResponse<AdminUserDto>

    @POST("api/v1/admin/users/{id}/reset-password")
    suspend fun resetAdminUserPassword(@Path("id") id: String, @Body request: AdminResetPasswordRequest): ApiResponse<Map<String, Boolean>>

    @DELETE("api/v1/admin/users/{id}")
    suspend fun deleteAdminUser(@Path("id") id: String): ApiResponse<Map<String, Boolean>>

    @GET("api/v1/users/search")
    suspend fun searchUsers(@Query("query") query: String): ApiResponse<UserSearchPageDto>

    @GET("api/v1/users/me")
    suspend fun getUsersMe(): ApiResponse<UserDto>

    @PATCH("api/v1/users/me")
    suspend fun updateMe(@Body changes: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<UserDto>

    @PATCH("api/v1/users/me")
    suspend fun updateMe(@Body changes: UpdateUserRequest): ApiResponse<UserDto>

    @GET("api/v1/calendars")
    suspend fun getCalendars(): ApiResponse<List<CalendarDto>>

    @GET("api/v1/people")
    suspend fun getPeople(): ApiResponse<List<PersonDto>>

    @GET("api/v1/events/invitees")
    suspend fun getEventInvitees(@Query("calendar_id") calendarId: String): ApiResponse<List<PersonDto>>

    @POST("api/v1/people")
    suspend fun createPerson(@Body body: Map<String, String>): ApiResponse<PersonDto>

    @PATCH("api/v1/people/{id}")
    suspend fun renamePerson(@Path("id") id: String, @Body body: Map<String, String>): ApiResponse<PersonDto>

    @DELETE("api/v1/people/{id}")
    suspend fun deletePerson(@Path("id") id: String): ApiResponse<Map<String, Boolean>>

    @GET("api/v1/groups")
    suspend fun getGroups(): ApiResponse<List<GroupDto>>

    @POST("api/v1/groups")
    suspend fun createGroup(@Body body: Map<String, String>): ApiResponse<GroupDto>

    @PATCH("api/v1/groups/{id}")
    suspend fun renameGroup(@Path("id") id: String, @Body body: Map<String, String>): ApiResponse<GroupDto>

    @DELETE("api/v1/groups/{id}")
    suspend fun deleteGroup(@Path("id") id: String): ApiResponse<Map<String, Boolean>>

    @GET("api/v1/groups/{id}/members")
    suspend fun getGroupMembers(@Path("id") id: String): ApiResponse<List<GroupMemberDto>>

    @POST("api/v1/groups/{id}/members")
    suspend fun addGroupMember(@Path("id") id: String, @Body body: Map<String, String>): ApiResponse<GroupMemberDto>

    @PATCH("api/v1/groups/{id}/members/{memberId}")
    suspend fun changeGroupRole(@Path("id") id: String, @Path("memberId") memberId: String, @Body body: Map<String, String>): ApiResponse<Map<String, String>>

    @DELETE("api/v1/groups/{id}/members/{memberId}")
    suspend fun removeGroupMember(@Path("id") id: String, @Path("memberId") memberId: String): ApiResponse<Map<String, String>>

    @PATCH("api/v1/groups/{id}/invitation")
    suspend fun respondGroup(@Path("id") id: String, @Body body: Map<String, Boolean>): ApiResponse<Map<String, String>>

    @GET("api/v1/people/{id}/shares")
    suspend fun getPersonShares(@Path("id") id: String): ApiResponse<List<PersonShareDto>>

    @PUT("api/v1/people/{id}/shares")
    suspend fun setPersonShare(@Path("id") id: String, @Body body: Map<String, String>): ApiResponse<PersonShareDto>

    @POST("api/v1/people/{id}/activate")
    suspend fun activatePerson(@Path("id") id: String, @Body body: Map<String, String>): ApiResponse<Map<String, String>>

    @POST("api/v1/people/{id}/release")
    suspend fun releasePerson(@Path("id") id: String): ApiResponse<Map<String, Boolean>>

    @POST("api/v1/people/{id}/managers")
    suspend fun addPersonManager(@Path("id") id: String, @Body body: Map<String, String>): ApiResponse<Map<String, String>>

    @GET("api/v1/people/{id}/managers")
    suspend fun getPersonManagers(@Path("id") id: String): ApiResponse<List<PersonManagerDto>>

    @DELETE("api/v1/people/{id}/managers/{managerId}")
    suspend fun removePersonManager(@Path("id") id: String, @Path("managerId") managerId: String): ApiResponse<Map<String, Boolean>>

    @GET("api/v1/events/people")
    suspend fun getPeopleEvents(@Query("person_ids") personIds: String, @Query("start") start: String,
        @Query("end") end: String, @Query("match") match: String = "any"): ApiResponse<List<EventDto>>

    @GET("api/v1/events/{id}")
    suspend fun getEvent(@Path("id") id: String): ApiResponse<EventDto>

    @GET("api/v1/events/{id}/attendees")
    suspend fun getEventAttendees(@Path("id") id: String): ApiResponse<List<EventAttendeeDto>>

    @POST("api/v1/events/{id}/attendees")
    suspend fun inviteEventPerson(@Path("id") id: String, @Body body: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<EventAttendeeDto>

    @DELETE("api/v1/events/{id}/attendees/{personId}")
    suspend fun removeEventPerson(@Path("id") id: String, @Path("personId") personId: String): ApiResponse<Map<String, Boolean>>

    @PATCH("api/v1/events/{id}/attendees/{personId}")
    suspend fun respondEvent(@Path("id") id: String, @Path("personId") personId: String,
        @Body body: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<EventAttendeeDto>

    @GET("api/v1/events/{id}/permissions")
    suspend fun getEventPermissions(@Path("id") id: String): ApiResponse<List<EventPermissionDto>>

    @PUT("api/v1/events/{id}/permissions")
    suspend fun setEventPermission(@Path("id") id: String, @Body body: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<EventPermissionDto>

    @PUT("api/v1/events/{id}/private-note")
    suspend fun setEventNote(@Path("id") id: String, @Body body: Map<String, String>): ApiResponse<Map<String, String>>

    @POST("api/v1/calendars")
        suspend fun createCalendar(@Body calendar: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<CalendarDto>

    @PATCH("api/v1/calendars/{id}")
    suspend fun updateCalendar(
        @Path("id") id: String,
           @Body changes: Map<String, @JvmSuppressWildcards Any?>,
    ): ApiResponse<CalendarDto>

    @DELETE("api/v1/calendars/{id}")
    suspend fun deleteCalendar(@Path("id") id: String): retrofit2.Response<Unit>

    @GET("api/v1/events")
    suspend fun getEvents(
        @Query("calendar_id") calendarId: String,
        @Query("start") start: String,
        @Query("end") end: String,
    ): ApiResponse<List<EventDto>>

    @GET("api/v1/events/search")
    suspend fun searchEvents(
        @Query("query") query: String,
        @Query("limit") limit: Int = 30,
    ): ApiResponse<List<EventDto>>

    @POST("api/v1/events")
        suspend fun createEvent(@Body event: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<EventDto>

    @PATCH("api/v1/events/{id}")
    suspend fun updateEvent(
        @Path("id") id: String,
        @Query("scope") scope: String = "this",
        @Query("occurrence_start") occurrenceStart: String? = null,
           @Body changes: Map<String, @JvmSuppressWildcards Any?>,
    ): ApiResponse<EventDto>

    @DELETE("api/v1/events/{id}")
    suspend fun deleteEvent(
        @Path("id") id: String,
        @Query("scope") scope: String = "this",
        @Query("occurrence_start") occurrenceStart: String? = null,
    ): ApiResponse<Map<String, String>>

    @POST("api/v1/events/{id}/duplicate")
    suspend fun duplicateEvent(@Path("id") id: String): ApiResponse<EventDto>

    @POST("api/v1/events/{id}/restore")
    suspend fun restoreEventOccurrences(@Path("id") id: String, @Body body: RestoreOccurrencesRequest): ApiResponse<EventDto>

    @Multipart
    @POST("api/v1/events/{id}/attachments")
    suspend fun uploadEventAttachment(
        @Path("id") id: String,
        @Part file: MultipartBody.Part,
    ): ApiResponse<EventAttachmentDto>

    @GET("api/v1/events/{id}/attachments")
    suspend fun getEventAttachments(@Path("id") eventId: String): ApiResponse<List<EventAttachmentDto>>

    @Streaming
    @GET("api/v1/events/{id}/attachments/{attachmentId}/download")
    suspend fun downloadEventAttachment(
        @Path("id") eventId: String,
        @Path("attachmentId") attachmentId: String,
    ): retrofit2.Response<okhttp3.ResponseBody>

    @DELETE("api/v1/events/{id}/attachments/{attachmentId}")
    suspend fun deleteEventAttachment(
        @Path("id") eventId: String,
        @Path("attachmentId") attachmentId: String,
    ): ApiResponse<Map<String, String>>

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
        @Query("scope") scope: String = "this",
        @Query("occurrence_due_date") occurrenceDueDate: String? = null,
        @Body changes: Map<String, @JvmSuppressWildcards Any?>,
    ): ApiResponse<TaskDto>

    // ---- Phase 4: subtasks -------------------------------------------------

    @GET("api/v1/tasks/{id}/subtasks")
    suspend fun getSubtasks(@Path("id") taskId: String): ApiResponse<SubtasksResponse>

    @POST("api/v1/tasks/{id}/subtasks")
    suspend fun createSubtask(
        @Path("id") taskId: String,
        @Body body: Map<String, @JvmSuppressWildcards Any?>,
    ): ApiResponse<SubtaskDto>

    @PATCH("api/v1/tasks/{id}/subtasks/{subId}")
    suspend fun updateSubtask(
        @Path("id") taskId: String,
        @Path("subId") subId: String,
        @Body body: Map<String, @JvmSuppressWildcards Any?>,
    ): ApiResponse<SubtaskDto>

    @DELETE("api/v1/tasks/{id}/subtasks/{subId}")
    suspend fun deleteSubtask(
        @Path("id") taskId: String,
        @Path("subId") subId: String,
    ): ApiResponse<Map<String, String>>

    // ---- Phase 4: task comments --------------------------------------------

    @GET("api/v1/tasks/{id}/comments")
    suspend fun getTaskComments(
        @Path("id") taskId: String,
        @Query("limit") limit: Int = 50,
        @Query("offset") offset: Int = 0,
    ): ApiResponse<TaskCommentsResponse>

    @POST("api/v1/tasks/{id}/comments")
    suspend fun createTaskComment(
        @Path("id") taskId: String,
        @Body body: Map<String, @JvmSuppressWildcards Any?>,
    ): ApiResponse<TaskCommentDto>

    @PATCH("api/v1/tasks/{id}/comments/{commentId}")
    suspend fun updateTaskComment(
        @Path("id") taskId: String,
        @Path("commentId") commentId: String,
        @Body body: Map<String, @JvmSuppressWildcards Any?>,
    ): ApiResponse<TaskCommentDto>

    @DELETE("api/v1/tasks/{id}/comments/{commentId}")
    suspend fun deleteTaskComment(
        @Path("id") taskId: String,
        @Path("commentId") commentId: String,
    ): ApiResponse<Map<String, String>>

    @DELETE("api/v1/tasks/{id}")
    suspend fun deleteTask(
        @Path("id") id: String,
        @Query("scope") scope: String = "all",
        @Query("occurrence_due_date") occurrenceDueDate: String? = null,
        @Query("version") version: Int? = null,
    ): ApiResponse<Map<String, String>>

    @GET("api/v1/sync/changes?event_snapshot=true")
    suspend fun getChanges(@Query("updated_after") updatedAfter: String): ApiResponse<SyncChanges>

    // Calendar members & invites (T-B2)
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

    @DELETE("api/v1/calendars/{id}/members/me")
    suspend fun leaveCalendar(@Path("id") id: String): ApiResponse<Map<String, String>>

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

    @GET("api/v1/notifications")
    suspend fun getNotifications(): ApiResponse<List<NotificationDto>>

    @GET("api/v1/calendars/{id}/reminders")
    suspend fun getCalendarReminders(@Path("id") id: String): ApiResponse<CalendarReminderSettingsDto>

    @PUT("api/v1/calendars/{id}/reminders")
    suspend fun saveCalendarReminders(@Path("id") id: String, @Body body: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<CalendarReminderDefaultsDto>

    @PUT("api/v1/calendars/{id}/reminders/subscription")
    suspend fun subscribeCalendarReminders(@Path("id") id: String, @Body body: ReminderSubscriptionDto): ApiResponse<ReminderSubscriptionDto>

    @GET("api/v1/events/{id}/calendar-reminder")
    suspend fun getEventCalendarReminder(@Path("id") id: String): ApiResponse<EventReminderPreferenceDto>

    @PUT("api/v1/events/{id}/calendar-reminder")
    suspend fun saveEventCalendarReminder(@Path("id") id: String, @Body body: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<EventReminderPreferenceDto>

    @POST("api/v1/notifications/{id}/confirm")
    suspend fun confirmReminder(@Path("id") id: String): ApiResponse<Map<String, Boolean>>

    @POST("api/v1/notifications/{id}/snooze")
    suspend fun snoozeReminder(@Path("id") id: String, @Body body: Map<String, String>): ApiResponse<Map<String, Boolean>>

    @PATCH("api/v1/notifications/{id}/read")
    suspend fun markNotificationRead(@Path("id") id: String): ApiResponse<NotificationDto>

    @POST("api/v1/notifications/read-all")
    suspend fun markAllNotificationsRead(): ApiResponse<Map<String, Any?>>

    @GET("api/v1/notifications/unread-count")
    suspend fun getUnreadNotificationCount(): ApiResponse<UnreadCountDto>

    @PUT("api/v1/devices/push")
    suspend fun putPushDevice(@Body request: PushDeviceUpsertRequest): ApiResponse<PushDeviceDto>

    @DELETE("api/v1/devices/push/{instanceId}")
    suspend fun deletePushDevice(@Path("instanceId") instanceId: String): retrofit2.Response<Unit>

    // ---- T-D1: event comments --------------------------------------------

    @GET("api/v1/events/{id}/comments")
    suspend fun getEventComments(
        @Path("id") eventId: String,
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int? = null,
    ): ApiResponse<EventCommentPageDto>

    @POST("api/v1/events/{id}/comments")
    suspend fun createEventComment(
        @Path("id") eventId: String,
        @Body request: CreateEventCommentRequest,
    ): ApiResponse<EventCommentDto>

    @PATCH("api/v1/events/{id}/comments/{cid}")
    suspend fun updateEventComment(
        @Path("id") eventId: String,
        @Path("cid") commentId: String,
        @Body request: UpdateEventCommentRequest,
    ): ApiResponse<EventCommentDto>

    @DELETE("api/v1/events/{id}/comments/{cid}")
    suspend fun deleteEventComment(
        @Path("id") eventId: String,
        @Path("cid") commentId: String,
    ): ApiResponse<Map<String, String>>

    // ---- T-D2: event reactions -------------------------------------------

    @GET("api/v1/events/{id}/reactions")
    suspend fun getEventReactions(
        @Path("id") eventId: String,
    ): ApiResponse<List<EventReactionAggregateDto>>

    @POST("api/v1/events/{id}/reactions")
    suspend fun addEventReaction(
        @Path("id") eventId: String,
        @Body request: AddReactionRequest,
    ): ApiResponse<List<EventReactionAggregateDto>>

    @DELETE("api/v1/events/{id}/reactions/{emoji}")
    suspend fun removeEventReaction(
        @Path("id") eventId: String,
        @Path(value = "emoji", encoded = false) emoji: String,
    ): ApiResponse<List<EventReactionAggregateDto>>

    @GET("api/v1/events/{id}/comments/{cid}/reactions")
    suspend fun getCommentReactions(@Path("id") eventId: String, @Path("cid") commentId: String): ApiResponse<List<EventReactionAggregateDto>>

    @POST("api/v1/events/{id}/comments/{cid}/reactions")
    suspend fun addCommentReaction(@Path("id") eventId: String, @Path("cid") commentId: String,
        @Body request: AddReactionRequest): ApiResponse<List<EventReactionAggregateDto>>

    @DELETE("api/v1/events/{id}/comments/{cid}/reactions/{emoji}")
    suspend fun removeCommentReaction(@Path("id") eventId: String, @Path("cid") commentId: String,
        @Path("emoji") emoji: String): ApiResponse<List<EventReactionAggregateDto>>

    @GET("api/v1/events/{id}/reactions/{emoji}/people")
    suspend fun getEventReactionPeople(@Path("id") eventId: String, @Path("emoji") emoji: String,
        @Query("cursor") cursor: String? = null): ApiResponse<ReactionPeoplePageDto>

    @GET("api/v1/events/{id}/comments/{cid}/reactions/{emoji}/people")
    suspend fun getCommentReactionPeople(@Path("id") eventId: String, @Path("cid") commentId: String,
        @Path("emoji") emoji: String, @Query("cursor") cursor: String? = null): ApiResponse<ReactionPeoplePageDto>

    // ---- T-E2: calendar memos (Keep) ---------------------------------------

    @GET("api/v1/calendars/{calendarId}/memos")
    suspend fun getMemos(@Path("calendarId") calendarId: String): ApiResponse<List<MemoDto>>

    @POST("api/v1/calendars/{calendarId}/memos")
    suspend fun createMemo(
        @Path("calendarId") calendarId: String,
        @Body request: CreateMemoRequest,
    ): ApiResponse<MemoDto>

    @PATCH("api/v1/memos/{id}")
    suspend fun updateMemo(
        @Path("id") id: String,
        @Body request: UpdateMemoRequest,
    ): ApiResponse<MemoDto>

    @DELETE("api/v1/memos/{id}")
    suspend fun deleteMemo(@Path("id") id: String): retrofit2.Response<Unit>

    @GET("api/v1/memos/{id}/comments")
    suspend fun getMemoComments(
        @Path("id") memoId: String,
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int? = null,
    ): ApiResponse<MemoCommentPageDto>

    @POST("api/v1/memos/{id}/comments")
    suspend fun createMemoComment(
        @Path("id") memoId: String,
        @Body request: CreateEventCommentRequest,
    ): ApiResponse<MemoCommentDto>

    @PATCH("api/v1/memos/{id}/comments/{cid}")
    suspend fun updateMemoComment(
        @Path("id") memoId: String,
        @Path("cid") commentId: String,
        @Body request: UpdateEventCommentRequest,
    ): ApiResponse<MemoCommentDto>

    @DELETE("api/v1/memos/{id}/comments/{cid}")
    suspend fun deleteMemoComment(
        @Path("id") memoId: String,
        @Path("cid") commentId: String,
    ): retrofit2.Response<Unit>

    @GET("api/v1/memos/{id}/reactions")
    suspend fun getMemoReactions(
        @Path("id") memoId: String,
    ): ApiResponse<List<EventReactionAggregateDto>>

    @POST("api/v1/memos/{id}/reactions")
    suspend fun addMemoReaction(
        @Path("id") memoId: String,
        @Body request: AddReactionRequest,
    ): ApiResponse<List<EventReactionAggregateDto>>

    @DELETE("api/v1/memos/{id}/reactions/{emoji}")
    suspend fun removeMemoReaction(
        @Path("id") memoId: String,
        @Path(value = "emoji", encoded = false) emoji: String,
    ): ApiResponse<List<EventReactionAggregateDto>>
}

data class SyncChanges(
    val calendars: List<CalendarDto>,
    val events: List<EventDto>,
    val tasks: List<TaskDto>,
    val notifications: List<Any>,
    val event_snapshot: Boolean = false,
)

fun createApiClient(baseUrl: String, tokenProvider: () -> String?): TimeLeafApi {
    // SECURITY (T-C3, OWASP A09): never log request/response BODY or HEADERS
    // because both can contain bearer tokens (Authorization header, login &
    // refresh response bodies). BASIC logs only method + URL + status code.
    val logging = HttpLoggingInterceptor().apply {
        level = HttpLoggingInterceptor.Level.BASIC
        redactHeader("Authorization")
        redactHeader("Cookie")
        redactHeader("Set-Cookie")
    }
    val client = OkHttpClient.Builder()
        .addInterceptor(logging)
        .addInterceptor(BackendCompatibilityInterceptor())
        .addInterceptor { chain ->
            val token = tokenProvider()
            val builder = chain.request().newBuilder()
                // Ask the backend for body-based refresh tokens (no cookies on Android).
                .header("X-TimeLeaf-Client", "native")
            if (token != null) {
                builder.header("Authorization", "Bearer $token")
            }
            chain.proceed(builder.build())
        }
        .build()

    return Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(TimeLeafApi::class.java)
}
