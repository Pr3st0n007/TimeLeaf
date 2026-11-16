package com.timeleaf.ui.event

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.timeleaf.R
import com.timeleaf.data.attachments.EventAttachmentRepository
import com.timeleaf.data.network.EventAttachmentDto
import com.timeleaf.data.network.TimeLeafApi
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal fun openEventLocation(context: Context, location: String) {
    val query = Uri.encode(location.trim())
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, "geo:0,0?q=$query".toUri()))
    } catch (_: ActivityNotFoundException) {
        openEventLink(context, "https://www.openstreetmap.org/search?query=$query")
    }
}

internal fun openEventLink(context: Context, value: String) {
    val link = value.trim()
    val hostWithPort = Regex("^[^/:?#]+:[0-9]+(?:[/?#].*)?$").matches(link)
    val hasScheme = Regex("^[A-Za-z][A-Za-z0-9+.-]*:").containsMatchIn(link) && !hostWithPort
    val uri = (if (hasScheme) link else "https://${link.removePrefix("//")}").toUri().normalizeScheme()
    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
}

internal data class DownloadedEventFile(val file: File, val mimeType: String)

internal suspend fun downloadEventFile(
    context: Context,
    api: TimeLeafApi,
    attachment: EventAttachmentDto,
): DownloadedEventFile = withContext(Dispatchers.IO) {
    val response = api.downloadEventAttachment(attachment.eventId, attachment.id)
    if (!response.isSuccessful) {
        response.errorBody()?.close()
        throw IOException(context.getString(R.string.event_file_download_error))
    }
    val body = response.body() ?: throw IOException(context.getString(R.string.event_file_download_error))
    body.use {
        val root = File(context.cacheDir, "event_attachments").apply { mkdirs() }
        root.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86_400_000L }
            ?.forEach { it.deleteRecursively() }
        val directory = File(root, UUID.randomUUID().toString()).apply { mkdirs() }
        val name = attachment.originalName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("\\p{Cntrl}"), "_").take(180).takeUnless { it.isBlank() || it == "." || it == ".." } ?: "attachment"
        val file = File(directory, name)
        try {
            body.byteStream().use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                    }
                }
            }
            val length = body.contentLength()
            if (length >= 0 && file.length() != length) throw IOException(context.getString(R.string.event_file_download_error))
            DownloadedEventFile(file, body.contentType()?.let { "${it.type}/${it.subtype}" } ?: "application/octet-stream")
        } catch (failure: Exception) {
            directory.deleteRecursively()
            throw failure
        }
    }
}

internal suspend fun eventFileForAction(
    context: Context,
    api: TimeLeafApi,
    attachmentRepository: EventAttachmentRepository,
    attachment: EventAttachmentDto,
): DownloadedEventFile {
    val saved = attachmentRepository.savedCopy(attachment.eventId, attachment.id)
    return saved?.let { DownloadedEventFile(it.file, it.attachment.mimeType) }
        ?: downloadEventFile(context, api, attachment)
}

internal fun launchEventFile(context: Context, download: DownloadedEventFile, share: Boolean) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.event-files", download.file)
    val intent = if (share) {
        Intent(Intent.ACTION_SEND).setType(download.mimeType).putExtra(Intent.EXTRA_STREAM, uri)
    } else {
        Intent(Intent.ACTION_VIEW).setDataAndType(uri, download.mimeType)
    }.apply {
        clipData = ClipData.newRawUri("attachment", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(if (share) Intent.createChooser(intent, context.getString(R.string.event_file_share)) else intent)
}