package com.timeleaf.ui.event

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.timeleaf.R
import com.timeleaf.data.network.EventAttachmentDto
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EventAttachmentRowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `unsaved attachment offers explicit offline save`() {
        var saved = 0
        compose.setContent {
            MaterialTheme {
                AttachmentRow(
                    attachment = attachment(),
                    disabled = false,
                    busy = false,
                    canDelete = false,
                    savedOffline = false,
                    onOpen = {},
                    onShare = {},
                    onSaveOffline = { saved++ },
                    onRemoveLocalCopy = {},
                    onDelete = {},
                )
            }
        }

        compose.onNodeWithContentDescription("agenda.pdf").performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.event_file_save_offline)).assertIsDisplayed().performClick()

        assertEquals(1, saved)
    }

    @Test
    fun `offline copy status and local removal remain separate from server deletion`() {
        var localRemovals = 0
        var serverDeletes = 0
        compose.setContent {
            MaterialTheme {
                AttachmentRow(
                    attachment = attachment(),
                    disabled = false,
                    busy = false,
                    canDelete = true,
                    savedOffline = true,
                    onOpen = {},
                    onShare = {},
                    onSaveOffline = {},
                    onRemoveLocalCopy = { localRemovals++ },
                    onDelete = { serverDeletes++ },
                )
            }
        }

        compose.onNodeWithText(compose.activity.getString(R.string.event_file_offline_available)).assertIsDisplayed()
        compose.onNodeWithContentDescription("agenda.pdf").performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.event_file_remove_local_copy)).performClick()
        assertEquals(1, localRemovals)
        assertEquals(0, serverDeletes)

        compose.onNodeWithContentDescription("agenda.pdf").performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.event_file_delete)).performClick()
        assertEquals(1, localRemovals)
        assertEquals(1, serverDeletes)
    }

    private fun attachment() = EventAttachmentDto(
        id = "file-1",
        eventId = "event-1",
        uploadedBy = "user-1",
        originalName = "agenda.pdf",
        mimeType = "application/pdf",
        sizeBytes = 3,
        checksumSha256 = null,
        createdAt = "2026-11-16T00:00:00Z",
    )
}
