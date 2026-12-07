package com.timeleaf.data.network

import com.google.gson.annotations.SerializedName
import com.timeleaf.domain.model.GermanFederalStates
import com.timeleaf.data.auth.AvatarUploadSessionTag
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

data class PersonDto(
    val id: String,
    @field:SerializedName("user_id") val userId: String?,
    @field:SerializedName("display_name") val displayName: String,
    @field:SerializedName("can_manage") val canManage: Boolean,
    @field:SerializedName("can_release") val canRelease: Boolean = false,
)
data class GroupDto(val id: String, val name: String, val role: String, @field:SerializedName("accepted_at") val acceptedAt: String?)
data class GroupMemberDto(
    val id: String,
    @field:SerializedName("person_id") val personId: String,
    @field:SerializedName("display_name") val displayName: String,
    val role: String,
    @field:SerializedName("calendar_role") val calendarRole: String = "editor",
    @field:SerializedName("accepted_at") val acceptedAt: String?,
)
data class PersonShareDto(@field:SerializedName("recipient_id") val recipientId: String, val visibility: String)
data class PersonManagerDto(
    @field:SerializedName("manager_id") val managerId: String,
    @field:SerializedName("display_name") val displayName: String,
    @field:SerializedName("can_revoke") val canRevoke: Boolean,
)
data class OfflinePersonDetailsDto(
    @field:SerializedName("person_id") val personId: String,
    val shares: List<PersonShareDto>,
    val managers: List<PersonManagerDto>,
)
data class OfflineGroupMembersDto(
    @field:SerializedName("group_id") val groupId: String,
    val members: List<GroupMemberDto>,
)
data class OfflineCalendarInviteesDto(
    @field:SerializedName("calendar_id") val calendarId: String,
    val people: List<PersonDto>,
)
data class OfflineEventAttendeesDto(
    @field:SerializedName("event_id") val eventId: String,
    val attendees: List<EventAttendeeDto>,
)
data class OfflineCollaborationSnapshotDto(
    val people: List<PersonDto>,
    val groups: List<GroupDto>,
    @field:SerializedName("person_details") val personDetails: List<OfflinePersonDetailsDto>,
    @field:SerializedName("group_members") val groupMembers: List<OfflineGroupMembersDto>,
    @field:SerializedName("calendar_invitees") val calendarInvitees: List<OfflineCalendarInviteesDto>,
    @field:SerializedName("event_attendees") val eventAttendees: List<OfflineEventAttendeesDto>,
    @field:SerializedName("unavailable_event_ids") val unavailableEventIds: List<String>,
)
data class OfflineCacheRequest(
    @field:SerializedName("event_ids") val eventIds: List<String>,
    @field:SerializedName("include_metadata") val includeMetadata: Boolean,
)
data class ExpectedEventAttendeeDto(
    @field:SerializedName("user_id") val userId: String,
    @field:SerializedName("response_status") val responseStatus: String?,
    @field:SerializedName("is_optional") val isOptional: Boolean,
)
data class EventAttendeeAdditionDto(
    @field:SerializedName("user_id") val userId: String,
    @field:SerializedName("is_optional") val isOptional: Boolean,
)
data class EventAttendeeMutationRequest(
    @field:SerializedName("expected_attendees") val expectedAttendees: List<ExpectedEventAttendeeDto>,
    val additions: List<EventAttendeeAdditionDto>,
    val removals: List<String>,
)
data class EventAttendeeDto(
    val id: String,
    @field:SerializedName("event_id") val eventId: String,
    @field:SerializedName("user_id") val userId: String,
    @field:SerializedName("response_status") val responseStatus: String? = null,
    @field:SerializedName("display_name") val displayName: String? = null,
    @field:SerializedName("is_optional") val isOptional: Boolean = true,
)
data class EventPermissionDto(
    @field:SerializedName("person_id") val personId: String,
    val visibility: String?,
    @field:SerializedName("can_edit") val canEdit: Boolean?,
)

data class LoginRequest(val username: String, val password: String)
data class RegisterRequest(
    val username: String,
    val email: String? = null,
    val password: String,
    @field:SerializedName("display_name") val displayName: String,
)
data class AuthResponse(
    val user: UserDto,
    @field:SerializedName("access_token") val accessToken: String,
    @field:SerializedName("expires_in") val expiresIn: Int,
    @field:SerializedName("refresh_token") val refreshToken: String? = null,
)
data class TokenResponse(
    @field:SerializedName("access_token") val accessToken: String,
    @field:SerializedName("expires_in") val expiresIn: Int,
    @field:SerializedName("refresh_token") val refreshToken: String? = null,
)
data class RefreshRequest(@field:SerializedName("refresh_token") val refreshToken: String)
data class LogoutRequest(@field:SerializedName("refresh_token") val refreshToken: String)

data class UserDto(
    val id: String,
    val username: String,
    val email: String?,
    @field:SerializedName("display_name") val displayName: String,
    @field:SerializedName("is_admin") val isAdmin: Boolean = false,
    @field:SerializedName("avatar_url") val avatarUrl: String?,
    val timezone: String,
    @field:SerializedName("use_browser_timezone") val useBrowserTimezone: Boolean = false,
    val language: String = "en",
    @field:SerializedName("date_format") val dateFormat: String = "auto",
    @field:SerializedName("time_format") val timeFormat: String = "auto",
    @field:SerializedName("week_start") val weekStart: Int = 1,
    @field:SerializedName("german_states") val germanStates: List<String>? = null,
    @field:SerializedName("german_state") val germanState: String? = null,
    @field:SerializedName("public_holidays_enabled") val publicHolidaysEnabled: Boolean = true,
    @field:SerializedName("default_event_calendar_id") val defaultEventCalendarId: String? = null,
    @field:SerializedName("default_task_calendar_id") val defaultTaskCalendarId: String? = null,
    @field:SerializedName("default_memo_calendar_id") val defaultMemoCalendarId: String? = null,
    @field:SerializedName("created_at") val createdAt: String,
    @field:SerializedName("updated_at") val updatedAt: String,
)

data class UpdateUserRequest(
    @field:SerializedName("display_name") val displayName: String? = null,
    val timezone: String? = null,
    @field:SerializedName("use_browser_timezone") val useBrowserTimezone: Boolean? = null,
    val language: String? = null,
    @field:SerializedName("date_format") val dateFormat: String? = null,
    @field:SerializedName("time_format") val timeFormat: String? = null,
    @field:SerializedName("week_start") val weekStart: Int? = null,
    @field:SerializedName("german_states") val germanStates: List<String>? = null,
    @field:SerializedName("german_state") val germanState: String? = null,
    @field:SerializedName("public_holidays_enabled") val publicHolidaysEnabled: Boolean? = null,
    @field:SerializedName("default_event_calendar_id") val defaultEventCalendarId: String? = null,
    @field:SerializedName("default_task_calendar_id") val defaultTaskCalendarId: String? = null,
    @field:SerializedName("default_memo_calendar_id") val defaultMemoCalendarId: String? = null,
)

fun UserDto.germanStatesForProfile(): Set<String> {
    val normalized = germanStates
        ?.map { it.trim().uppercase() }
        ?.filter { it in GermanFederalStates.codes }
        ?.toSortedSet()
    if (normalized != null) return normalized
    val legacy = germanState?.trim()?.uppercase()
    return if (legacy != null && legacy in GermanFederalStates.codes) setOf(legacy) else emptySet()
}

data class UserAvatarUploadDto(
    @field:SerializedName("avatar_url") val avatarUrl: String,
)

// ---- First-run setup / bootstrap -------------------------------------------

data class SetupStatusDto(
    @field:SerializedName("needs_setup") val needsSetup: Boolean,
    @field:SerializedName("allow_self_registration") val allowSelfRegistration: Boolean = false,
)

data class BootstrapRequest(
    val username: String,
    val email: String? = null,
    val password: String,
    @field:SerializedName("display_name") val displayName: String,
    val timezone: String? = null,
    val language: String? = null,
    @field:SerializedName("calendar_color") val calendarColor: String = "#2E6F40",
    @field:SerializedName("allow_self_registration") val allowSelfRegistration: Boolean = false,
)

// ---- Admin -----------------------------------------------------------------

data class AdminSettingsDto(@field:SerializedName("allow_self_registration") val allowSelfRegistration: Boolean)
data class AdminSettingsRequest(@field:SerializedName("allow_self_registration") val allowSelfRegistration: Boolean)

data class AdminUserDto(
    val id: String,
    val username: String,
    val email: String?,
    @field:SerializedName("display_name") val displayName: String,
    @field:SerializedName("is_admin") val isAdmin: Boolean = false,
    @field:SerializedName("created_at") val createdAt: String,
    @field:SerializedName("updated_at") val updatedAt: String,
)

data class AdminUserListDto(val items: List<AdminUserDto>)

data class AdminCreateUserRequest(
    val username: String,
    val email: String? = null,
    val password: String,
    @field:SerializedName("display_name") val displayName: String,
    val timezone: String? = null,
    val language: String? = null,
    @field:SerializedName("is_admin") val isAdmin: Boolean = false,
)

data class AdminResetPasswordRequest(val password: String)

// ---- User search (calendar invites) ----------------------------------------

data class UserSearchItemDto(
    val id: String,
    val username: String,
    @field:SerializedName("display_name") val displayName: String,
    val email: String? = null,
    @field:SerializedName("avatar_url") val avatarUrl: String? = null,
)

data class UserSearchPageDto(val items: List<UserSearchItemDto>)

/** Body for `POST /events/:id/restore`; null bounds mean "unbounded". */
data class RestoreOccurrencesRequest(val from: String?, val to: String?)

data class EventReminderRuleDto(
    val mode: String,
    @field:SerializedName("reminder_offsets") val reminderOffsets: List<Int>,
    @field:SerializedName("time_of_day") val timeOfDay: String,
    @field:SerializedName("repeat_minutes") val repeatMinutes: Int?,
)

data class PersonalReminderOverrideDto(
    val mode: String,
    @field:SerializedName("reminder_offsets") val reminderOffsets: List<Int>,
    @field:SerializedName("time_of_day") val timeOfDay: String,
    @field:SerializedName("repeat_minutes") val repeatMinutes: Int?,
)

data class EffectiveEventReminderDto(
    val mode: String,
    @field:SerializedName("reminder_offsets") val reminderOffsets: List<Int>,
    @field:SerializedName("time_of_day") val timeOfDay: String,
    @field:SerializedName("repeat_minutes") val repeatMinutes: Int?,
    @field:SerializedName("subscription_enabled") val subscriptionEnabled: Boolean,
    val timezone: String? = null,
)

data class EventDto(
    val id: String,
    @field:SerializedName("calendar_id") val calendarId: String,
    @field:SerializedName("created_by") val createdBy: String,
    val title: String,
    val description: String?,
    @field:SerializedName("start_at") val startAt: String,
    @field:SerializedName("end_at") val endAt: String,
    @field:SerializedName("all_day") val allDay: Boolean,
    val location: String?,
    val url: String?,
    @field:SerializedName("label_color") val labelColor: String?,
    @field:SerializedName("recurrence_rule") val recurrenceRule: String?,
    @field:SerializedName("recurrence_until") val recurrenceUntil: String?,
    @field:SerializedName("parent_event_id") val parentEventId: String? = null,
    @field:SerializedName("recurrence_series_id") val recurrenceSeriesId: String? = null,
    @field:SerializedName("occurrence_start") val occurrenceStart: String? = null,
    @field:SerializedName("series_version") val seriesVersion: Int? = null,
    @field:SerializedName("reminder_offsets") val reminderOffsets: List<Int>?,
    @field:SerializedName("event_reminder_default") val eventReminderDefault: EventReminderRuleDto? = null,
    @field:SerializedName("personal_reminder_override") val personalReminderOverride: PersonalReminderOverrideDto? = null,
    @field:SerializedName("effective_reminder") val effectiveReminder: EffectiveEventReminderDto? = null,
    val pinned: Boolean = false,
    val status: String,
    val version: Int,
    @field:SerializedName("created_at") val createdAt: String,
    @field:SerializedName("updated_at") val updatedAt: String,
    @field:SerializedName("deleted_at") val deletedAt: String? = null,
    @field:SerializedName("can_edit") val canEdit: Boolean = false,
    @field:SerializedName("can_manage_permissions") val canManagePermissions: Boolean = false,
    val visibility: String? = null,
    @field:SerializedName("response_status") val responseStatus: String? = null,
    @field:SerializedName("private_note") val privateNote: String? = null,
    @field:SerializedName("attendee_group_id") val attendeeGroupId: String? = null,
    @field:SerializedName("filter_person_ids") val filterPersonIds: List<String>? = null,
    @field:SerializedName("recurrence_exceptions") val recurrenceExceptions: List<String>? = null,
)

data class EventAttachmentDto(
    val id: String,
    @field:SerializedName("event_id") val eventId: String,
    @field:SerializedName("uploaded_by") val uploadedBy: String,
    @field:SerializedName("original_name") val originalName: String,
    @field:SerializedName("mime_type") val mimeType: String,
    @field:SerializedName("size_bytes") val sizeBytes: Long,
    @field:SerializedName("checksum_sha256") val checksumSha256: String?,
    @field:SerializedName("created_at") val createdAt: String,
)

data class TaskDto(
    val id: String,
    @field:SerializedName("calendar_id") val calendarId: String,
    @field:SerializedName("created_by") val createdBy: String,
    @field:SerializedName("assigned_to") val assignedTo: String?,
    @field:SerializedName("assignee_ids") val assigneeIds: List<String>? = null,
    val title: String,
    val description: String?,
    val priority: String,
    @field:SerializedName("due_date") val dueDate: String?,
    val status: String,
    val version: Int,
    @field:SerializedName("created_at") val createdAt: String,
    @field:SerializedName("updated_at") val updatedAt: String,
    @field:SerializedName("deleted_at") val deletedAt: String? = null,
    @field:SerializedName("recurrence_rule") val recurrenceRule: String? = null,
    @field:SerializedName("recurrence_until") val recurrenceUntil: String? = null,
    @field:SerializedName("parent_task_id") val parentTaskId: String? = null,
    @field:SerializedName("reminder_offsets") val reminderOffsets: List<Int>? = null,
    @field:SerializedName("next_task") val nextTask: TaskDto? = null,
    @field:SerializedName("recurrence_series_id") val recurrenceSeriesId: String? = null,
    @field:SerializedName("occurrence_due_date") val occurrenceDueDate: String? = null,
    @field:SerializedName("series_order_date") val seriesOrderDate: String? = null,
    @field:SerializedName("recurrence_exceptions") val recurrenceExceptions: List<String>? = null,

    @field:SerializedName("assignee_group_id") val assigneeGroupId: String? = null,
)

// ---- Phase 4: task subtasks ------------------------------------------------

data class SubtaskDto(
    val id: String,
    @field:SerializedName("task_id") val taskId: String,
    val title: String,
    @field:SerializedName("is_done") val isDone: Boolean,
    val position: Int,
    @field:SerializedName("created_by") val createdBy: String,
    @field:SerializedName("created_at") val createdAt: String,
    @field:SerializedName("updated_at") val updatedAt: String,
)

typealias SubtasksResponse = List<SubtaskDto>

// ---- Phase 4: task comments ------------------------------------------------

data class TaskCommentDto(
    val id: String,
    @field:SerializedName("task_id") val taskId: String,
    @field:SerializedName("created_by") val createdBy: String,
    val body: String,
    @field:SerializedName("created_at") val createdAt: String,
    @field:SerializedName("updated_at") val updatedAt: String,
    @field:SerializedName("deleted_at") val deletedAt: String? = null,
    @field:SerializedName("author_display_name") val authorDisplayName: String? = null,
    @field:SerializedName("author_avatar_url") val authorAvatarUrl: String? = null,
)

data class TaskCommentsResponse(val comments: List<TaskCommentDto>, val total: Int)

data class CalendarDto(
    val id: String,
    @field:SerializedName("owner_id") val ownerId: String?,
    @field:SerializedName("personal_user_id") val personalUserId: String? = null,
    val name: String,
    val color: String,
    val description: String?,
    @field:SerializedName("is_default") val isDefault: Boolean,
    @field:SerializedName("default_event_duration_minutes") val defaultEventDurationMinutes: Int? = null,
    @field:SerializedName("default_event_start_hour") val defaultEventStartHour: Int? = null,
    @field:SerializedName("default_event_assignment") val defaultEventAssignment: String? = null,
    @field:SerializedName("default_task_assignment") val defaultTaskAssignment: String? = null,
    @field:SerializedName("created_at") val createdAt: String,
    @field:SerializedName("updated_at") val updatedAt: String,
    @field:SerializedName("deleted_at") val deletedAt: String? = null,
    @field:SerializedName("group_id") val groupId: String? = null,
    @field:SerializedName("default_visibility") val defaultVisibility: String? = null,
    val role: String? = null,
)

data class CalendarMemberDto(
    val id: String,
    @field:SerializedName("calendar_id") val calendarId: String,
    @field:SerializedName("user_id") val userId: String,
    val role: String,
    @field:SerializedName("invited_at") val invitedAt: String,
    @field:SerializedName("accepted_at") val acceptedAt: String?,
    @field:SerializedName("display_name") val displayName: String?,
    val email: String?,
    @field:SerializedName("avatar_url") val avatarUrl: String?,
    val username: String? = null,
)

data class PendingInviteDto(
    val id: String,
    @field:SerializedName("calendar_id") val calendarId: String,
    @field:SerializedName("user_id") val userId: String,
    val role: String,
    @field:SerializedName("invited_at") val invitedAt: String,
    @field:SerializedName("accepted_at") val acceptedAt: String?,
    @field:SerializedName("display_name") val displayName: String?,
    val email: String?,
    @field:SerializedName("avatar_url") val avatarUrl: String?,
    @field:SerializedName("calendar_name") val calendarName: String,
    @field:SerializedName("calendar_color") val calendarColor: String,
)

data class MembersResponse(
    val calendar: CalendarDto,
    val members: List<CalendarMemberDto>,
)

data class PendingInvitesResponse(val items: List<PendingInviteDto>)

data class NotificationDto(
    val id: String,
    @field:SerializedName("user_id") val userId: String,
    @field:SerializedName("reference_type") val referenceType: String?,
    @field:SerializedName("reference_id") val referenceId: String?,
    val type: String,
    val channel: String?,
    val payload: Map<String, Any?>?,
    @field:SerializedName("trigger_at") val triggerAt: String?,
    @field:SerializedName("sent_at") val sentAt: String?,
    @field:SerializedName("read_at") val readAt: String?,
    @field:SerializedName("created_at") val createdAt: String,
    @field:SerializedName("updated_at") val updatedAt: String?,
    @field:SerializedName("occurrence_start") val occurrenceStart: String? = null,
    @field:SerializedName("target_unavailable") val targetUnavailable: Boolean = false,
    @field:SerializedName("invitation_outcome") val invitationOutcome: String? = null,
)

data class NotificationPageDto(
    val items: List<NotificationDto>,
    @field:SerializedName("next_cursor") val nextCursor: String?,
)

data class NotificationPushPreferencesDto(
    @field:SerializedName("new_event") val newEvent: Boolean = true,
    @field:SerializedName("event_update") val eventUpdate: Boolean = true,
    @field:SerializedName("calendar_invite") val calendarInvite: Boolean = true,
    val reminder: Boolean = true,
    @field:SerializedName("task_assignment") val taskAssignment: Boolean = true,
    @field:SerializedName("event_activity") val eventActivity: Boolean = true,
    @field:SerializedName("calendar_membership") val calendarMembership: Boolean = true,
)

data class NotificationPreferencesDto(val push: NotificationPushPreferencesDto)

data class UnreadCountDto(val count: Int)

data class CalendarReminderDefaultsDto(
    @field:SerializedName("days_before") val daysBefore: Int? = null,
    @field:SerializedName("reminder_offsets") val reminderOffsets: List<Int> = emptyList(),
    @field:SerializedName("time_of_day") val timeOfDay: String,
    @field:SerializedName("repeat_minutes") val repeatMinutes: Int?,
)
data class ReminderSubscriptionDto(val enabled: Boolean, val timezone: String)
data class CalendarReminderSettingsDto(val defaults: CalendarReminderDefaultsDto, val subscription: ReminderSubscriptionDto)
data class EventReminderPreferenceDto(
    val mode: String,
    @field:SerializedName("days_before") val daysBefore: Int?,
    @field:SerializedName("reminder_offsets") val reminderOffsets: List<Int> = emptyList(),
    @field:SerializedName("time_of_day") val timeOfDay: String,
    @field:SerializedName("repeat_minutes") val repeatMinutes: Int?,
)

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
    @field:SerializedName("event_id") val eventId: String,
    @field:SerializedName("author_id") val authorId: String,
    val body: String,
    @field:SerializedName("created_at") val createdAt: String,
    @field:SerializedName("updated_at") val updatedAt: String,
    @field:SerializedName("deleted_at") val deletedAt: String?,
)

data class EventCommentPageDto(
    val items: List<EventCommentDto>,
    @field:SerializedName("next_cursor") val nextCursor: String?,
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
data class ReactionPersonDto(val id: String, @field:SerializedName("display_name") val displayName: String)
data class ReactionPeoplePageDto(val people: List<ReactionPersonDto>, @field:SerializedName("next_cursor") val nextCursor: String?)

// ---- T-E2: calendar memos (Keep) -------------------------------------------

data class MemoCommentDto(
    val id: String,
    @field:SerializedName("memo_id") val memoId: String,
    @field:SerializedName("author_id") val authorId: String,
    @field:SerializedName("author_name") val authorName: String,
    val body: String,
    @field:SerializedName("created_at") val createdAt: String,
    @field:SerializedName("updated_at") val updatedAt: String,
    @field:SerializedName("deleted_at") val deletedAt: String?,
)

data class MemoCommentPageDto(val items: List<MemoCommentDto>, @field:SerializedName("next_cursor") val nextCursor: String?)

data class MemoDto(
    val id: String,
    @field:SerializedName("calendar_id") val calendarId: String,
    @field:SerializedName("author_id") val authorId: String,
    @field:SerializedName("author_name") val authorName: String,
    val body: String,
    @field:SerializedName("created_at") val createdAt: String,
    @field:SerializedName("updated_at") val updatedAt: String,
    @field:SerializedName("comments_count") val commentsCount: Int = 0,
)

data class CreateMemoRequest(val body: String)
data class UpdateMemoRequest(val body: String)

// Retrofit consumes the annotated parameters at runtime.
@Suppress("unused", "RedundantSuppression")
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

    @Multipart
    @PUT
    suspend fun uploadUserAvatar(
        @Url url: String,
        @Header("Authorization") authorization: String,
        @Tag sessionTag: AvatarUploadSessionTag,
        @Part file: MultipartBody.Part,
    ): ApiResponse<UserAvatarUploadDto>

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

    @POST("api/v1/events/{id}/attendees/mutations")
    suspend fun mutateEventAttendees(
        @Path("id") id: String,
        @Body body: EventAttendeeMutationRequest,
    ): ApiResponse<List<EventAttendeeDto>>

    @POST("api/v1/events/{id}/attendees")
    suspend fun inviteEventPerson(@Path("id") id: String, @Body body: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<EventAttendeeDto>

    @DELETE("api/v1/events/{id}/attendees/{personId}")
    suspend fun removeEventPerson(@Path("id") id: String, @Path("personId") personId: String): ApiResponse<Map<String, Boolean>>

    @PATCH("api/v1/events/{id}/attendees/{personId}")
    suspend fun respondEvent(@Path("id") id: String, @Path("personId") personId: String,
        @Body body: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<EventAttendeeDto>

    @GET("api/v1/events/{id}/permissions")
    suspend fun getEventPermissions(@Path("id") id: String): ApiResponse<List<EventPermissionDto>>

    @POST("api/v1/sync/offline-cache")
    suspend fun getOfflineCollaborationCache(
        @Body body: OfflineCacheRequest,
    ): ApiResponse<OfflineCollaborationSnapshotDto>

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
        @Query("version") version: Int? = null,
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
    suspend fun getNotifications(
        @Query("cursor") cursor: String? = null,
        @Query("limit") limit: Int = 50,
    ): ApiResponse<NotificationPageDto>

    @GET("api/v1/notifications/preferences")
    suspend fun getNotificationPreferences(): ApiResponse<NotificationPreferencesDto>

    @PUT("api/v1/notifications/preferences")
    suspend fun saveNotificationPreferences(@Body preferences: NotificationPreferencesDto): ApiResponse<NotificationPreferencesDto>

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
    @field:SerializedName("event_snapshot") val eventSnapshot: Boolean = false,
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
