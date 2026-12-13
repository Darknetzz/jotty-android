package com.jotty.android.util

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.jotty.android.data.api.AttachmentFile
import com.jotty.android.data.api.JottyApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import retrofit2.HttpException
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Outcome of uploading a file to a note (`POST api/attachment/{itemUuid}`, Jotty 1.31+). */
sealed interface AttachmentUploadResult {
    data class Success(val file: AttachmentFile) : AttachmentUploadResult

    /** The server is older than Jotty 1.31 and has no upload endpoint. */
    data object NotSupported : AttachmentUploadResult

    /** HTTP 413: the file is over the maximum file size set in Jotty's admin settings. */
    data object TooLarge : AttachmentUploadResult

    /** HTTP 403: the key's owner may not edit this note. */
    data object Forbidden : AttachmentUploadResult

    /** The server gave no answer. */
    data object Unreachable : AttachmentUploadResult

    data class Failed(val error: Throwable) : AttachmentUploadResult
}

/**
 * Uploads note attachments and remembers, per instance, when the server turned out to be too old.
 * Uploads are online only: nothing is queued for later.
 */
object NoteAttachmentUploader {
    private const val TAG = "NoteAttachmentUploader"
    private const val FORM_FIELD = "file"
    private const val HTTP_FORBIDDEN = 403
    private const val HTTP_NOT_FOUND = 404
    private const val HTTP_METHOD_NOT_ALLOWED = 405
    private const val HTTP_TOO_LARGE = 413

    private val unsupportedKeys = ConcurrentHashMap.newKeySet<String>()

    /** True once an upload to this instance showed that the server is older than Jotty 1.31. */
    fun isKnownUnsupported(capabilitiesKey: String?): Boolean = !capabilitiesKey.isNullOrBlank() && capabilitiesKey in unsupportedKeys

    fun filePart(
        fileName: String,
        body: RequestBody,
    ): MultipartBody.Part = MultipartBody.Part.createFormData(FORM_FIELD, fileName, body)

    suspend fun upload(
        api: JottyApi,
        noteId: String,
        part: MultipartBody.Part,
        capabilitiesKey: String?,
    ): AttachmentUploadResult {
        if (isKnownUnsupported(capabilitiesKey)) return AttachmentUploadResult.NotSupported
        return try {
            val file = api.uploadAttachment(noteId, part).data
            if (file.url.isNullOrBlank()) {
                AttachmentUploadResult.Failed(IOException("Upload response has no url"))
            } else {
                AttachmentUploadResult.Success(file)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            when (e.code()) {
                HTTP_TOO_LARGE -> AttachmentUploadResult.TooLarge
                HTTP_FORBIDDEN -> AttachmentUploadResult.Forbidden
                HTTP_NOT_FOUND, HTTP_METHOD_NOT_ALLOWED ->
                    if (serverIsTooOld(api)) {
                        capabilitiesKey?.takeIf { it.isNotBlank() }?.let { unsupportedKeys.add(it) }
                        AttachmentUploadResult.NotSupported
                    } else {
                        AttachmentUploadResult.Failed(e)
                    }
                else -> AttachmentUploadResult.Failed(e)
            }
        } catch (e: Exception) {
            if (e.isServerUnreachable()) AttachmentUploadResult.Unreachable else AttachmentUploadResult.Failed(e)
        }
    }

    /**
     * A 404 is also what a missing note gives, so ask the server for its version. An unknown
     * version counts as new enough: the error is then shown as it came.
     */
    private suspend fun serverIsTooOld(api: JottyApi): Boolean =
        try {
            val version = JottyServerVersion.parse(api.health().version)
            version != null && version < JottyServerVersion.ATTACHMENT_UPLOAD
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.d(TAG, "Version check after failed upload did not answer: ${e.javaClass.simpleName}")
            false
        }

    internal fun resetForTests() {
        unsupportedKeys.clear()
    }
}

/** True when the server stored [this] as an image (shown inline instead of as a link). */
fun AttachmentFile.isImage(): Boolean = type.equals("image", ignoreCase = true) || mimeType?.startsWith("image/", ignoreCase = true) == true

/** Name to show for the file in a note. */
fun AttachmentFile.displayName(): String =
    fileName?.takeIf { it.isNotBlank() }
        ?: name?.takeIf { it.isNotBlank() }
        ?: url.orEmpty().substringAfterLast('/')

/**
 * Markdown that shows [file] in a note: an image inline, anything else as a link. Uses the
 * root-relative `url` the server returned, as the Jotty web app does.
 */
fun attachmentMarkdown(file: AttachmentFile): String {
    val label = file.displayName().replace("\\", "\\\\").replace("[", "\\[").replace("]", "\\]")
    val url = markdownLinkTarget(file.url.orEmpty())
    return if (file.isImage()) "![$label]($url)" else "[$label]($url)"
}

/** Markdown image for a URL the user typed. */
fun imageUrlMarkdown(url: String): String = "![](${markdownLinkTarget(url.trim())})"

private fun markdownLinkTarget(url: String): String =
    if (url.any { it.isWhitespace() || it == '(' || it == ')' }) {
        "<" + url.replace("<", "%3C").replace(">", "%3E") + ">"
    } else {
        url
    }

/** What to upload: a name and a body that streams the content of a picked [Uri]. */
class PickedAttachment(
    val fileName: String,
    val body: RequestBody,
)

/** Reads the name, size and type of a picked file. The content is streamed when it is sent. */
suspend fun readPickedAttachment(
    context: Context,
    uri: Uri,
): PickedAttachment =
    withContext(Dispatchers.IO) {
        val resolver = context.applicationContext.contentResolver
        var name: String? = null
        var size = -1L
        runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIndex >= 0 && !cursor.isNull(nameIndex)) name = cursor.getString(nameIndex)
                    if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
                }
            }
        }
        val mediaType = resolver.getType(uri)?.toMediaTypeOrNull()
        val fileName = name?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "file"
        PickedAttachment(
            fileName = fileName,
            body =
                object : RequestBody() {
                    override fun contentType(): MediaType? = mediaType

                    override fun contentLength(): Long = size

                    override fun writeTo(sink: BufferedSink) {
                        val input = resolver.openInputStream(uri) ?: throw IOException("Cannot open the picked file")
                        input.source().use { sink.writeAll(it) }
                    }
                },
        )
    }
