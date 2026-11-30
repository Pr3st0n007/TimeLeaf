package com.timeleaf.ui.settings

import android.net.Uri
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.PushDeviceUpsertRequest
import com.timeleaf.data.network.UpdateUserRequest
import com.timeleaf.data.network.UserAvatarUploadDto
import com.timeleaf.data.network.UserDto
import com.timeleaf.data.auth.AvatarSession
import com.timeleaf.data.auth.AvatarSessionSnapshot
import com.timeleaf.data.auth.AvatarUploadSessionTag
import com.timeleaf.data.preferences.UserFormatPrefs
import com.timeleaf.data.preferences.UserPreferencesRepository
import com.timeleaf.ui.auth.BiometricLockController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import okhttp3.MultipartBody

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `revoked profile selection prefers remaining management and removes absent profiles`() {
        val revoked = com.timeleaf.data.network.PersonDto("revoked", null, "Revoked", false)
        val managed = revoked.copy(id = "managed", canManage = true)
        assertEquals("managed", selectedManagementProfile(listOf(revoked, managed), "revoked"))
        assertEquals("revoked", selectedManagementProfile(listOf(revoked), "revoked"))
        assertEquals("managed", selectedManagementProfile(listOf(managed), "revoked"))
        assertEquals("managed", selectedManagementProfile(listOf(managed, managed.copy(id = "other")), "managed"))
        assertEquals("", selectedManagementProfile(emptyList(), "revoked"))
    }

    @Test
    fun `manager picker excludes the profile no-login people and all existing managers`() {
        val profile = com.timeleaf.data.network.PersonDto("profile", null, "Profile", true)
        val creator = profile.copy(id = "creator", userId = "creator-login")
        val delegate = creator.copy(id = "delegate")
        val candidate = creator.copy(id = "candidate")
        val managers = listOf(
            com.timeleaf.data.network.PersonManagerDto(creator.id, "Creator", false),
            com.timeleaf.data.network.PersonManagerDto(delegate.id, "Delegate", true),
        )
        assertEquals(listOf(candidate), availablePersonManagers(listOf(profile, creator, delegate, candidate, profile.copy(id = "child")), profile.id, managers))
    }

    @Test
    fun `only managed profiles without a login can be renamed or deleted`() {
        assertTrue(canEditManagedProfile(com.timeleaf.data.network.PersonDto("child", null, "Child", true)))
        org.junit.Assert.assertFalse(canEditManagedProfile(com.timeleaf.data.network.PersonDto("other", null, "Other", false)))
        org.junit.Assert.assertFalse(canEditManagedProfile(com.timeleaf.data.network.PersonDto("self", "user", "Self", true)))
    }

    @Test
    fun `pending admin invitations cannot replace the last accepted admin`() {
        val admin = com.timeleaf.data.network.GroupMemberDto(
            "membership", "person", "Admin", "admin", calendarRole = "editor", acceptedAt = "now",
        )
        val pending = admin.copy(id = "invitation", personId = "invited", acceptedAt = null)
        assertTrue(isLastAcceptedAdmin(admin, listOf(admin, pending)))
        org.junit.Assert.assertFalse(isLastAcceptedAdmin(pending, listOf(admin, pending)))
        org.junit.Assert.assertFalse(isLastAcceptedAdmin(admin, listOf(admin, pending.copy(acceptedAt = "now"))))
        org.junit.Assert.assertFalse(isLastAcceptedAdmin(admin.copy(role = "member"), listOf(admin)))
    }

    @Test
    fun `management selects a joined group by default and reconciles deletion`() {
        val pending = com.timeleaf.data.network.GroupDto("invitation", "Pending", "member", null)
        val joined = pending.copy(id = "joined", acceptedAt = "now")
        val other = joined.copy(id = "other")
        assertEquals("joined", selectedManagementGroup(listOf(pending, joined, other), ""))
        assertEquals("other", selectedManagementGroup(listOf(pending, joined, other), "other"))
        assertEquals("joined", selectedManagementGroup(listOf(pending, joined), "other"))
        assertEquals("", selectedManagementGroup(listOf(pending), "invitation"))
    }

    @Test
    fun `setDateFormat persists locally and calls api`() = runTest(dispatcher) {
        val (vm, repo, api, _) = setup()

        vm.setDateFormat("eu_dot")
        advanceUntilIdle()

        assertEquals("eu_dot", repo.snapshot.dateFormat)
        assertEquals(1, api.calls.size)
        assertEquals("eu_dot", api.calls.last().dateFormat)
    }

    @Test
    fun `setTimeFormat 12h is persisted`() = runTest(dispatcher) {
        val (vm, repo, api, _) = setup()

        vm.setTimeFormat("h12")
        advanceUntilIdle()

        assertEquals("h12", repo.snapshot.timeFormat)
        assertEquals("h12", api.calls.last().timeFormat)
    }

    @Test
    fun `setWeekStart accepts Saturday`() = runTest(dispatcher) {
        val (vm, repo, api, _) = setup()

        vm.setWeekStart(6)
        advanceUntilIdle()

        assertEquals(6, repo.snapshot.weekStart)
        assertEquals(6, api.calls.last().weekStart)
    }

    @Test
    fun `api failure is swallowed and local prefs still persist`() = runTest(dispatcher) {
        val (vm, repo, api, _) = setup()
        api.shouldThrow = true

        vm.setWeekStart(0)
        advanceUntilIdle()

        assertEquals(0, repo.snapshot.weekStart)
        // No exception bubbled out; status remains Idle.
        assertSame(AvatarStatus.Idle, vm.avatarStatus.value)
    }

    @Test
    fun `avatar pick stores the server URL and clears legacy files after upload`() = runTest(dispatcher) {
        val (vm, repo, api, avatar, session) = setup()

        vm.onAvatarPicked(org.mockito.Mockito.mock(Uri::class.java))
        advanceUntilIdle()

        assertEquals(api.uploadResultUrl, repo.snapshot.avatarUrl)
        assertEquals(session.snapshot?.scope, repo.snapshot.avatarScope)
        assertEquals(1, avatar.cleanupCount)
        assertEquals(session.snapshot?.uploadUrl, api.uploadUrl)
        assertEquals("Bearer " + "test" + "-token", api.uploadAuthorization)
        assertSame(AvatarStatus.Idle, vm.avatarStatus.value)
    }

    @Test
    fun `avatar upload failure keeps the last server URL and reports Failed`() = runTest(dispatcher) {
        val (vm, repo, api, avatar, session) = setup()
        repo.setAvatarUrl("/api/v1/users/u1/avatar?v=old", session.snapshot!!.scope)
        api.shouldThrowOnAvatarUpload = true

        vm.onAvatarPicked(org.mockito.Mockito.mock(Uri::class.java))
        advanceUntilIdle()

        assertEquals("/api/v1/users/u1/avatar?v=old", repo.snapshot.avatarUrl)
        assertTrue(vm.avatarStatus.value is AvatarStatus.Failed)
        assertEquals(0, avatar.cleanupCount)
    }

    @Test
    fun `avatar retry reuses the picked image and updates the server URL only after success`() = runTest(dispatcher) {
        val (vm, repo, api, avatar, session) = setup()
        repo.setAvatarUrl("/api/v1/users/u1/avatar?v=old", session.snapshot!!.scope)
        api.shouldThrowOnAvatarUpload = true
        val picked = org.mockito.Mockito.mock(Uri::class.java)

        vm.onAvatarPicked(picked)
        advanceUntilIdle()
        assertEquals("/api/v1/users/u1/avatar?v=old", repo.snapshot.avatarUrl)

        api.shouldThrowOnAvatarUpload = false
        vm.retryAvatarUpload()
        advanceUntilIdle()

        assertEquals(api.uploadResultUrl, repo.snapshot.avatarUrl)
        assertEquals(2, api.avatarUploadAttempts)
        assertEquals(listOf(picked, picked), avatar.sources)
        assertEquals(1, avatar.cleanupCount)
        assertSame(AvatarStatus.Idle, vm.avatarStatus.value)
    }

    @Test
    fun `avatar pick reports failure when the store cannot decode`() = runTest(dispatcher) {
        val (vm, repo, _, avatar, session) = setup()
        repo.setAvatarUrl("/api/v1/users/u1/avatar?v=old", session.snapshot!!.scope)
        avatar.next = null

        vm.onAvatarPicked(org.mockito.Mockito.mock(Uri::class.java))
        advanceUntilIdle()

        assertEquals("/api/v1/users/u1/avatar?v=old", repo.snapshot.avatarUrl)
        assertTrue(vm.avatarStatus.value is AvatarStatus.Failed)
    }

    @Test
    fun `avatar response from a previous account cannot replace the current profile URL`() = runTest(dispatcher) {
        val (vm, repo, api, _, session) = setup()
        repo.setAvatarUrl("/api/v1/users/u1/avatar?v=old", session.snapshot!!.scope)
        api.onAvatarUpload = { session.snapshot = AvatarSessionSnapshot("u2", "https://other.example", "other-token") }

        vm.onAvatarPicked(org.mockito.Mockito.mock(Uri::class.java))
        advanceUntilIdle()

        assertEquals("/api/v1/users/u1/avatar?v=old", repo.snapshot.avatarUrl)
        assertSame(AvatarStatus.Idle, vm.avatarStatus.value)
    }

    @Test
    fun `coil URL uses the configured server and rejects untrusted avatar URLs`() = runTest(dispatcher) {
        val (vm, _, _, _, _) = setup()
        assertEquals(
            "https://api.example.test/api/v1/users/u1/avatar?v=version",
            vm.avatarImageUrl("/api/v1/users/u1/avatar?v=version"),
        )
        assertNull(vm.avatarImageUrl("https://outside.example/image.jpg"))
    }

    @Test
    fun `refreshFromServer applies remote values to local prefs`() = runTest(dispatcher) {
        val (vm, repo, api, _) = setup()
        api.nextUser = UserDto(
            id = "u1",
            username = "xuser",
            email = "x@example.com",
            displayName = "X",
            avatarUrl = "/api/v1/users/u1/avatar?v=server-version",
            timezone = "Europe/Berlin",
            useBrowserTimezone = true,
            dateFormat = "iso",
            timeFormat = "h24",
            weekStart = 6,
            germanStates = listOf("BE", "BY"),
            publicHolidaysEnabled = false,
            createdAt = "2026-01-01T00:00:00Z",
            updatedAt = "2026-01-01T00:00:00Z",
        )

        vm.refreshFromServer()
        advanceUntilIdle()

        assertEquals("iso", repo.snapshot.dateFormat)
        assertEquals("h24", repo.snapshot.timeFormat)
        assertEquals(6, repo.snapshot.weekStart)
        assertEquals("X", repo.snapshot.displayName)
        assertEquals("Europe/Berlin", repo.snapshot.timezone)
        assertTrue(repo.snapshot.useDeviceTimezone)
        assertEquals(setOf("BE", "BY"), repo.snapshot.germanStates)
        assertEquals(false, repo.snapshot.publicHolidaysEnabled)
        assertEquals("/api/v1/users/u1/avatar?v=server-version", repo.snapshot.avatarUrl)
        assertEquals("https://api.example.test|u1", repo.snapshot.avatarScope)
    }

    // --- fakes ----------------------------------------------------------

    private data class Fixture(
        val vm: ProfileViewModel,
        val repo: FakeRepo,
        val api: FakeApi,
        val avatar: FakeAvatarStore,
        val session: FakeAvatarSession,
    )

    private fun setup(): Fixture {
        val repo = FakeRepo()
        val api = FakeApi()
        val avatar = FakeAvatarStore()
        val session = FakeAvatarSession()
        api.nextUser = testAvatarUser()
        val controller = BiometricLockController()
        val vm = ProfileViewModel(repo, api, avatar, session, controller)
        return Fixture(vm, repo, api, avatar, session)
    }

    private fun testAvatarUser(avatarUrl: String? = null) = UserDto(
        id = "u1",
        username = "xuser",
        email = "x@example.com",
        displayName = "X",
        avatarUrl = avatarUrl,
        timezone = "UTC",
        useBrowserTimezone = false,
        dateFormat = "auto",
        timeFormat = "h24",
        weekStart = 1,
        createdAt = "2026-01-01T00:00:00Z",
        updatedAt = "2026-01-01T00:00:00Z",
    )

    private class FakeRepo : UserPreferencesRepository(nullContext()) {
        private val state = MutableStateFlow(UserFormatPrefs.DEFAULT)
        private val biometric = MutableStateFlow(false)
        val snapshot: UserFormatPrefs get() = state.value
        override val prefsFlow: Flow<UserFormatPrefs> = state
        override val biometricEnabledFlow: Flow<Boolean> = biometric

        override suspend fun setDateFormat(value: String) {
            state.value = state.value.copy(dateFormat = value)
        }
        override suspend fun setTimeFormat(value: String) {
            state.value = state.value.copy(timeFormat = value)
        }
        override suspend fun setWeekStart(value: Int) {
            state.value = state.value.copy(weekStart = value)
        }
        override suspend fun setTimezone(timezone: String, useDeviceTimezone: Boolean) {
            state.value = state.value.copy(timezone = timezone, useDeviceTimezone = useDeviceTimezone)
        }
        override suspend fun setAvatarUrl(value: String?, scope: String) {
            state.value = state.value.copy(avatarUrl = value, avatarScope = scope)
        }
        override suspend fun setDisplayName(value: String?) {
            state.value = state.value.copy(displayName = value)
        }
        override suspend fun setBiometricEnabled(value: Boolean) {
            biometric.value = value
        }
        override suspend fun applyFromServer(
            dateFormat: String,
            timeFormat: String,
            weekStart: Int,
            avatarUrl: String?,
            avatarScope: String,
            displayName: String?,
            germanStates: Set<String>,
            publicHolidaysEnabled: Boolean,
        ) {
            state.value = state.value.copy(dateFormat = dateFormat, timeFormat = timeFormat,
                weekStart = weekStart, avatarUrl = avatarUrl, avatarScope = avatarScope, displayName = displayName,
                germanStates = germanStates, publicHolidaysEnabled = publicHolidaysEnabled)
        }
    }

    // The fake retains API parameters even when a test does not inspect them.
    @Suppress("unused", "RedundantSuppression")
    private class FakeApi : com.timeleaf.data.network.TimeLeafApiStub() {
        val calls = mutableListOf<UpdateUserRequest>()
        var shouldThrow = false
        var shouldThrowOnAvatarUpload = false
        var nextUser: UserDto? = null
        var uploadResultUrl = "/api/v1/users/u1/avatar?v=server-version"
        var uploadUrl: String? = null
        var uploadAuthorization: String? = null
        var avatarUploadAttempts = 0
        var onAvatarUpload: (() -> Unit)? = null

        override suspend fun getUsersMe(): ApiResponse<UserDto> {
            val u = nextUser ?: throw IllegalStateException("no user staged")
            return ApiResponse(data = u, error = null)
        }

        override suspend fun uploadUserAvatar(
            url: String,
            authorization: String,
            sessionTag: AvatarUploadSessionTag,
            file: MultipartBody.Part,
        ): ApiResponse<UserAvatarUploadDto> {
            uploadUrl = url
            uploadAuthorization = authorization
            avatarUploadAttempts += 1
            if (shouldThrowOnAvatarUpload) throw RuntimeException("network down")
            onAvatarUpload?.invoke()
            return ApiResponse(UserAvatarUploadDto(uploadResultUrl), null)
        }

        override suspend fun updateMe(changes: Map<String, @JvmSuppressWildcards Any?>): ApiResponse<UserDto> =
            throw NotImplementedError("not used in ProfileViewModelTest")

        override suspend fun updateMe(changes: UpdateUserRequest): ApiResponse<UserDto> {
            calls += changes
            if (shouldThrow) throw RuntimeException("network down")
            return ApiResponse(
                data = UserDto(
                    id = "u1",
                    username = "xuser",
                    email = "x@example.com",
                    displayName = "X",
                    avatarUrl = null,
                    timezone = "UTC",
                    useBrowserTimezone = false,
                    dateFormat = changes.dateFormat ?: "auto",
                    timeFormat = changes.timeFormat ?: "auto",
                    weekStart = changes.weekStart ?: 1,
                    createdAt = "2026-01-01T00:00:00Z",
                    updatedAt = "2026-01-01T00:00:00Z",
                ),
                error = null,
            )
        }

        // Unused stubs --------------------------------------------------
        private fun unsupported(): Nothing = throw NotImplementedError("not used in ProfileViewModelTest")
        override suspend fun register(request: com.timeleaf.data.network.RegisterRequest) = unsupported()
        override suspend fun login(request: com.timeleaf.data.network.LoginRequest) = unsupported()
        override suspend fun refresh(request: com.timeleaf.data.network.RefreshRequest) = unsupported()
        override suspend fun logout(request: com.timeleaf.data.network.LogoutRequest) = unsupported()
        override suspend fun getMe() = unsupported()
        override suspend fun getCalendars() = unsupported()
        override suspend fun createCalendar(calendar: Map<String, @JvmSuppressWildcards Any?>) = unsupported()
        override suspend fun updateCalendar(id: String, changes: Map<String, @JvmSuppressWildcards Any?>) = unsupported()
        override suspend fun deleteCalendar(id: String): retrofit2.Response<Unit> = retrofit2.Response.success(null)
        override suspend fun getEvents(calendarId: String, start: String, end: String) = unsupported()
        override suspend fun searchEvents(query: String, limit: Int) = unsupported()
        override suspend fun createEvent(event: Map<String, Any?>) = unsupported()
        override suspend fun updateEvent(id: String, scope: String, occurrenceStart: String?, changes: Map<String, Any?>) = unsupported()
        override suspend fun deleteEvent(id: String, scope: String, occurrenceStart: String?, version: Int?) = unsupported()
        override suspend fun uploadEventAttachment(id: String, file: okhttp3.MultipartBody.Part) = unsupported()
        override suspend fun getEventAttachments(eventId: String) = unsupported()
        override suspend fun downloadEventAttachment(eventId: String, attachmentId: String) = unsupported()
        override suspend fun deleteEventAttachment(eventId: String, attachmentId: String) = unsupported()
        override suspend fun getTasks(status: String?, assignee: String?, calendarId: String?, due: String?) = unsupported()
        override suspend fun createTask(task: Map<String, Any?>) = unsupported()
        override suspend fun updateTask(
            id: String,
            scope: String,
            occurrenceDueDate: String?,
            changes: Map<String, @JvmSuppressWildcards Any?>,
        ) = unsupported()
        override suspend fun deleteTask(id: String, scope: String, occurrenceDueDate: String?, version: Int?) = unsupported()
        override suspend fun getSubtasks(taskId: String) = unsupported()
        override suspend fun createSubtask(taskId: String, body: Map<String, @JvmSuppressWildcards Any?>) = unsupported()
        override suspend fun updateSubtask(taskId: String, subId: String, body: Map<String, @JvmSuppressWildcards Any?>) = unsupported()
        override suspend fun deleteSubtask(taskId: String, subId: String) = unsupported()
        override suspend fun getTaskComments(taskId: String, limit: Int, offset: Int) = unsupported()
        override suspend fun createTaskComment(taskId: String, body: Map<String, @JvmSuppressWildcards Any?>) = unsupported()
        override suspend fun updateTaskComment(taskId: String, commentId: String, body: Map<String, @JvmSuppressWildcards Any?>) = unsupported()
        override suspend fun deleteTaskComment(taskId: String, commentId: String) = unsupported()
        override suspend fun getChanges(updatedAfter: String) = unsupported()
        override suspend fun getCalendarMembers(id: String) = unsupported()
        override suspend fun updateMemberRole(id: String, memberId: String, body: Map<String, String>) = unsupported()
        override suspend fun removeMember(id: String, memberId: String): retrofit2.Response<Unit> = retrofit2.Response.success(null)
        override suspend fun inviteUser(id: String, body: Map<String, String>) = unsupported()
        override suspend fun getPendingInvites() = unsupported()
        override suspend fun respondToInvite(id: String, inviteId: String, body: Map<String, String>) = unsupported()
        override suspend fun getNotifications(cursor: String?, limit: Int) = unsupported()
        override suspend fun markNotificationRead(id: String) = unsupported()
        override suspend fun markAllNotificationsRead() = unsupported()
        override suspend fun getUnreadNotificationCount() = unsupported()
        override suspend fun putPushDevice(request: PushDeviceUpsertRequest) = unsupported()
        override suspend fun deletePushDevice(instanceId: String): retrofit2.Response<Unit> = retrofit2.Response.success(null)
        override suspend fun getEventComments(eventId: String, cursor: String?, limit: Int?) = unsupported()
        override suspend fun createEventComment(eventId: String, request: com.timeleaf.data.network.CreateEventCommentRequest) = unsupported()
        override suspend fun updateEventComment(eventId: String, commentId: String, request: com.timeleaf.data.network.UpdateEventCommentRequest) = unsupported()
        override suspend fun deleteEventComment(eventId: String, commentId: String) = unsupported()
        override suspend fun getEventReactions(eventId: String) = unsupported()
        override suspend fun addEventReaction(eventId: String, request: com.timeleaf.data.network.AddReactionRequest) = unsupported()
        override suspend fun removeEventReaction(eventId: String, emoji: String) = unsupported()
        override suspend fun getMemos(calendarId: String) = unsupported()
        override suspend fun createMemo(calendarId: String, request: com.timeleaf.data.network.CreateMemoRequest) = unsupported()
        override suspend fun updateMemo(id: String, request: com.timeleaf.data.network.UpdateMemoRequest) = unsupported()
        override suspend fun deleteMemo(id: String): retrofit2.Response<Unit> = retrofit2.Response.success(null)
    }

    private class FakeAvatarStore : AvatarStore {
        var next: ByteArray? = byteArrayOf(1, 2, 3)
        var cleanupCount = 0
        val sources = mutableListOf<Uri>()
        override suspend fun prepareJpeg(source: Uri): ByteArray? {
            sources += source
            return next
        }
        override suspend fun clearLegacyCache() {
            cleanupCount += 1
        }
    }

    private class FakeAvatarSession : AvatarSession {
        var snapshot: AvatarSessionSnapshot? =
            AvatarSessionSnapshot("u1", "https://api.example.test", "test-token")

        override fun current(): AvatarSessionSnapshot? = snapshot
    }
}

/**
 * Sentinel context — never invoked because every member of
 * [UserPreferencesRepository] is overridden in the FakeRepo above.
 */
private fun nullContext(): android.content.Context = object : android.content.ContextWrapper(null) {}
