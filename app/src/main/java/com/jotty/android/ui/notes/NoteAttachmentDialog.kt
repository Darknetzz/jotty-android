package com.jotty.android.ui.notes

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jotty.android.R
import com.jotty.android.data.api.AttachmentFile
import com.jotty.android.data.api.JottyApi
import com.jotty.android.util.ApiErrorHelper
import com.jotty.android.util.AttachmentUploadResult
import com.jotty.android.util.NoteAttachmentUploader
import com.jotty.android.util.readPickedAttachment
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Where files picked in the note editor are uploaded. Uploading is off when [disabledReason] is
 * set (offline, or the note does not exist on the server yet); the reason is shown in the dialog.
 */
@Immutable
internal class NoteAttachmentTarget(
    val api: JottyApi?,
    val noteId: String,
    val capabilitiesKey: String?,
    @param:StringRes val disabledReason: Int?,
    /** The file itself is stored unencrypted on the server, so the user is asked first. */
    val isEncrypted: Boolean,
)

private enum class AttachmentPick { MEDIA, FILE }

/**
 * Insert an image or file into a note: pick one from the device and upload it (Jotty 1.31+), or
 * type an image URL. Without a [target] only the URL field is shown.
 */
@Composable
internal fun NoteAttachmentDialog(
    target: NoteAttachmentTarget?,
    onDismiss: () -> Unit,
    onInsertImageUrl: (String) -> Unit,
    onUploaded: (AttachmentFile) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by rememberSaveable { mutableStateOf("") }
    var uploading by remember { mutableStateOf(false) }
    var uploadJob by remember { mutableStateOf<Job?>(null) }
    var uploadError by remember { mutableStateOf<AttachmentUploadResult?>(null) }
    var notSupported by remember(target?.capabilitiesKey) {
        mutableStateOf(NoteAttachmentUploader.isKnownUnsupported(target?.capabilitiesKey))
    }
    var pendingEncryptedPick by remember { mutableStateOf<AttachmentPick?>(null) }
    var encryptedUploadConfirmed by rememberSaveable { mutableStateOf(false) }

    fun startUpload(uri: Uri) {
        val api = target?.api ?: return
        if (uploading) return
        uploading = true
        uploadError = null
        uploadJob =
            scope.launch {
                try {
                    val picked = readPickedAttachment(context, uri)
                    val result =
                        NoteAttachmentUploader.upload(
                            api = api,
                            noteId = target.noteId,
                            part = NoteAttachmentUploader.filePart(picked.fileName, picked.body),
                            capabilitiesKey = target.capabilitiesKey,
                        )
                    when (result) {
                        is AttachmentUploadResult.Success -> onUploaded(result.file)
                        AttachmentUploadResult.NotSupported -> notSupported = true
                        else -> uploadError = result
                    }
                } finally {
                    uploading = false
                }
            }
    }

    val mediaPicker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            uri?.let(::startUpload)
        }
    val filePicker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri?.let(::startUpload)
        }

    fun launchPicker(pick: AttachmentPick) {
        when (pick) {
            AttachmentPick.MEDIA ->
                mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
            AttachmentPick.FILE -> filePicker.launch(arrayOf("*/*"))
        }
    }

    fun onPick(pick: AttachmentPick) {
        if (target?.isEncrypted == true && !encryptedUploadConfirmed) {
            pendingEncryptedPick = pick
        } else {
            launchPicker(pick)
        }
    }

    val pendingPick = pendingEncryptedPick
    if (pendingPick != null) {
        AlertDialog(
            onDismissRequest = { pendingEncryptedPick = null },
            title = { Text(stringResource(R.string.attachment_encrypted_title)) },
            text = { Text(stringResource(R.string.attachment_encrypted_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        encryptedUploadConfirmed = true
                        pendingEncryptedPick = null
                        launchPicker(pendingPick)
                    },
                ) {
                    Text(stringResource(R.string.attachment_encrypted_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingEncryptedPick = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
        return
    }

    val disabledReason =
        when {
            target == null -> null
            target.disabledReason != null -> stringResource(target.disabledReason)
            target.api == null -> stringResource(R.string.attachment_needs_connection)
            notSupported -> stringResource(R.string.attachment_needs_newer_server)
            else -> null
        }

    val errorText =
        when (val error = uploadError) {
            AttachmentUploadResult.TooLarge -> stringResource(R.string.attachment_error_too_large)
            AttachmentUploadResult.Forbidden -> stringResource(R.string.attachment_error_forbidden)
            AttachmentUploadResult.Unreachable -> stringResource(R.string.attachment_error_unreachable)
            is AttachmentUploadResult.Failed ->
                stringResource(R.string.attachment_error_failed, ApiErrorHelper.userMessage(context, error.error))
            else -> null
        }

    AlertDialog(
        onDismissRequest = { if (!uploading) onDismiss() },
        title = {
            Text(
                stringResource(
                    if (target != null) R.string.attachment_dialog_title else R.string.wysiwyg_insert_image_title,
                ),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (target != null) {
                    OutlinedButton(
                        onClick = { onPick(AttachmentPick.MEDIA) },
                        enabled = disabledReason == null && !uploading,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.attachment_pick_media))
                    }
                    OutlinedButton(
                        onClick = { onPick(AttachmentPick.FILE) },
                        enabled = disabledReason == null && !uploading,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.AttachFile, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.attachment_pick_file))
                    }
                    when {
                        uploading -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                stringResource(R.string.attachment_uploading),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        disabledReason != null ->
                            Text(
                                disabledReason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        else ->
                            errorText?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                    }
                }
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(stringResource(R.string.wysiwyg_insert_image_hint)) },
                    singleLine = true,
                    enabled = !uploading,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onInsertImageUrl(url.trim()) },
                enabled = url.isNotBlank() && !uploading,
            ) {
                Text(stringResource(R.string.wysiwyg_insert))
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    uploadJob?.cancel()
                    onDismiss()
                },
            ) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
