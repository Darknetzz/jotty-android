package com.jotty.android.ui.notes

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import com.jotty.android.data.api.JottyApi
import com.jotty.android.data.api.Note
import com.jotty.android.data.encryption.BiometricPassphraseStore
import com.jotty.android.data.local.NetworkConnectivityMonitor
import com.jotty.android.data.local.OfflineNotesRepository
import com.jotty.android.ui.common.OfflineConnectivityBanner
import kotlinx.coroutines.launch

/**
 * Wrapper for [NoteDetailScreen] that uses [OfflineNotesRepository] via [OfflineNoteDetailActions].
 */
@Composable
fun OfflineNoteDetailScreen(
    note: Note,
    offlineRepository: OfflineNotesRepository,
    onBack: () -> Unit,
    onUpdate: (Note) -> Unit,
    onDelete: () -> Unit,
    onSaveFailed: () -> Unit = {},
    onSavedLocally: () -> Unit = {},
    imageLoader: ImageLoader? = null,
    jottyServerUrl: String? = null,
    apiKey: String? = null,
    customHeaders: Map<String, String> = emptyMap(),
    serverCapabilitiesKey: String? = null,
    isOnline: Boolean = false,
    onRetrySync: () -> Unit = {},
    biometricStore: BiometricPassphraseStore? = null,
    biometricAutoUnlockEnabled: Boolean = true,
    biometricSaveOfferEnabled: Boolean = true,
    categorySuggestions: List<String> = emptyList(),
    richEditorEnabled: Boolean = false,
    visualEditorSaveAsMarkdown: Boolean = false,
    compactTableToolbar: Boolean = false,
    noteSnapshotsEnabled: Boolean = true,
    openNotesInEditMode: Boolean = false,
    defaultNoteEditMode: String = "markdown",
    markdownEditorMonospace: Boolean = false,
    api: JottyApi? = null,
    onClone: (() -> Unit)? = null,
    localNotesForLinks: List<Note> = emptyList(),
    onOpenJottyItem: ((com.jotty.android.util.JottyItemRef) -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    val allNotes by offlineRepository.getNotesFlow().collectAsStateWithLifecycle(initialValue = emptyList())
    val flowNote =
        allNotes.find { it.id == note.id }
            ?: offlineRepository.remappedNoteId(note.id)?.let { serverId ->
                allNotes.find { it.id == serverId }
            }
    // Prefer the selected note when the Room flow is behind (avoids resetting ciphertext mid-edit).
    val detailNote =
        remember(note.id, note.updatedAt, note.content, flowNote?.updatedAt, flowNote?.content) {
            val flow = flowNote
            if (flow != null && flow.updatedAt > note.updatedAt) flow else note
        }
    // Null until the note exists on the server: files can only be attached to a server note.
    val attachmentNoteId by produceState<String?>(null, offlineRepository, detailNote.id, flowNote?.id, allNotes.size) {
        value = offlineRepository.attachmentTargetId(detailNote.id)
    }
    val actions =
        remember(offlineRepository, isOnline) {
            OfflineNoteDetailActions(
                offlineRepository = offlineRepository,
                // Read the live value after the save: the save itself may be what discovers
                // that the server is unreachable and flips the app to offline (#115).
                isOnline = { isOnline && NetworkConnectivityMonitor.isOnline.value },
                onSavedLocally = onSavedLocally,
            )
        }

    Column(Modifier.fillMaxSize()) {
        OfflineConnectivityBanner(
            isOnline = isOnline,
            onRetrySync = onRetrySync,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        NoteDetailScreen(
            note = detailNote,
            actions = actions,
            modifier = Modifier.weight(1f, fill = true).fillMaxWidth(),
            onBack = onBack,
            onUpdate = onUpdate,
            onDelete = {
                scope.launch {
                    actions.deleteNote(detailNote.id)
                    onDelete()
                }
            },
            onSaveFailed = onSaveFailed,
            imageLoader = imageLoader,
            jottyServerUrl = jottyServerUrl,
            apiKey = apiKey,
            customHeaders = customHeaders,
            serverCapabilitiesKey = serverCapabilitiesKey,
            biometricStore = biometricStore,
            biometricAutoUnlockEnabled = biometricAutoUnlockEnabled,
            biometricSaveOfferEnabled = biometricSaveOfferEnabled,
            categorySuggestions = categorySuggestions,
            richEditorEnabled = richEditorEnabled,
            visualEditorSaveAsMarkdown = visualEditorSaveAsMarkdown,
            compactTableToolbar = compactTableToolbar,
            noteSnapshotsEnabled = noteSnapshotsEnabled,
            openNotesInEditMode = openNotesInEditMode,
            defaultNoteEditMode = defaultNoteEditMode,
            markdownEditorMonospace = markdownEditorMonospace,
            api = api,
            isOnline = isOnline,
            canUploadAttachments = attachmentNoteId != null,
            attachmentNoteId = attachmentNoteId,
            onClone = onClone,
            localNotesForLinks = localNotesForLinks,
            onOpenJottyItem = onOpenJottyItem,
        )
    }
}
