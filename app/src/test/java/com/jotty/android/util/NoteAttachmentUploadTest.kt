package com.jotty.android.util

import com.jotty.android.data.api.AttachmentFile
import com.jotty.android.data.local.FakeJottyApi
import kotlinx.coroutines.runBlocking
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.net.UnknownHostException

class NoteAttachmentUploadTest {
    private val part: MultipartBody.Part = NoteAttachmentUploader.filePart("cat.png", "x".toRequestBody())
    private val uploaded =
        AttachmentFile(
            fileName = "cat.png",
            url = "/api/attachment/note-1/cat.png",
            type = "image",
            mimeType = "image/png",
        )

    @After
    fun tearDown() {
        NoteAttachmentUploader.resetForTests()
    }

    @Test
    fun filePart_usesTheFileFormField() {
        val disposition = part.headers?.get("Content-Disposition").orEmpty()
        assertTrue(disposition, disposition.contains("name=\"file\""))
        assertTrue(disposition, disposition.contains("filename=\"cat.png\""))
    }

    @Test
    fun upload_returnsTheStoredFile() =
        runBlocking {
            var sentTo: String? = null
            val api =
                FakeJottyApi(
                    uploadAttachmentHandler = { noteId, _ ->
                        sentTo = noteId
                        uploaded
                    },
                )
            val result = NoteAttachmentUploader.upload(api, "note-1", part, "instance-a")
            assertEquals(AttachmentUploadResult.Success(uploaded), result)
            assertEquals("note-1", sentTo)
        }

    @Test
    fun upload_withoutUrlInResponseFails() =
        runBlocking {
            val api = FakeJottyApi(uploadAttachmentHandler = { _, _ -> AttachmentFile(fileName = "cat.png") })
            assertTrue(NoteAttachmentUploader.upload(api, "note-1", part, "instance-a") is AttachmentUploadResult.Failed)
        }

    @Test
    fun upload_413IsTooLarge() =
        runBlocking {
            val api = FakeJottyApi(uploadAttachmentHandler = { _, _ -> throw httpError(413) })
            assertEquals(AttachmentUploadResult.TooLarge, NoteAttachmentUploader.upload(api, "note-1", part, "instance-a"))
        }

    @Test
    fun upload_403IsForbidden() =
        runBlocking {
            val api = FakeJottyApi(uploadAttachmentHandler = { _, _ -> throw httpError(403) })
            assertEquals(AttachmentUploadResult.Forbidden, NoteAttachmentUploader.upload(api, "note-1", part, "instance-a"))
        }

    @Test
    fun upload_404OnOldServerIsNotSupportedAndRemembered() =
        runBlocking {
            var uploads = 0
            val api =
                FakeJottyApi(
                    healthVersion = "1.30.2",
                    uploadAttachmentHandler = { _, _ ->
                        uploads++
                        throw httpError(404)
                    },
                )
            assertEquals(AttachmentUploadResult.NotSupported, NoteAttachmentUploader.upload(api, "note-1", part, "instance-old"))
            assertTrue(NoteAttachmentUploader.isKnownUnsupported("instance-old"))
            assertFalse(NoteAttachmentUploader.isKnownUnsupported("instance-other"))

            assertEquals(AttachmentUploadResult.NotSupported, NoteAttachmentUploader.upload(api, "note-1", part, "instance-old"))
            assertEquals(1, uploads)
            assertEquals(1, api.healthCalls)
        }

    @Test
    fun upload_405OnOldServerIsNotSupported() =
        runBlocking {
            val api = FakeJottyApi(healthVersion = "1.25.0", uploadAttachmentHandler = { _, _ -> throw httpError(405) })
            assertEquals(AttachmentUploadResult.NotSupported, NoteAttachmentUploader.upload(api, "note-1", part, "instance-old"))
        }

    @Test
    fun upload_404OnNewServerIsAMissingNote() =
        runBlocking {
            val api = FakeJottyApi(healthVersion = "1.31.0", uploadAttachmentHandler = { _, _ -> throw httpError(404) })
            assertTrue(NoteAttachmentUploader.upload(api, "note-1", part, "instance-new") is AttachmentUploadResult.Failed)
            assertFalse(NoteAttachmentUploader.isKnownUnsupported("instance-new"))
        }

    @Test
    fun upload_404WithUnknownVersionIsNotBlamedOnTheServerVersion() =
        runBlocking {
            val api = FakeJottyApi(healthVersion = null, uploadAttachmentHandler = { _, _ -> throw httpError(404) })
            assertTrue(NoteAttachmentUploader.upload(api, "note-1", part, "instance-x") is AttachmentUploadResult.Failed)
            assertFalse(NoteAttachmentUploader.isKnownUnsupported("instance-x"))
        }

    @Test
    fun upload_noAnswerIsUnreachable() =
        runBlocking {
            val api = FakeJottyApi(uploadAttachmentHandler = { _, _ -> throw UnknownHostException("jotty.example.com") })
            assertEquals(AttachmentUploadResult.Unreachable, NoteAttachmentUploader.upload(api, "note-1", part, "instance-a"))
        }

    @Test
    fun attachmentMarkdown_imageIsInline() {
        assertEquals("![cat.png](/api/attachment/note-1/cat.png)", attachmentMarkdown(uploaded))
    }

    @Test
    fun attachmentMarkdown_imageByMimeTypeOnly() {
        val file = AttachmentFile(fileName = "a.webp", url = "/api/attachment/n/a.webp", mimeType = "image/webp")
        assertEquals("![a.webp](/api/attachment/n/a.webp)", attachmentMarkdown(file))
    }

    @Test
    fun attachmentMarkdown_otherFilesAreLinks() {
        val file = AttachmentFile(fileName = "report.pdf", url = "/api/attachment/n/report.pdf", type = "file")
        assertEquals("[report.pdf](/api/attachment/n/report.pdf)", attachmentMarkdown(file))
        val video = AttachmentFile(fileName = "clip.mp4", url = "/api/attachment/n/clip.mp4", type = "video")
        assertEquals("[clip.mp4](/api/attachment/n/clip.mp4)", attachmentMarkdown(video))
    }

    @Test
    fun attachmentMarkdown_escapesBracketsAndWrapsOddUrls() {
        val file = AttachmentFile(fileName = "a [1].txt", url = "/api/attachment/n/a (1).txt", type = "file")
        assertEquals("[a \\[1\\].txt](</api/attachment/n/a (1).txt>)", attachmentMarkdown(file))
    }

    @Test
    fun displayName_fallsBackToNameThenUrl() {
        assertEquals("b.txt", AttachmentFile(name = "b.txt", url = "/api/attachment/n/c.txt").displayName())
        assertEquals("c.txt", AttachmentFile(url = "/api/attachment/n/c.txt").displayName())
    }

    @Test
    fun imageUrlMarkdown_trimsTheUrl() {
        assertEquals("![](https://example.com/a.png)", imageUrlMarkdown("  https://example.com/a.png "))
    }

    private fun httpError(code: Int): HttpException = HttpException(Response.error<Any>(code, "{}".toResponseBody()))
}
