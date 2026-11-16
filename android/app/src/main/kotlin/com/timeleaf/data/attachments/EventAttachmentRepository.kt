package com.timeleaf.data.attachments

import android.content.Context
import com.timeleaf.BuildConfig
import com.timeleaf.data.auth.SessionStore
import com.timeleaf.data.network.EventAttachmentDto
import com.timeleaf.data.network.TimeLeafApi
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Singleton
class EventAttachmentRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val api: TimeLeafApi,
) {
    private val store = EventAttachmentStore(context)

    suspend fun saveOffline(attachment: EventAttachmentDto): SavedEventAttachment = withContext(Dispatchers.IO) {
        val identity = activeIdentity() ?: throw IOException("Sign in to save this attachment")
        val response = api.downloadEventAttachment(attachment.eventId, attachment.id)
        if (!response.isSuccessful) {
            response.errorBody()?.close()
            throw IOException("Attachment download failed")
        }
        val body = response.body() ?: throw IOException("Attachment download was empty")
        body.use {
            val saved = store.save(
                identity = identity,
                attachment = attachment,
                mimeType = attachment.mimeType.ifBlank {
                    body.contentType()?.let { type -> "${type.type}/${type.subtype}" } ?: "application/octet-stream"
                },
                contentLength = body.contentLength(),
                stillAuthorized = { activeIdentity() == identity },
            ) { temporaryFile ->
                body.byteStream().use { input ->
                    temporaryFile.outputStream().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                }
            }
            if (activeIdentity() != identity) {
                store.remove(identity, attachment.eventId, attachment.id)
                throw IOException("The signed-in account changed during download")
            }
            saved
        }
    }

    suspend fun savedCopies(eventId: String): List<SavedEventAttachment> = withContext(Dispatchers.IO) {
        activeIdentity()?.let { store.list(it, eventId) }.orEmpty()
    }

    suspend fun savedCopy(eventId: String, attachmentId: String): SavedEventAttachment? = withContext(Dispatchers.IO) {
        activeIdentity()?.let { store.find(it, eventId, attachmentId) }
    }

    suspend fun removeLocalCopy(eventId: String, attachmentId: String) = withContext(Dispatchers.IO) {
        activeIdentity()?.let { store.remove(it, eventId, attachmentId) }
    }

    suspend fun removeEventCopies(eventId: String) = withContext(Dispatchers.IO) {
        activeIdentity()?.let { store.removeEvent(it, eventId) }
    }

    suspend fun reconcile(eventId: String, authorizedAttachments: List<EventAttachmentDto>) = withContext(Dispatchers.IO) {
        activeIdentity()?.let { store.reconcile(it, eventId, authorizedAttachments) }
    }

    private fun activeIdentity(): EventAttachmentIdentity? {
        if (!SessionStore.hasSession(context)) return null
        val userId = SessionStore.userId(context)?.takeIf { it.isNotBlank() } ?: return null
        val server = SessionStore.serverBaseUrl(context, BuildConfig.API_BASE_URL).trimEnd('/')
        return EventAttachmentIdentity(server, userId)
    }
}
