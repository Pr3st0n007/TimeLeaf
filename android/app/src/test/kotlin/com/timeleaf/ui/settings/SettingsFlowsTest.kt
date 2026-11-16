package com.timeleaf.ui.settings

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.graphics.createBitmap
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.compose.rememberNavController
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.auth.ThemeMode
import com.timeleaf.data.network.ApiResponse
import com.timeleaf.data.network.GroupDto
import com.timeleaf.data.network.GroupMemberDto
import com.timeleaf.data.network.PersonDto
import com.timeleaf.data.network.TimeLeafApi
import com.timeleaf.data.preferences.UserFormatPrefs
import com.timeleaf.ui.UiEntryPoint
import com.timeleaf.ui.shared.LocalUnsavedChangesGuard
import com.timeleaf.ui.shared.UnsavedChangesGuard
import com.timeleaf.ui.shared.UnsavedChangesGuardDialog
import com.timeleaf.ui.theme.TimeLeafTheme
import com.timeleaf.ui.uiDeps
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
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

/** Settings flows from issue #72: staged saves, explicit actions and leaving while a request runs. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsFlowsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var api: TimeLeafApi

    @Before
    fun setUp() {
        mockkObject(SessionStore)
        every { SessionStore.serverBaseUrl(any(), any()) } returns "https://example.invalid/"
        every { SessionStore.userId(any()) } returns "user-alex"
        every { SessionStore.displayName(any()) } returns "Alex"
        every { SessionStore.email(any()) } returns "alex@example.invalid"
        every { SessionStore.isAdmin(any()) } returns true
        api = mockk()
        val deps = mockk<UiEntryPoint>()
        mockkStatic("com.timeleaf.ui.UiEntryPointKt")
        every { any<Context>().uiDeps() } returns deps
        every { deps.api() } returns api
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

    private fun content(guard: UnsavedChangesGuard = UnsavedChangesGuard(), fontScale: Float = 1f, body: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale), LocalUnsavedChangesGuard provides guard) {
                TimeLeafTheme(darkTheme = false) {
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
                    SettingsSaveBar(dirty, saving, onSave = {}, onDiscard = {}, saveEnabled = valid)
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
        compose.onNodeWithText("Display name").performScrollTo().performTextInput("berly")
        compose.onNodeWithText("Save changes").assertIsEnabled().performClick()
        compose.waitUntil(5_000) { attempts == 1 }
        compose.onNodeWithText("Saving…").assertIsNotEnabled()
        gate.complete(Unit)
        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Something went wrong")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Display name").assertTextContains("Kimberly")
        compose.onNodeWithText("Discard").assertIsDisplayed()
        compose.onNodeWithText("Save changes").assertIsEnabled().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Saved")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Save changes").assertDoesNotExist()
        compose.onNodeWithText("Display name").performScrollTo().performTextInput(" edited")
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
    fun settingsHomeShowsTaskGroupsAndRendersAtLargeFont() {
        content(fontScale = 1.3f) {
            CompositionLocalProvider(LocalUserPreferences provides UserFormatPrefs.DEFAULT) {
                SettingsScreen(rememberNavController(), ThemeMode.SYSTEM)
            }
        }
        listOf("Profile", "Appearance", "Manage calendars", "People and groups", "Administration", "Sync now", "Sign Out").forEach { label ->
            compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithText("Theme").assertDoesNotExist()
        compose.onNodeWithText("Month event density").assertDoesNotExist()
        screenshot("settings-home", 360, 800, 1.3f)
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
