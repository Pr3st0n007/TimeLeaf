package com.timeleaf.data.network

import com.timeleaf.data.auth.AvatarUploadSessionTag
import okhttp3.MultipartBody

// Parameters in these fallback implementations are required by the API contract.
@Suppress("unused", "RedundantSuppression")
abstract class TimeLeafApiStub : TimeLeafApi {
    override suspend fun getSetupStatus(): ApiResponse<SetupStatusDto> = error("Unexpected setup status request")
    override suspend fun bootstrap(request: BootstrapRequest): ApiResponse<AuthResponse> = error("Unexpected bootstrap request")
    override suspend fun getAdminSettings(): ApiResponse<AdminSettingsDto> = error("Unexpected admin settings request")
    override suspend fun updateAdminSettings(request: AdminSettingsRequest): ApiResponse<AdminSettingsDto> = error("Unexpected admin settings update")
    override suspend fun getAdminUsers(): ApiResponse<AdminUserListDto> = error("Unexpected admin users request")
    override suspend fun createAdminUser(request: AdminCreateUserRequest): ApiResponse<AdminUserDto> = error("Unexpected admin user creation")
    override suspend fun resetAdminUserPassword(id: String, request: AdminResetPasswordRequest): ApiResponse<Map<String, Boolean>> = error("Unexpected admin password reset")
    override suspend fun deleteAdminUser(id: String): ApiResponse<Map<String, Boolean>> = error("Unexpected admin user deletion")
    override suspend fun searchUsers(query: String): ApiResponse<UserSearchPageDto> = error("Unexpected user search")
    override suspend fun uploadUserAvatar(
        url: String,
        authorization: String,
        sessionTag: AvatarUploadSessionTag,
        file: MultipartBody.Part,
    ): ApiResponse<UserAvatarUploadDto> = error("Unexpected avatar upload")
    override suspend fun duplicateEvent(id: String): ApiResponse<EventDto> = error("Unexpected event duplication")
    override suspend fun restoreEventOccurrences(id: String, body: RestoreOccurrencesRequest): ApiResponse<EventDto> = error("Unexpected event restore")
    override suspend fun getCalendarReminders(id: String): ApiResponse<CalendarReminderSettingsDto> = error("Unexpected reminders request")
    override suspend fun saveCalendarReminders(id: String, body: Map<String, Any?>): ApiResponse<CalendarReminderDefaultsDto> = error("Unexpected reminder defaults update")
    override suspend fun subscribeCalendarReminders(id: String, body: ReminderSubscriptionDto): ApiResponse<ReminderSubscriptionDto> = error("Unexpected reminder subscription")
    override suspend fun getEventCalendarReminder(id: String): ApiResponse<EventReminderPreferenceDto> = error("Unexpected event reminder request")
    override suspend fun saveEventCalendarReminder(id: String, body: Map<String, Any?>): ApiResponse<EventReminderPreferenceDto> = error("Unexpected event reminder update")
    override suspend fun confirmReminder(id: String): ApiResponse<Map<String, Boolean>> = error("Unexpected reminder confirmation")
    override suspend fun snoozeReminder(id: String, body: Map<String, String>): ApiResponse<Map<String, Boolean>> = error("Unexpected reminder snooze")
    override suspend fun getNotificationPreferences(): ApiResponse<NotificationPreferencesDto> =
        error("Unexpected notification preferences request")
    override suspend fun saveNotificationPreferences(preferences: NotificationPreferencesDto): ApiResponse<NotificationPreferencesDto> =
        error("Unexpected notification preferences update")
    override suspend fun releasePerson(id: String): ApiResponse<Map<String, Boolean>> = error("Unexpected profile release")
    override suspend fun renamePerson(id: String, body: Map<String, String>): ApiResponse<PersonDto> = error("Unexpected profile rename")
    override suspend fun deletePerson(id: String): ApiResponse<Map<String, Boolean>> = error("Unexpected profile deletion")
    override suspend fun renameGroup(id: String, body: Map<String, String>): ApiResponse<GroupDto> = error("Unexpected group rename")
    override suspend fun deleteGroup(id: String): ApiResponse<Map<String, Boolean>> = error("Unexpected group deletion")
    override suspend fun leaveCalendar(id: String): ApiResponse<Map<String, String>> = error("Unexpected calendar leave")
    override suspend fun getPeople(): ApiResponse<List<PersonDto>> = error("Unexpected people request")
    override suspend fun getEventInvitees(calendarId: String): ApiResponse<List<PersonDto>> = error("Unexpected event invitees request")
    override suspend fun createPerson(body: Map<String, String>): ApiResponse<PersonDto> = error("Unexpected profile creation")
    override suspend fun getGroups(): ApiResponse<List<GroupDto>> = error("Unexpected groups request")
    override suspend fun createGroup(body: Map<String, String>): ApiResponse<GroupDto> = error("Unexpected group creation")
    override suspend fun getGroupMembers(id: String): ApiResponse<List<GroupMemberDto>> = error("Unexpected group members request")
    override suspend fun addGroupMember(id: String, body: Map<String, String>): ApiResponse<GroupMemberDto> = error("Unexpected group invitation")
    override suspend fun changeGroupRole(id: String, memberId: String, body: Map<String, String>): ApiResponse<Map<String, String>> = error("Unexpected group role change")
    override suspend fun removeGroupMember(id: String, memberId: String): ApiResponse<Map<String, String>> = error("Unexpected group removal")
    override suspend fun respondGroup(id: String, body: Map<String, Boolean>): ApiResponse<Map<String, String>> = error("Unexpected group response")
    override suspend fun getPersonShares(id: String): ApiResponse<List<PersonShareDto>> = error("Unexpected shares request")
    override suspend fun setPersonShare(id: String, body: Map<String, String>): ApiResponse<PersonShareDto> = error("Unexpected share update")
    override suspend fun activatePerson(id: String, body: Map<String, String>): ApiResponse<Map<String, String>> = error("Unexpected activation")
    override suspend fun addPersonManager(id: String, body: Map<String, String>): ApiResponse<Map<String, String>> = error("Unexpected manager grant")
    override suspend fun getPersonManagers(id: String): ApiResponse<List<PersonManagerDto>> = error("Unexpected managers request")
    override suspend fun removePersonManager(id: String, managerId: String): ApiResponse<Map<String, Boolean>> = error("Unexpected manager revocation")
    override suspend fun getPeopleEvents(personIds: String, start: String, end: String, match: String): ApiResponse<List<EventDto>> = error("Unexpected people events request")
    override suspend fun getMemoComments(memoId: String, cursor: String?, limit: Int?): ApiResponse<MemoCommentPageDto> = error("Unexpected memo comments request")
    override suspend fun createMemoComment(memoId: String, request: CreateEventCommentRequest): ApiResponse<MemoCommentDto> = error("Unexpected memo comment creation")
    override suspend fun updateMemoComment(memoId: String, commentId: String, request: UpdateEventCommentRequest): ApiResponse<MemoCommentDto> = error("Unexpected memo comment update")
    override suspend fun deleteMemoComment(memoId: String, commentId: String): retrofit2.Response<Unit> = error("Unexpected memo comment deletion")
    override suspend fun getMemoReactions(memoId: String): ApiResponse<List<EventReactionAggregateDto>> = error("Unexpected memo reactions request")
    override suspend fun addMemoReaction(memoId: String, request: AddReactionRequest): ApiResponse<List<EventReactionAggregateDto>> = error("Unexpected memo reaction addition")
    override suspend fun removeMemoReaction(memoId: String, emoji: String): ApiResponse<List<EventReactionAggregateDto>> = error("Unexpected memo reaction removal")
    override suspend fun getEvent(id: String): ApiResponse<EventDto> = error("Unexpected event request")
    override suspend fun getEventAttendees(id: String): ApiResponse<List<EventAttendeeDto>> = error("Unexpected attendees request")
    override suspend fun mutateEventAttendees(id: String, body: EventAttendeeMutationRequest): ApiResponse<List<EventAttendeeDto>> =
        error("Unexpected attendee mutation")
    override suspend fun inviteEventPerson(id: String, body: Map<String, Any?>): ApiResponse<EventAttendeeDto> = error("Unexpected event invitation")
    override suspend fun removeEventPerson(id: String, personId: String): ApiResponse<Map<String, Boolean>> = error("Unexpected event participant removal")
    override suspend fun respondEvent(id: String, personId: String, body: Map<String, Any?>): ApiResponse<EventAttendeeDto> = error("Unexpected event response")
    override suspend fun getEventPermissions(id: String): ApiResponse<List<EventPermissionDto>> = error("Unexpected permissions request")
    override suspend fun getOfflineCollaborationCache(body: OfflineCacheRequest): ApiResponse<OfflineCollaborationSnapshotDto> =
        error("Unexpected offline collaboration snapshot")
    override suspend fun setEventPermission(id: String, body: Map<String, Any?>): ApiResponse<EventPermissionDto> = error("Unexpected permission update")
    override suspend fun setEventNote(id: String, body: Map<String, String>): ApiResponse<Map<String, String>> = error("Unexpected note update")
    override suspend fun getCommentReactions(eventId: String, commentId: String): ApiResponse<List<EventReactionAggregateDto>> = error("Unexpected comment reactions request")
    override suspend fun addCommentReaction(eventId: String, commentId: String, request: AddReactionRequest): ApiResponse<List<EventReactionAggregateDto>> = error("Unexpected comment reaction addition")
    override suspend fun removeCommentReaction(eventId: String, commentId: String, emoji: String): ApiResponse<List<EventReactionAggregateDto>> = error("Unexpected comment reaction removal")
    override suspend fun getEventReactionPeople(eventId: String, emoji: String, cursor: String?): ApiResponse<ReactionPeoplePageDto> = error("Unexpected event reaction people request")
    override suspend fun getCommentReactionPeople(eventId: String, commentId: String, emoji: String, cursor: String?): ApiResponse<ReactionPeoplePageDto> = error("Unexpected comment reaction people request")
}