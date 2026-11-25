package com.timeleaf.data.attachments

import android.content.Context
import com.google.gson.Gson
import com.timeleaf.data.network.EventAttachmentDto
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class EventAttachmentIdentity(
    val serverBaseUrl: String,
    val userId: String,
)

data class SavedEventAttachment(
    val attachment: EventAttachmentDto,
    val file: File,
)

internal class EventAttachmentStore(context: Context) {
    private val root = File(context.applicationContext.filesDir, ROOT_DIRECTORY)
    private val gson = Gson()

    fun find(
        identity: EventAttachmentIdentity,
        eventId: String,
        attachmentId: String,
    ): SavedEventAttachment? = readEntry(directory(identity, eventId, attachmentId), identity)
        ?.takeIf { it.attachment.eventId == eventId && it.attachment.id == attachmentId }

    fun list(identity: EventAttachmentIdentity, eventId: String): List<SavedEventAttachment> {
        val eventDirectory = File(File(root, digest(identityKey(identity))), digest(eventId))
        return eventDirectory.listFiles()?.mapNotNull { readEntry(it, identity) }
            ?.filter { it.attachment.eventId == eventId }
            .orEmpty()
    }

    suspend fun save(
        identity: EventAttachmentIdentity,
        attachment: EventAttachmentDto,
        mimeType: String,
        contentLength: Long,
        stillAuthorized: () -> Boolean,
        writeContent: suspend (File) -> Unit,
    ): SavedEventAttachment {
        if (attachment.sizeBytes < 0 ||
            (contentLength >= 0 && contentLength != attachment.sizeBytes)
        ) {
            throw IOException("Attachment size does not match its metadata")
        }

        val directory = directory(identity, attachment.eventId, attachment.id)
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("Could not create private attachment storage")
        }
        val oldEntry = readEntry(directory, identity)
        val temporaryFile = File(directory, ".${UUID.randomUUID()}.part")
        var savedFile: File? = null
        val metadataFile = File(directory, METADATA_FILE)
        val temporaryMetadata = File(directory, ".${UUID.randomUUID()}.json")
        try {
            writeContent(temporaryFile)
            currentCoroutineContext().ensureActive()
            if (!temporaryFile.isFile || temporaryFile.length() != attachment.sizeBytes) {
                throw IOException("Downloaded attachment is incomplete")
            }
            val checksum = attachment.checksumSha256?.takeIf { it.isNotBlank() }
            if (checksum != null && !checksum.equals(sha256(temporaryFile), ignoreCase = true)) {
                throw IOException("Downloaded attachment checksum does not match")
            }
            if (!stillAuthorized()) throw IOException("The signed-in account changed during download")

            val versionId = UUID.randomUUID().toString()
            val versionDirectory = File(File(directory, COPIES_DIRECTORY), versionId)
            if (!versionDirectory.mkdirs()) throw IOException("Could not create attachment storage")
            val finalName = safeFileName(attachment.originalName)
            val finalFile = File(versionDirectory, finalName)
            move(temporaryFile, finalFile)
            savedFile = finalFile
            currentCoroutineContext().ensureActive()

            val stored = StoredAttachment(
                identity = identity,
                attachment = attachment.copy(mimeType = mimeType),
                versionId = versionId,
                fileName = finalName,
            )
            temporaryMetadata.writeText(gson.toJson(stored))
            currentCoroutineContext().ensureActive()
            if (!stillAuthorized()) throw IOException("The signed-in account changed during download")
            move(temporaryMetadata, metadataFile)
            oldEntry?.file?.takeIf { it != finalFile }?.let {
                it.delete()
                it.parentFile?.delete()
            }
            return SavedEventAttachment(stored.attachment, finalFile)
        } catch (cancelled: CancellationException) {
            temporaryFile.delete()
            temporaryMetadata.delete()
            savedFile?.let {
                it.delete()
                it.parentFile?.deleteRecursively()
                it.parentFile?.parentFile?.delete()
            }
            removeEmptyDirectory(directory)
            throw cancelled
        } catch (failure: Exception) {
            temporaryFile.delete()
            temporaryMetadata.delete()
            savedFile?.let {
                it.delete()
                it.parentFile?.deleteRecursively()
                it.parentFile?.parentFile?.delete()
            }
            removeEmptyDirectory(directory)
            throw failure
        }
    }

    fun remove(identity: EventAttachmentIdentity, eventId: String, attachmentId: String) {
        val directory = directory(identity, eventId, attachmentId)
        if (directory.exists() && !directory.deleteRecursively()) {
            throw IOException("Could not remove the saved attachment")
        }
    }

    fun removeEvent(identity: EventAttachmentIdentity, eventId: String) {
        val directory = File(File(root, digest(identityKey(identity))), digest(eventId))
        if (directory.exists() && !directory.deleteRecursively()) {
            throw IOException("Could not remove saved event attachments")
        }
    }

    fun reconcile(
        identity: EventAttachmentIdentity,
        eventId: String,
        authorizedAttachments: List<EventAttachmentDto>,
    ) {
        val authorizedIds = authorizedAttachments.asSequence()
            .filter { it.eventId == eventId }
            .map { it.id }
            .toSet()
        val eventDirectory = File(File(root, digest(identityKey(identity))), digest(eventId))
        eventDirectory.listFiles()?.forEach { directory ->
            val stored = readEntry(directory, identity) ?: return@forEach
            if (stored.attachment.eventId == eventId && stored.attachment.id !in authorizedIds) {
                if (!directory.deleteRecursively()) {
                    throw IOException("Could not remove an inaccessible saved attachment")
                }
            }
        }
    }

    companion object {
        private const val ROOT_DIRECTORY = "offline_event_attachments"
        private const val METADATA_FILE = "attachment.json"
        private const val COPIES_DIRECTORY = "copies"

        fun clearAll(context: Context) {
            File(context.applicationContext.filesDir, ROOT_DIRECTORY).deleteRecursively()
        }

        private fun digest(value: String): String =
            MessageDigest.getInstance("SHA-256")
                .digest(value.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }

        private fun identityKey(identity: EventAttachmentIdentity): String =
            "${identity.serverBaseUrl.trimEnd('/')}\n${identity.userId}"
    }

    private fun directory(identity: EventAttachmentIdentity, eventId: String, attachmentId: String) =
        File(
            File(File(root, digest(identityKey(identity))), digest(eventId)),
            digest(attachmentId),
        )

    private fun readEntry(directory: File, identity: EventAttachmentIdentity): SavedEventAttachment? {
        val metadataFile = File(directory, METADATA_FILE)
        if (!metadataFile.isFile) return null
        return runCatching {
            val stored = gson.fromJson(metadataFile.readText(), StoredAttachment::class.java)
            if (stored.identity != identity) return null
            val versionDirectory = File(File(directory, COPIES_DIRECTORY), stored.versionId)
            val file = File(versionDirectory, stored.fileName)
            if (File(stored.versionId).name != stored.versionId ||
                File(stored.fileName).name != stored.fileName || !file.isFile ||
                file.length() != stored.attachment.sizeBytes
            ) return null
            SavedEventAttachment(stored.attachment, file)
        }.getOrNull()
    }

    private fun removeEmptyDirectory(directory: File) {
        if (directory.list()?.isEmpty() == true) directory.delete()
    }

    private fun move(source: File, destination: File) {
        try {
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun safeFileName(name: String): String =
        name.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("\\p{Cntrl}"), "_")
            .take(180)
            .takeUnless { it.isBlank() || it == "." || it == ".." }
            ?: "attachment"

    private data class StoredAttachment(
        val identity: EventAttachmentIdentity,
        val attachment: EventAttachmentDto,
        val versionId: String,
        val fileName: String,
    )
}
