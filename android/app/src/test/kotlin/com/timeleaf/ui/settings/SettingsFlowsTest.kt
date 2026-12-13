package com.timeleaf.ui.settings

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.graphics.createBitmap
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.compose.rememberNavController
import androidx.navigation.NavController
import androidx.navigation.NavOptionsBuilder
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.ThemeMode
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.GroupDto
import com.timeleaf.data.network.GroupMemberDto
import com.timeleaf.data.network.NotificationPreferencesDto
import com.timeleaf.data.network.NotificationPushPreferencesDto
import com.timeleaf.data.network.PersonDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.repository.OfflineCachedOptions
import com.timeleaf.data.repository.OfflineCollaborationRepository
import com.timeleaf.data.repository.OfflinePersonDetails
import com.timeleaf.data.preferences.MonthDensity
import com.timeleaf.data.preferences.UserPreferencesRepository
import com.timeleaf.data.preferences.UserFormatPrefs
import com.timeleaf.data.repository.SubtaskRepository
import com.timeleaf.data.repository.SyncRepository
import com.timeleaf.data.sync.ForegroundSyncObserver
import com.timeleaf.data.sync.MutationQueue
import com.timeleaf.ui.BottomNavigationBar
import com.timeleaf.ui.Screen
import com.timeleaf.push.PushRegistration
import com.timeleaf.ui.UiEntryPoint
import com.timeleaf.ui.appContentModifier
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.shared.LocalLogoutNavigationGuard
import com.timeleaf.ui.shared.LogoutNavigationGuard
import com.timeleaf.ui.shared.UnsavedChangesGuard
import com.timeleaf.ui.shared.UnsavedChangesGuardDialog
import com.timeleaf.ui.theme.TimeLeafTheme
import com.timeleaf.ui.uiDeps
import com.timeleaf.ui.widgets.MonthCalendarWidget
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.verify
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import kotlin.reflect.KClass

/** Settings flows from issue #72: staged saves, explicit actions and leaving while a request runs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsFlowsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var api: TimeLeafApi
    private lateinit var deps: UiEntryPoint

    @Before
    fun setUp() {
        mockkObject(SessionStore)
        every { SessionStore.serverBaseUrl(any(), any()) } returns "https://example.invalid/"
        every { SessionStore.userId(any()) } returns "user-alex"
        every { SessionStore.displayName(any()) } returns "Alex"
        every { SessionStore.email(any()) } returns "alex@example.invalid"
        every { SessionStore.isAdmin(any()) } returns true
        api = mockk()
        deps = mockk()
        mockkStatic("com.timeleaf.ui.UiEntryPointKt")
        every { any<Context>().uiDeps() } returns deps
        every { deps.api() } returns api
        every { deps.pushRegistration() } returns PushRegistration(compose.activity.applicationContext)
        val offline = mockk<OfflineCollaborationRepository>(relaxed = true)
        every { deps.offlineCollaborationRepository() } returns offline
        coEvery { offline.people() } coAnswers {
            OfflineCachedOptions(api.getPeople().requiredData(), false, null)
        }
        coEvery { offline.groups() } coAnswers {
            OfflineCachedOptions(api.getGroups().requiredData(), false, null)
        }
        coEvery { offline.groupMembers(any()) } coAnswers {
            OfflineCachedOptions(api.getGroupMembers(firstArg()).requiredData(), false, null)
        }
        coEvery { offline.personDetails(any()) } coAnswers {
            val id = firstArg<String>()
            OfflineCachedOptions(
                OfflinePersonDetails(
                    id,
                    api.getPersonShares(id).requiredData(),
                    api.getPersonManagers(id).requiredData(),
                ),
                false,
                null,
            )
        }
        compose.runOnUiThread {
            val window = compose.activity.window
            WindowCompat.setDecorFitsSystemWindows(window, false)
            WindowInsetsControllerCompat(window, window.decorView).hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    @After
    fun tearDown() {
        unmockkObject(SessionStore)
        unmockkStatic("com.timeleaf.ui.UiEntryPointKt")
    }

    private fun content(
        guard: UnsavedChangesGuard = UnsavedChangesGuard(),
        fontScale: Float = 1f,
        darkTheme: Boolean = false,
        body: @Composable () -> Unit,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale), LocalUnsavedChangesGuard provides guard) {
                TimeLeafTheme(darkTheme = darkTheme) {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        body()
                        UnsavedChangesGuardDialog(guard)
                    }
                }
            }
        }
    }

    private fun stubGroup(members: List<GroupMemberDto>) {
        coEvery { api.getGroups() } returns ApiResponse(listOf(GroupDto("g1", "Family", "admin", "2026-01-01T00:00:00Z")), null)
        coEvery { api.getGroupMembers("g1") } returns ApiResponse(members, null)
        coEvery { api.getPeople() } returns ApiResponse(listOf(PersonDto("p-alex", "user-alex", "Alex", true)), null)
    }

    private val selfAdmin = GroupMemberDto("m1", "p-alex", "Alex", "admin", "editor", "2026-01-01T00:00:00Z")

    @Test
    fun saveBarOccupiesNoSpaceWhenCleanAndPreservesSavingAndValidationStates() {
        var dirty by mutableStateOf(false)
        var saving by mutableStateOf(false)
        var valid by mutableStateOf(true)
        content {
            SettingsScaffold(
                title = "Settings",
                onBack = null,
                bottomBar = {
                    SettingsSaveBar(
                        dirty,
                        saving,
                        onSave = {},
                        onDiscard = {},
                        modifier = Modifier.testTag("settings-save-bar"),
                        saveEnabled = valid,
                    )
                },
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding).testTag("settings-content"))
            }
        }

        compose.onNodeWithText("Save changes").assertDoesNotExist()
        compose.onNodeWithText("Discard").assertDoesNotExist()
        val cleanBottom = compose.onNodeWithTag("settings-content").getUnclippedBoundsInRoot().bottom
        compose.runOnIdle { dirty = true; valid = false }
        compose.onNodeWithText("Discard").assertIsDisplayed()
        compose.onNodeWithText("Save changes").assertIsNotEnabled()
        val dirtyBottom = compose.onNodeWithTag("settings-content").getUnclippedBoundsInRoot().bottom
        assertTrue("the dirty footer reserves space", dirtyBottom < cleanBottom)
        val saveBarBounds = compose.onNodeWithTag("settings-save-bar").getUnclippedBoundsInRoot()
        assertTrue(
            "the save bar stays within 64 dp at normal text size",
            (saveBarBounds.bottom - saveBarBounds.top) <= 64.dp,
        )
        val saveActionBounds = compose.onNodeWithText("Save changes").getUnclippedBoundsInRoot()
        assertTrue(
            "the save action keeps a 48 dp touch target",
            (saveActionBounds.bottom - saveActionBounds.top) >= 48.dp,
        )
        compose.runOnIdle { valid = true }
        compose.onNodeWithText("Save changes").assertIsEnabled()
        compose.runOnIdle { saving = true }
        compose.onNodeWithText("Saving…").assertIsNotEnabled()
        compose.onNodeWithText("Discard").assertDoesNotExist()
        compose.runOnIdle { dirty = false; saving = false }
        compose.onNodeWithText("Save changes").assertDoesNotExist()
        assertEquals(cleanBottom, compose.onNodeWithTag("settings-content").getUnclippedBoundsInRoot().bottom)
    }

    @Test
    fun settingsScaffoldKeepsSaveBarAndLastSettingAboveAppNavigation() {
        content {
            val navController = rememberNavController()
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                contentWindowInsets = WindowInsets(bottom = 24.dp),
                bottomBar = {
                    Box(Modifier.fillMaxWidth().testTag("app-navigation")) {
                        BottomNavigationBar(navController, Screen.Profile::class)
                    }
                },
            ) { outerPadding ->
                SettingsScaffold(
                    title = "Profile",
                    onBack = null,
                    modifier = Modifier.appContentModifier(outerPadding, Screen.Profile::class),
                    bottomBar = {
                        SettingsSaveBar(
                            isDirty = true,
                            saving = false,
                            onSave = {},
                            onDiscard = {},
                            modifier = Modifier.testTag("settings-save-bar"),
                        )
                    },
                ) { innerPadding ->
                    Column(
                        Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        repeat(24) { index ->
                            Text("Setting $index", Modifier.testTag("setting-$index").padding(8.dp))
                        }
                    }
                }
            }
        }

        compose.onNodeWithText("Settings").assertIsDisplayed()
        compose.onNodeWithText("Discard").assertIsDisplayed()
        compose.onNodeWithText("Setting 23").performScrollTo().assertIsDisplayed()
        val appNavigationTop = compose.onNodeWithTag("app-navigation").getUnclippedBoundsInRoot().top
        val saveBarBounds = compose.onNodeWithTag("settings-save-bar").getUnclippedBoundsInRoot()
        val lastSettingBounds = compose.onNodeWithText("Setting 23").getUnclippedBoundsInRoot()
        assertTrue("the sticky save bar stays above app navigation", saveBarBounds.bottom <= appNavigationTop)
        assertTrue("the last setting scrolls above the sticky save bar", lastSettingBounds.bottom <= saveBarBounds.top)
    }

    @Test
    fun nestedDetailRoutesConsumeNavigationAndImeInsetsBeforeNestedInsets() {
        var route by mutableStateOf<KClass<out Screen>>(Screen.Profile::class)
        var bottomInset by mutableIntStateOf(24)
        val insetRoutes = listOf(
            Screen.Profile::class,
            Screen.Admin::class,
            Screen.CalendarDetail::class,
            Screen.EventDetail::class,
        )
        content {
            Box(
                Modifier
                    .fillMaxSize()
                    .appContentModifier(PaddingValues(bottom = bottomInset.dp), route),
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets(bottom = bottomInset.dp))
                        .testTag("nested-insets"),
                )
            }
        }

        listOf(24, 320).forEach { inset ->
            insetRoutes.forEach { routeValue ->
                compose.runOnIdle {
                    route = routeValue
                    bottomInset = inset
                }
                val bottom = compose.onNodeWithTag("nested-insets").getUnclippedBoundsInRoot().bottom
                assertEquals(
                    "the nested ${routeValue.simpleName} page must not apply the $inset dp outer inset a second time",
                    (800 - inset).toFloat(),
                    bottom.value,
                    0.5f,
                )
            }
        }
    }

    @Test
    fun saveBarKeepsLongEnglishActionsVisibleAtLargeText() {
        assertSaveBarActionsRemainReachable("Discard", "Save changes")
    }

    @Test
    @Config(qualifiers = "de-rDE-w360dp-h800dp-mdpi")
    fun saveBarKeepsLongGermanActionsVisibleAtLargeText() {
        assertSaveBarActionsRemainReachable("Verwerfen", "Änderungen speichern")
    }

    @Test
    @Config(qualifiers = "es-rES-w360dp-h800dp-mdpi")
    fun saveBarKeepsSpanishActionsVisibleAtLargeText() {
        assertSaveBarActionsRemainReachable("Descartar", "Guardar cambios")
    }

    private fun assertSaveBarActionsRemainReachable(discardLabel: String, saveLabel: String) {
        var discarded = false
        var saved = false
        content(fontScale = 1.3f) {
            SettingsScaffold(
                title = "Settings",
                onBack = null,
                bottomBar = {
                    SettingsSaveBar(
                        isDirty = true,
                        saving = false,
                        onSave = { saved = true },
                        onDiscard = { discarded = true },
                    )
                },
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding))
            }
        }

        compose.onNodeWithText(discardLabel).assertIsDisplayed()
        compose.onNodeWithText(saveLabel).assertIsDisplayed()
        val discardBounds = compose.onNodeWithText(discardLabel).getUnclippedBoundsInRoot()
        val saveBounds = compose.onNodeWithText(saveLabel).getUnclippedBoundsInRoot()
        assertTrue("the Discard action remains at least 48 dp high", (discardBounds.bottom - discardBounds.top) >= 48.dp)
        assertTrue(
            "both translated actions stay within the screen width",
            discardBounds.left >= 0.dp && discardBounds.right <= 360.dp &&
                saveBounds.left >= 0.dp && saveBounds.right <= 360.dp,
        )
        assertTrue(
            "the translated actions do not overlap",
            discardBounds.right <= saveBounds.left || saveBounds.right <= discardBounds.left ||
                discardBounds.bottom <= saveBounds.top || saveBounds.bottom <= discardBounds.top,
        )
        assertTrue("the Save action remains at least 48 dp high", (saveBounds.bottom - saveBounds.top) >= 48.dp)
        compose.onNodeWithText(discardLabel).performClick()
        compose.onNodeWithText(saveLabel).performClick()
        compose.runOnIdle {
            assertTrue(discarded)
            assertTrue(saved)
        }
    }

    @Test
    fun personSaveFailureCanBeRetriedAndDiscardRestoresSavedValue() {
        var savedName = "Kim"
        var attempts = 0
        val gate = CompletableDeferred<Unit>()
        coEvery { api.getPeople() } coAnswers {
            ApiResponse(listOf(PersonDto("p-child", null, savedName, true)), null)
        }
        coEvery { api.getPersonManagers("p-child") } returns ApiResponse(emptyList(), null)
        coEvery { api.getPersonShares("p-child") } returns ApiResponse(emptyList(), null)
        coEvery { api.renamePerson("p-child", any()) } coAnswers {
            attempts++
            if (attempts == 1) {
                gate.await()
                throw IOException("offline")
            }
            savedName = "Kimberly"
            ApiResponse(PersonDto("p-child", null, savedName, true), null)
        }
        val guard = UnsavedChangesGuard()
        content(guard) { PersonDetailScreen(rememberNavController(), "p-child") }
        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Display name")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Save changes").assertDoesNotExist()
        compose.onNodeWithText("Display name").performScrollTo().performTextReplacement("Kimberly")
        compose.onNodeWithText("Save changes").assertIsEnabled().performClick()
        compose.waitUntil(5_000) { attempts == 1 }
        compose.onNodeWithText("Saving…").assertIsNotEnabled()
        gate.complete(Unit)
        compose.waitUntil(5_000) {
            compose.onAllNodes(androidx.compose.ui.test.hasText("Something went wrong", substring = true)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Display name").assertTextContains("Kimberly")
        compose.onNodeWithText("Discard").assertIsDisplayed()
        compose.onNodeWithText("Save changes").assertIsEnabled().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Saved")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Save changes").assertDoesNotExist()
        compose.onNodeWithText("Display name").performScrollTo().performTextReplacement("Unsaved name")
        compose.onNodeWithText("Discard").performClick()
        assertEquals("Kimberly", compose.onNodeWithText("Display name").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        compose.onNodeWithText("Save changes").assertDoesNotExist()
        compose.runOnIdle { assertFalse(guard.hasUnsavedChanges) }
    }

    @Test
    fun groupInviteRoleIsADefaultAndFailuresKeepInputWithoutFalseSavingState() {
        stubGroup(listOf(selfAdmin))
        val gate = CompletableDeferred<Unit>()
        var attempts = 0
        coEvery { api.addGroupMember("g1", any()) } coAnswers {
            attempts++
            gate.await()
            if (attempts == 1) throw IOException("offline")
            ApiResponse(GroupMemberDto("m2", "p-morgan", "Morgan", "member", "editor", null), null)
        }
        val guard = UnsavedChangesGuard()
        var left = 0
        content(guard) { GroupDetailScreen(rememberNavController(), "g1") }

        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Send invitation")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Everything is saved").assertDoesNotExist()
        compose.onNodeWithText("Save changes").assertDoesNotExist()

        // The invitation role is a reusable default, not an unsaved edit.
        compose.onNodeWithText("Reader").performScrollTo().performClick()
        compose.onNodeWithText("Editor").performClick()
        compose.onNodeWithText("Everything is saved").assertDoesNotExist()
        compose.onNodeWithText("Save changes").assertDoesNotExist()
        assertFalse(guard.hasUnsavedChanges)

        compose.onNodeWithText("Invite username").performScrollTo().performTextInput("morgan")
        compose.onNodeWithText("Send invitation").performScrollTo().performClick()
        compose.waitUntil(5_000) { attempts == 1 }

        // Leaving while the request runs is queued instead of blocked by a "saving" dialog.
        compose.runOnIdle { guard.requestLeave { left++ } }
        compose.runOnIdle {
            assertTrue(guard.leavePending)
            assertFalse(guard.confirmationVisible)
        }
        compose.onNodeWithText("Saving changes").assertDoesNotExist()

        gate.complete(Unit)
        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Something went wrong")).fetchSemanticsNodes().isNotEmpty() }
        compose.runOnIdle {
            assertEquals("a failed request must keep the user on the screen", 0, left)
            assertFalse(guard.leavePending)
        }
        compose.onNodeWithText("morgan").assertIsDisplayed()
        compose.onNodeWithText("Editor").assertIsDisplayed()
        compose.onNodeWithText("Send invitation").performScrollTo().assertIsEnabled().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Invitation sent")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("morgan").assertDoesNotExist()
        compose.onNodeWithText("Editor").assertIsDisplayed()
        compose.onNodeWithText("Everything is saved").assertDoesNotExist()
        compose.onNodeWithText("Save changes").assertDoesNotExist()
        assertFalse(guard.hasUnsavedChanges)
        assertFalse(guard.isSaving)
    }

    @Test
    fun groupInviteSucceedsButRefreshFailureIsReportedAsPartial() {
        stubGroup(listOf(selfAdmin))
        val gate = CompletableDeferred<Unit>()
        coEvery { api.addGroupMember("g1", any()) } coAnswers {
            gate.await()
            coEvery { api.getGroupMembers("g1") } throws IOException("offline")
            ApiResponse(GroupMemberDto("m2", "p-morgan", "Morgan", "member", "reader", null), null)
        }
        val guard = UnsavedChangesGuard()
        var left = 0
        content(guard) { GroupDetailScreen(rememberNavController(), "g1") }
        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Send invitation")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Invite username").performScrollTo().performTextInput("morgan")
        compose.onNodeWithText("Send invitation").performScrollTo().performClick()
        compose.runOnIdle { guard.requestLeave { left++ } }
        compose.runOnIdle { assertTrue(guard.leavePending) }
        gate.complete(Unit)
        compose.waitUntil(5_000) { left == 1 }
        compose.runOnIdle { assertEquals("the action completed, so a queued leave proceeds", 1, left) }
    }

    @Test
    fun groupRolesAreStagedAndSavedWithPartialSuccessReport() {
        val morgan = GroupMemberDto("m2", "p-morgan", "Morgan", "member", "reader", "2026-01-02T00:00:00Z")
        val mia = GroupMemberDto("m3", "p-mia", "Mia", "member", "reader", "2026-01-02T00:00:00Z")
        stubGroup(listOf(selfAdmin, morgan, mia))
        coEvery { api.changeGroupRole("g1", "m2", any()) } returns ApiResponse(mapOf("ok" to "true"), null)
        coEvery { api.changeGroupRole("g1", "m3", any()) } throws IOException("offline")
        val guard = UnsavedChangesGuard()
        content(guard) { GroupDetailScreen(rememberNavController(), "g1") }
        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Send invitation")).fetchSemanticsNodes().isNotEmpty() }

        // Two members with calendar role Reader, plus the invite default: pick the member rows.
        compose.onAllNodes(androidx.compose.ui.test.hasText("Reader"))[0].performScrollTo().performClick()
        compose.onNode(androidx.compose.ui.test.hasText("Editor") and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isPopup())).performClick()
        compose.onAllNodes(androidx.compose.ui.test.hasText("Reader"))[0].performScrollTo().performClick()
        compose.onNode(androidx.compose.ui.test.hasText("Editor") and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isPopup())).performClick()
        compose.runOnIdle { assertTrue(guard.hasUnsavedChanges) }
        compose.onNodeWithText("Discard").assertIsDisplayed()

        compose.onNodeWithText("Save changes").assertIsEnabled().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Settings saved (1/2)", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Calendar role for Mia", substring = true).assertExists()
        assertTrue("the failed change stays staged", guard.hasUnsavedChanges)
        compose.onNodeWithText("Save changes").assertIsEnabled()
    }

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-mdpi")
    fun groupDetailRendersAtWideLayoutWithLargeFont() {
        val morgan = GroupMemberDto("m2", "p-morgan", "Morgan with a very long display name", "member", "reader", "2026-01-02T00:00:00Z")
        stubGroup(listOf(selfAdmin, morgan))
        content(fontScale = 1.3f) { GroupDetailScreen(rememberNavController(), "g1") }
        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Send invitation")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Morgan with a very long display name").assertIsDisplayed()
        compose.onNodeWithText("Everything is saved").assertDoesNotExist()
        compose.onNodeWithText("Save changes").assertDoesNotExist()
        compose.onNodeWithText("Send invitation").performScrollTo().assertIsDisplayed()
        screenshot("group-detail", 480, 900, 1.3f)
    }

    @Test
    fun personDetailStagesNameAndPrivacyAndOffersSaveAndLeave() {
        val child = PersonDto("p-child", null, "Kim", true)
        val other = PersonDto("p-morgan", "user-morgan", "Morgan", false)
        coEvery { api.getPeople() } returns ApiResponse(listOf(PersonDto("p-alex", "user-alex", "Alex", true), child, other), null)
        coEvery { api.getPersonManagers("p-child") } returns ApiResponse(emptyList(), null)
        coEvery { api.getPersonShares("p-child") } returns ApiResponse(emptyList(), null)
        coEvery { api.renamePerson("p-child", any()) } returns ApiResponse(child.copy(displayName = "Kimberly"), null)
        val guard = UnsavedChangesGuard()
        var left = 0
        content(guard) { PersonDetailScreen(rememberNavController(), "p-child") }
        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Display name")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Everything is saved").assertDoesNotExist()
        compose.onNodeWithText("Save changes").assertDoesNotExist()
        compose.runOnIdle { guard.requestLeave { left++ } }
        compose.runOnIdle { assertEquals(1, left); assertFalse(guard.confirmationVisible) }
        compose.onNodeWithText("Display name").performScrollTo().performTextInput("berly")
        compose.runOnIdle { assertTrue(guard.hasUnsavedChanges) }

        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Save and leave").assertIsDisplayed()
        compose.onNodeWithText("Leave without saving").assertIsDisplayed()
        compose.onNodeWithText("Continue editing").performClick()
        compose.runOnIdle { guard.requestLeave { left++ } }
        compose.onNodeWithText("Save and leave").assertIsDisplayed()
        compose.onNodeWithText("Leave without saving").assertIsDisplayed()
        compose.onNodeWithText("Continue editing").assertIsDisplayed()
        compose.onNodeWithText("Save and leave").performClick()
        compose.waitUntil(5_000) { left == 2 }
        screenshot("person-detail", 360, 800, 1f)
    }

    @Test
    fun appearanceSaveThenBackNavigatesOnceWhenWidgetRefreshCompletes() {
        every { SessionStore.themeMode(any()) } returns ThemeMode.SYSTEM
        every { SessionStore.setThemeMode(any(), any()) } returns Unit
        val repository = mockk<UserPreferencesRepository>()
        coEvery { repository.setMonthDensity(MonthDensity.COMPACT) } returns Unit
        val refreshStarted = CompletableDeferred<Unit>()
        val finishRefresh = CompletableDeferred<Unit>()
        mockkObject(MonthCalendarWidget.Companion)
        coEvery { MonthCalendarWidget.refreshAll(any(), false) } coAnswers {
            refreshStarted.complete(Unit)
            finishRefresh.await()
        }

        val guard = UnsavedChangesGuard()
        var firstLeaveCount = 0
        var secondLeaveCount = 0
        try {
            content(guard) {
                CompositionLocalProvider(LocalUserPreferences provides UserFormatPrefs.DEFAULT) {
                    AppearanceScreen(rememberNavController(), ThemeMode.SYSTEM, {}, repository)
                }
            }
            compose.onNodeWithText("Compact").performClick()
            compose.onNodeWithText("Save changes").performClick()
            compose.waitUntil(5_000) { refreshStarted.isCompleted }
            compose.runOnIdle {
                guard.requestLeave { firstLeaveCount++ }
                guard.requestLeave { secondLeaveCount++ }
            }
            assertTrue(guard.leavePending)

            finishRefresh.complete(Unit)
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("Saved").fetchSemanticsNodes().isNotEmpty()
            }
            compose.waitUntil(5_000) { !guard.isSaving }
            compose.runOnIdle {
                assertFalse("the completed save must clear its pending leave", guard.leavePending)
                assertEquals(1, firstLeaveCount)
                assertEquals(0, secondLeaveCount)
            }
        } finally {
            finishRefresh.cancel()
            unmockkObject(MonthCalendarWidget.Companion)
        }
    }

    @Test
    fun appearanceSaveStayHereCancelsQueuedBackNavigation() {
        every { SessionStore.themeMode(any()) } returns ThemeMode.SYSTEM
        every { SessionStore.setThemeMode(any(), any()) } returns Unit
        val repository = mockk<UserPreferencesRepository>()
        coEvery { repository.setMonthDensity(MonthDensity.COMPACT) } returns Unit
        val refreshStarted = CompletableDeferred<Unit>()
        val finishRefresh = CompletableDeferred<Unit>()
        mockkObject(MonthCalendarWidget.Companion)
        coEvery { MonthCalendarWidget.refreshAll(any(), false) } coAnswers {
            refreshStarted.complete(Unit)
            finishRefresh.await()
        }

        val guard = UnsavedChangesGuard()
        var left = 0
        try {
            content(guard) {
                CompositionLocalProvider(LocalUserPreferences provides UserFormatPrefs.DEFAULT) {
                    AppearanceScreen(rememberNavController(), ThemeMode.SYSTEM, {}, repository)
                }
            }
            compose.onNodeWithText("Compact").performClick()
            compose.onNodeWithText("Save changes").performClick()
            compose.waitUntil(5_000) { refreshStarted.isCompleted }
            compose.runOnIdle { guard.requestLeave { left++ } }
            compose.onNodeWithText("Stay here").performClick()
            finishRefresh.complete(Unit)

            compose.waitUntil(5_000) { !guard.isSaving }
            compose.runOnIdle {
                assertFalse(guard.leavePending)
                assertEquals(0, left)
            }
        } finally {
            finishRefresh.cancel()
            unmockkObject(MonthCalendarWidget.Companion)
        }
    }

    @Test
    fun appearanceSaveStalledInWidgetRefreshEndsPendingBackWithinFiveSeconds() {
        every { SessionStore.themeMode(any()) } returns ThemeMode.SYSTEM
        every { SessionStore.setThemeMode(any(), any()) } returns Unit
        val repository = mockk<UserPreferencesRepository>()
        var persistCalls = 0
        coEvery { repository.setMonthDensity(MonthDensity.COMPACT) } coAnswers { persistCalls++ }
        val refreshStarted = CompletableDeferred<Unit>()
        val stalledRefresh = CompletableDeferred<Unit>()
        var refreshCalls = 0
        mockkObject(MonthCalendarWidget.Companion)
        coEvery { MonthCalendarWidget.refreshAll(any(), false) } coAnswers {
            refreshCalls++
            refreshStarted.complete(Unit)
            if (refreshCalls == 1) stalledRefresh.await()
        }

        val guard = UnsavedChangesGuard()
        var left = 0
        try {
            content(guard) {
                CompositionLocalProvider(LocalUserPreferences provides UserFormatPrefs.DEFAULT) {
                    AppearanceScreen(rememberNavController(), ThemeMode.SYSTEM, {}, repository)
                }
            }
            compose.onNodeWithText("Compact").performClick()
            compose.onNodeWithText("Save changes").performClick()
            compose.waitUntil(5_000) { refreshStarted.isCompleted }
            val backRequestedAtNanos = System.nanoTime()
            compose.runOnIdle { guard.requestLeave { left++ } }
            assertTrue(guard.leavePending)

            compose.waitUntil(6_000) { !guard.leavePending && !guard.isSaving }
            val elapsedMillis = (System.nanoTime() - backRequestedAtNanos) / 1_000_000
            assertTrue("the appearance result took $elapsedMillis ms, exceeding five seconds", elapsedMillis <= 5_000)
            assertEquals("a stalled refresh must not leave the back request pending", 0, left)
            assertEquals(1, persistCalls)
            assertEquals(1, refreshCalls)
            compose.onNodeWithText("Month density is saved, but widgets could not be refreshed. Retry the widget update.").assertIsDisplayed()
            compose.onNodeWithText("Retry").performClick()
            compose.waitUntil(5_000) { !guard.isSaving && refreshCalls == 2 }
            assertEquals("retrying the partial failure must not persist the density again", 1, persistCalls)
            assertEquals(0, left)
        } finally {
            stalledRefresh.cancel()
            unmockkObject(MonthCalendarWidget.Companion)
        }
    }

    @Test
    fun settingsHomeShowsTaskGroupsAndRendersAtLargeFont() {
        content(fontScale = 1.3f) {
            CompositionLocalProvider(LocalUserPreferences provides UserFormatPrefs.DEFAULT) {
                SettingsScreen(rememberNavController(), ThemeMode.SYSTEM)
            }
        }
        listOf("Profile", "Appearance", "Manage calendars", "People and groups", "Administration", "Sync now", "Sign Out").forEach { label ->
            compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithText("Push notification preferences").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Theme").assertDoesNotExist()
        compose.onNodeWithText("Month event density").assertDoesNotExist()
        compose.onNodeWithText("New events").assertDoesNotExist()
        coVerify(exactly = 0) { api.getNotificationPreferences() }
        screenshot("settings-home", 360, 800, 1.3f)
    }

    @Test
    fun settingsHomeShowsCurrentProfileImage() {
        val avatar = File(compose.activity.cacheDir, "settings-profile.jpg")
        avatar.outputStream().use {
            createBitmap(4, 4, Bitmap.Config.ARGB_8888)
                .compress(Bitmap.CompressFormat.JPEG, 90, it)
        }
        val prefs = UserFormatPrefs.DEFAULT.copy(
            avatarUrl = avatar.toURI().toString(),
            avatarScope = "https://example.invalid|user-alex",
            displayName = "Alex",
        )
        content {
            CompositionLocalProvider(LocalUserPreferences provides prefs) {
                SettingsScreen(rememberNavController(), ThemeMode.SYSTEM)
            }
        }

        compose.waitUntil(5_000) {
            compose.onAllNodesWithTag(
                "settings_account_avatar_image",
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("settings_account_avatar_initial", useUnmergedTree = true)
            .assertDoesNotExist()
    }

    @Test
    fun silentLogoutBlocksDuplicateNavigationAndBackWhilePreparationIsDeferred() {
        val flushStarted = CompletableDeferred<Unit>()
        val finishFlush = CompletableDeferred<Unit>()
        val mutationQueue = mockk<MutationQueue>()
        val subtaskRepository = mockk<SubtaskRepository>()
        val syncRepository = mockk<SyncRepository>()
        val foregroundSync = mockk<ForegroundSyncObserver>()
        val navController = mockk<NavController>(relaxed = true)
        val logoutGuard = LogoutNavigationGuard()
        every { deps.mutationQueue() } returns mutationQueue
        every { deps.subtaskRepository() } returns subtaskRepository
        every { deps.syncRepository() } returns syncRepository
        every { deps.foregroundSync() } returns foregroundSync
        coEvery { mutationQueue.flush() } coAnswers {
            flushStarted.complete(Unit)
            finishFlush.await()
        }
        coEvery { subtaskRepository.flushPendingChanges() } returns Unit
        coEvery { mutationQueue.hasPendingChanges() } returns false
        coEvery { subtaskRepository.hasPendingChanges() } returns false
        every { syncRepository.cancelSync() } returns Unit
        coEvery { syncRepository.resetLocalStateForEnvironmentSwitch() } returns Unit
        every { foregroundSync.stop() } returns Unit
        every { SessionStore.refreshToken(any()) } returns null
        every { SessionStore.clear(any()) } returns Unit

        content {
            CompositionLocalProvider(
                LocalUserPreferences provides UserFormatPrefs.DEFAULT,
                LocalLogoutNavigationGuard provides logoutGuard,
            ) {
                Column {
                    Box(Modifier.weight(1f)) {
                        SettingsScreen(navController, ThemeMode.SYSTEM)
                    }
                    BottomNavigationBar(navController, Screen.Settings::class)
                }
            }
        }

        compose.onNodeWithText("Sign Out").performScrollTo().performClick()
        compose.onAllNodesWithText("Sign Out").onLast().performClick()
        compose.waitUntil(5_000) { flushStarted.isCompleted }

        compose.onNodeWithText("Syncing offline changes…").assertDoesNotExist()
        compose.onNodeWithText("Sign Out").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Profile").performScrollTo().assertIsNotEnabled()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Calendar").performClick()
        verify(exactly = 0) { navController.navigate(any<Screen>(), any<NavOptionsBuilder.() -> Unit>()) }
        io.mockk.coVerify(exactly = 1) { mutationQueue.flush() }

        finishFlush.complete(Unit)
        compose.waitUntil(5_000) {
            runCatching { verify(atLeast = 1) { SessionStore.clear(any()) } }.isSuccess
        }
    }

    @Test
    fun pendingLogoutWarningRetainsCancelAndDiscardChoices() {
        val mutationQueue = mockk<MutationQueue>()
        val subtaskRepository = mockk<SubtaskRepository>()
        val syncRepository = mockk<SyncRepository>()
        val foregroundSync = mockk<ForegroundSyncObserver>()
        val navController = mockk<NavController>(relaxed = true)
        val logoutGuard = LogoutNavigationGuard()
        every { deps.mutationQueue() } returns mutationQueue
        every { deps.subtaskRepository() } returns subtaskRepository
        every { deps.syncRepository() } returns syncRepository
        every { deps.foregroundSync() } returns foregroundSync
        coEvery { mutationQueue.flush() } returns Unit
        coEvery { subtaskRepository.flushPendingChanges() } returns Unit
        coEvery { mutationQueue.hasPendingChanges() } returns true
        every { syncRepository.cancelSync() } returns Unit
        coEvery { syncRepository.resetLocalStateForEnvironmentSwitch() } returns Unit
        every { foregroundSync.stop() } returns Unit
        every { SessionStore.refreshToken(any()) } returns null
        every { SessionStore.clear(any()) } returns Unit

        content {
            CompositionLocalProvider(
                LocalUserPreferences provides UserFormatPrefs.DEFAULT,
                LocalLogoutNavigationGuard provides logoutGuard,
            ) {
                SettingsScreen(navController, ThemeMode.SYSTEM)
            }
        }

        compose.onNodeWithText("Sign Out").performScrollTo().performClick()
        compose.onAllNodesWithText("Sign Out").onLast().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Unsynced changes").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        compose.onNodeWithText("Discard and sign out").assertIsDisplayed()
        compose.runOnIdle { assertTrue(logoutGuard.isBlocked) }
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertFalse(logoutGuard.isBlocked) }
        verify(exactly = 0) { SessionStore.clear(any()) }

        compose.onNodeWithText("Sign Out").performScrollTo().performClick()
        compose.onAllNodesWithText("Sign Out").onLast().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Unsynced changes").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Discard and sign out").performClick()
        compose.waitUntil(5_000) {
            runCatching { verify(atLeast = 1) { SessionStore.clear(any()) } }.isSuccess
        }
        io.mockk.coVerify(exactly = 2) {
            mutationQueue.flush()
            subtaskRepository.flushPendingChanges()
        }
    }

    @Test
    fun pushPreferencesStageDiscardAndBatchSaveWithoutAutosave() {
        val initial = NotificationPushPreferencesDto()
        val saved = initial.copy(newEvent = false, eventUpdate = false)
        coEvery { api.getNotificationPreferences() } returns ApiResponse(NotificationPreferencesDto(initial), null)
        coEvery { api.saveNotificationPreferences(any()) } returns ApiResponse(NotificationPreferencesDto(saved), null)
        val guard = UnsavedChangesGuard()
        content(guard) { PushNotificationsScreen(rememberNavController()) }
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("New events").fetchSemanticsNodes().isNotEmpty()
        }

        listOf(
            "New events", "Event changes", "Calendar invitations", "Reminders",
            "Task assignment changes", "Event comments and reactions", "Calendar membership changes",
        ).forEach { compose.onNodeWithText(it, useUnmergedTree = true).performScrollTo().assertIsDisplayed() }
        compose.onNodeWithText("Save changes").assertDoesNotExist()

        compose.onNode(androidx.compose.ui.test.hasText("New events") and androidx.compose.ui.test.hasClickAction()).performScrollTo().performClick()
        compose.onNode(androidx.compose.ui.test.hasText("Event changes") and androidx.compose.ui.test.hasClickAction()).performScrollTo().performClick()
        coVerify(exactly = 0) { api.saveNotificationPreferences(any()) }
        compose.onNodeWithText("Save changes").assertIsEnabled()
        compose.runOnIdle { assertTrue(guard.hasUnsavedChanges) }

        compose.onNodeWithText("Discard").performClick()
        compose.onNodeWithText("Save changes").assertDoesNotExist()
        compose.runOnIdle { assertFalse(guard.hasUnsavedChanges) }

        compose.onNode(androidx.compose.ui.test.hasText("New events") and androidx.compose.ui.test.hasClickAction()).performScrollTo().performClick()
        compose.onNode(androidx.compose.ui.test.hasText("Event changes") and androidx.compose.ui.test.hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText("Save changes").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Notification preferences saved.").fetchSemanticsNodes().isNotEmpty()
        }
        coVerify(exactly = 1) {
            api.saveNotificationPreferences(NotificationPreferencesDto(saved))
        }
        compose.onNodeWithText("Save changes").assertDoesNotExist()
        compose.runOnIdle { assertFalse(guard.hasUnsavedChanges) }
    }

    @Test
    fun pushSaveFailureKeepsDraftEnablesRetryAndHereStayOnlyCancelsPendingLeave() {
        val initial = NotificationPushPreferencesDto()
        var attempts = 0
        val firstSave = CompletableDeferred<Unit>()
        coEvery { api.getNotificationPreferences() } returns ApiResponse(NotificationPreferencesDto(initial), null)
        coEvery { api.saveNotificationPreferences(any()) } coAnswers {
            attempts++
            if (attempts == 1) {
                firstSave.await()
                throw IOException("offline")
            }
            ApiResponse(NotificationPreferencesDto(initial.copy(newEvent = false)), null)
        }
        val guard = UnsavedChangesGuard()
        var left = 0
        content(guard) { PushNotificationsScreen(rememberNavController()) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("New events").fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithText("New events").performScrollTo().performClick()
        compose.onNodeWithText("Save changes").performClick()
        compose.waitUntil(5_000) { attempts == 1 }
        compose.onNode(androidx.compose.ui.test.hasText("New events") and androidx.compose.ui.test.hasClickAction())
            .assertIsNotEnabled()
        compose.onNodeWithText("Saving…").assertIsNotEnabled()
        compose.runOnIdle { guard.requestLeave { left++ } }
        compose.runOnIdle {
            assertTrue(
                "Expected queued leave: saving=${guard.isSaving}, dirty=${guard.hasUnsavedChanges}, confirmation=${guard.confirmationVisible}",
                guard.leavePending,
            )
        }
        compose.onNodeWithText("Stay here").performClick()
        firstSave.complete(Unit)

        compose.waitUntil(5_000) {
            compose.onAllNodes(
                androidx.compose.ui.test.hasText("Notification preferences could not be loaded or saved.", substring = true),
            )
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.runOnIdle {
            assertEquals(0, left)
            assertFalse(guard.isSaving)
            assertTrue(guard.hasUnsavedChanges)
            assertFalse(guard.leavePending)
        }
        compose.onNode(androidx.compose.ui.test.hasText("New events") and androidx.compose.ui.test.hasClickAction())
            .assertIsEnabled()
        compose.onNodeWithText("Retry").performClick()
        compose.waitUntil(5_000) { attempts == 2 && !guard.isSaving }
        compose.runOnIdle { assertEquals(0, left); assertFalse(guard.hasUnsavedChanges) }
    }

    @Test
    fun pushSaveAndLeaveQueuesOnceAndFailureDoesNotNavigate() {
        val initial = NotificationPushPreferencesDto()
        val finishFirst = CompletableDeferred<Unit>()
        var attempts = 0
        coEvery { api.getNotificationPreferences() } returns ApiResponse(NotificationPreferencesDto(initial), null)
        coEvery { api.saveNotificationPreferences(any()) } coAnswers {
            attempts++
            if (attempts == 1) {
                finishFirst.await()
                throw IOException("offline")
            }
            ApiResponse(NotificationPreferencesDto(initial.copy(newEvent = false)), null)
        }
        val guard = UnsavedChangesGuard()
        var left = 0
        content(guard) { PushNotificationsScreen(rememberNavController()) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("New events").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("New events").performScrollTo().performClick()
        compose.runOnIdle { guard.requestLeave { left++ } }
        compose.onNodeWithText("Save and leave").performClick()
        compose.waitUntil(5_000) { attempts == 1 }
        compose.runOnIdle {
            guard.requestLeave { left++ }
            guard.requestLeave { left++ }
            assertTrue(guard.leavePending)
        }
        finishFirst.complete(Unit)
        compose.waitUntil(5_000) {
            !guard.isSaving && compose.onAllNodesWithText("Save changes").fetchSemanticsNodes().isNotEmpty()
        }
        compose.runOnIdle {
            assertEquals("failed save must not leave", 0, left)
            assertFalse(guard.leavePending)
            assertTrue(guard.hasUnsavedChanges)
            assertFalse(guard.isSaving)
        }

        compose.runOnIdle { guard.requestLeave { left++ } }
        compose.onNodeWithText("Save and leave").performClick()
        compose.waitUntil(5_000) { attempts == 2 && !guard.isSaving }
        compose.waitUntil(5_000) { left == 1 }
        compose.runOnIdle { assertFalse(guard.leavePending) }
    }

    @Test
    fun pushPreferencesLoadFailureOffersRetryBeforeEditing() {
        var loadAttempts = 0
        coEvery { api.getNotificationPreferences() } coAnswers {
            loadAttempts++
            if (loadAttempts == 1) throw IOException("offline")
            ApiResponse(NotificationPreferencesDto(NotificationPushPreferencesDto()), null)
        }
        val guard = UnsavedChangesGuard()
        var left = 0
        content(guard) { PushNotificationsScreen(rememberNavController()) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Retry").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("New events").assertDoesNotExist()
        compose.runOnIdle {
            guard.requestLeave { left++ }
            assertEquals(1, left)
        }
        compose.onNodeWithText("Retry").performClick()
        compose.waitUntil(5_000) { loadAttempts == 2 }
        compose.onNodeWithText("New events").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "en-rUS-w480dp-h900dp-night-mdpi")
    fun pushPreferencesStayAccessibleInDarkWideLargeText() {
        coEvery { api.getNotificationPreferences() } returns ApiResponse(
            NotificationPreferencesDto(NotificationPushPreferencesDto()),
            null,
        )
        content(fontScale = 1.3f, darkTheme = true) { PushNotificationsScreen(rememberNavController()) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("New events").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("New events").performScrollTo().performClick()
        compose.onNodeWithText("Discard").assertIsDisplayed()
        compose.onNodeWithText("Save changes").assertIsDisplayed()
        compose.onNode(androidx.compose.ui.test.hasText("New events") and androidx.compose.ui.test.hasClickAction())
            .assertIsEnabled()
        screenshot("push-preferences", 480, 900, 1.3f)
    }

    private fun screenshot(surface: String, width: Int, height: Int, fontScale: Float) {
        compose.waitForIdle()
        lateinit var bitmap: Bitmap
        compose.runOnIdle {
            val view = compose.activity.findViewById<View>(android.R.id.content)
            bitmap = createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
        }
        assertEquals(width, bitmap.width)
        assertEquals(height, bitmap.height)
        val output = File("build/reports/design/$surface-${width}x$height-light-font$fontScale.png")
        assertTrue(output.parentFile!!.let { it.isDirectory || it.mkdirs() })
        output.outputStream().use { stream -> assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) }
    }
}
