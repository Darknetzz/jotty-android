package com.jotty.android.ui.notes

import android.app.Application
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Note
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.ImageLoader
import com.jotty.android.R
import com.jotty.android.ui.common.ShareServerDialog
import com.jotty.android.util.JOTTY_ARCHIVE_CATEGORY
import com.jotty.android.util.ListDateFormat
import com.jotty.android.util.defaultUnarchiveCategory
import com.jotty.android.util.isArchivedCategory
import com.jotty.android.util.cloneNote
import com.jotty.android.util.ApiErrorHelper
import com.jotty.android.data.api.JottyApi
import com.jotty.android.data.api.Note
import com.jotty.android.data.encryption.BiometricPassphraseStore
import com.jotty.android.data.encryption.NoteDecryptionSession
import com.jotty.android.data.encryption.NoteEncryption
import com.jotty.android.data.preferences.SettingsRepository
import com.jotty.android.ui.common.ChangeCategoryDialog
import com.jotty.android.ui.common.ListFilterHeader
import com.jotty.android.ui.common.TagFilterChip
import com.jotty.android.util.filterNotesForTag
import com.jotty.android.util.tagCounts
import com.jotty.android.ui.common.CloneCategoryDialog
import com.jotty.android.ui.common.ListDetailContainer
import com.jotty.android.ui.common.ListScreenContent
import com.jotty.android.ui.common.PersistedCategoryFilterEffect
import com.jotty.android.ui.common.ListSortOption
import com.jotty.android.ui.common.SortMenuButton
import com.jotty.android.ui.common.sortedBy
import com.jotty.android.ui.common.MainNestedScaffoldContentWindowInsets
import com.jotty.android.ui.common.MainTabTopBarState
import com.jotty.android.ui.common.RegisterMainTabTopBar
import com.jotty.android.ui.common.SwipeToDeleteContainer
import com.jotty.android.ui.common.mainScreenTabContentPadding
import com.jotty.android.ui.common.saveFailedMessage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesScreen(
    api: JottyApi,
    settingsRepository: SettingsRepository,
    initialNoteId: String? = null,
    onDeepLinkConsumed: () -> Unit = {},
    sharedText: String? = null,
    onSharedTextConsumed: () -> Unit = {},
    swipeToDeleteEnabled: Boolean = false,
    imageLoader: ImageLoader? = null,
    jottyServerUrl: String? = null,
    apiKey: String? = null,
    customHeaders: Map<String, String> = emptyMap(),
    serverCapabilitiesKey: String? = null,
    biometricStore: BiometricPassphraseStore? = null,
    tabReselectToken: Int = 0,
    onManageCategories: () -> Unit = {},
    onOpenChecklist: (String) -> Unit = {},
) {
    val application = LocalContext.current.applicationContext as Application
    val context = LocalContext.current
    val vm: NotesViewModel = viewModel(factory = NotesViewModel.Factory(application, api))

    val contentPaddingMode by settingsRepository.contentPaddingMode.collectAsStateWithLifecycle(initialValue = "comfortable")
    val noteListPreviewEnabled by settingsRepository.noteListPreviewEnabled.collectAsStateWithLifecycle(initialValue = true)
    val notePreviewMaxLines by settingsRepository.notePreviewMaxLines.collectAsStateWithLifecycle(
        initialValue = SettingsRepository.DEFAULT_NOTE_PREVIEW_MAX_LINES,
    )
    val showNoteListDates by settingsRepository.showNoteListDates.collectAsStateWithLifecycle(initialValue = true)
    val showNoteListCategories by settingsRepository.showNoteListCategories.collectAsStateWithLifecycle(initialValue = true)
    val listDateFormatKey by settingsRepository.listDateFormat.collectAsStateWithLifecycle(initialValue = "date")
    val listDateFormat = remember(listDateFormatKey) { ListDateFormat.fromKey(listDateFormatKey) }
    val openNotesInEditMode by settingsRepository.openNotesInEditMode.collectAsStateWithLifecycle(initialValue = false)
    val defaultNoteEditMode by settingsRepository.defaultNoteEditMode.collectAsStateWithLifecycle(initialValue = "markdown")
    val markdownEditorMonospace by settingsRepository.markdownEditorMonospace.collectAsStateWithLifecycle(initialValue = false)
    val defaultNoteCategory by settingsRepository.defaultNoteCategory.collectAsStateWithLifecycle(initialValue = null)
    val richNoteEditorEnabled by settingsRepository.richNoteEditorEnabled.collectAsStateWithLifecycle(initialValue = false)
    val visualEditorSaveAsMarkdown by settingsRepository.visualEditorSaveAsMarkdownEnabled.collectAsStateWithLifecycle(initialValue = false)
    val compactTableToolbar by settingsRepository.compactTableToolbarEnabled.collectAsStateWithLifecycle(initialValue = false)
    val noteSnapshotsEnabled by settingsRepository.noteSnapshotsEnabled.collectAsStateWithLifecycle(initialValue = true)
    val biometricAutoUnlockEnabled by settingsRepository.biometricAutoUnlockEnabled.collectAsStateWithLifecycle(initialValue = true)
    val biometricSaveOfferEnabled by settingsRepository.biometricSaveOfferEnabled.collectAsStateWithLifecycle(initialValue = true)
    val contentVerticalDp = if (contentPaddingMode == "compact") 8 else 16

    val notes by vm.notes.collectAsStateWithLifecycle()
    val selectedNote by vm.selectedNote.collectAsStateWithLifecycle()
    val openSelectedInEditMode by vm.openSelectedInEditMode.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val searchQuery by vm.searchQuery.collectAsStateWithLifecycle()
    val selectedCategory by vm.selectedCategory.collectAsStateWithLifecycle()
    val noteCategories by vm.noteCategories.collectAsStateWithLifecycle()
    val sortKey by settingsRepository.listSortOption.collectAsStateWithLifecycle(initialValue = "updated")
    val sortOption = ListSortOption.fromKey(sortKey)
    var selectedTag by rememberSaveable { mutableStateOf<String?>(null) }
    val noteTags = remember(notes) { tagCounts(notes) }
    val sortedNotes =
        remember(notes, sortOption, selectedTag) { filterNotesForTag(notes, selectedTag).sortedBy(sortOption) }
    val sessionRevision by NoteDecryptionSession.revision.collectAsStateWithLifecycle()
    val unlockedNoteIds =
        remember(sortedNotes, sessionRevision) {
            sortedNotes
                .filter { note ->
                    note.encrypted == true || NoteEncryption.isEncrypted(note.content)
                }
                .filter { NoteDecryptionSession.isUnlocked(it.id) }
                .map { it.id }
                .toSet()
        }

    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val saveFailedMsg = saveFailedMessage()
    val deleteFailedMsg = stringResource(R.string.delete_failed)
    val noteNotFoundMsg = stringResource(R.string.note_not_found)
    val linkedItemNotFoundMsg = stringResource(R.string.linked_item_not_found)
    val noteDeletedMsg = stringResource(R.string.note_deleted)
    val undoActionLabel = stringResource(R.string.undo)

    var pendingArchiveNote by remember { mutableStateOf<Note?>(null) }
    var pendingChangeCategoryNote by remember { mutableStateOf<Note?>(null) }
    var changeCategoryLoading by remember { mutableStateOf(false) }
    var pendingCloneNote by remember { mutableStateOf<Note?>(null) }
    var cloneLoading by remember { mutableStateOf(false) }
    var shareServerNote by remember { mutableStateOf<Note?>(null) }
    val shareEncryptedLockedMsg = stringResource(R.string.share_encrypted_note_locked)
    val noteClonedMsg = stringResource(R.string.note_cloned)
    val cloneFailedMsg = stringResource(R.string.clone_failed)

    var deepLinkResolved by remember(initialNoteId) { mutableStateOf(false) }
    var deepLinkUnfilteredAttempted by remember(initialNoteId) { mutableStateOf(false) }

    LaunchedEffect(initialNoteId, notes, loading, deepLinkResolved, deepLinkUnfilteredAttempted) {
        val id = initialNoteId ?: return@LaunchedEffect
        if (deepLinkResolved) return@LaunchedEffect

        fun openNote(note: Note) {
            vm.setSelectedNote(note)
            onDeepLinkConsumed()
            deepLinkResolved = true
        }

        notes.find { it.id == id }?.let { openNote(it); return@LaunchedEffect }
        if (loading) return@LaunchedEffect

        if (!deepLinkUnfilteredAttempted) {
            deepLinkUnfilteredAttempted = true
            vm.resolveNoteForDeepLink(id)?.let { openNote(it); return@LaunchedEffect }
            vm.loadNotes()
            return@LaunchedEffect
        }

        vm.resolveNoteForDeepLink(id)?.let { openNote(it); return@LaunchedEffect }
        snackbarHostState.showSnackbar(noteNotFoundMsg)
        onDeepLinkConsumed()
        deepLinkResolved = true
    }

    val untitledTitle = stringResource(R.string.untitled)
    var isCreatingNote by remember { mutableStateOf(false) }
    var showTemplateDialog by remember { mutableStateOf(false) }
    fun createAndOpenNote(
        content: String = "",
        title: String = untitledTitle,
        templateId: String? = null,
    ) {
        if (isCreatingNote) return
        scope.launch {
            isCreatingNote = true
            try {
                val created =
                    createNoteOnline(
                        api = api,
                        title = title,
                        content = content,
                        category = resolveNewNoteCategory(defaultNoteCategory),
                        templateId = templateId,
                    )
                if (created != null) {
                    vm.loadNotes()
                    vm.setSelectedNote(created, openInEditMode = true)
                } else {
                    snackbarHostState.showSnackbar(saveFailedMsg)
                }
            } finally {
                isCreatingNote = false
            }
        }
    }

    LaunchedEffect(sharedText) {
        if (sharedText != null) {
            val content = sharedText
            onSharedTextConsumed()
            createAndOpenNote(content = content)
        }
    }

    PersistedCategoryFilterEffect(
        selectedCategory = selectedCategory,
        load = { settingsRepository.notesCategoryFilter.first() },
        save = settingsRepository::setNotesCategoryFilter,
        onRestore = vm::setSelectedCategory,
    )

    BackHandler(enabled = selectedNote != null) { vm.setSelectedNote(null) }
    RestoreOpenNoteEffect(
        selectedNoteId = selectedNote?.id,
        resolveNote = vm::resolveNoteForDeepLink,
        onRestore = { if (vm.selectedNote.value == null) vm.setSelectedNote(it) },
    )
    LaunchedEffect(tabReselectToken) {
        if (selectedNote != null) {
            vm.setSelectedNote(null)
        }
    }

    val inNoteDetail = selectedNote != null
    RegisterMainTabTopBar(
        state =
            if (!inNoteDetail) {
                MainTabTopBarState(
                    isOnline = true,
                    isSyncing = loading,
                    lastSyncAttemptEpochMs = null,
                    onManageCategories = onManageCategories,
                    onNewFromTemplate = { showTemplateDialog = true },
                    onRefresh = { vm.loadNotes() },
                    onAdd = { createAndOpenNote() },
                )
            } else {
                null
            },
        suppressMainTopBar = inNoteDetail,
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = MainNestedScaffoldContentWindowInsets,
    ) { innerPadding ->
        Column(
            Modifier
                .fillMaxSize()
                .mainScreenTabContentPadding(
                    topComfortDp = if (inNoteDetail) 0 else contentVerticalDp,
                    horizontal = if (inNoteDetail) 0.dp else 16.dp,
                    scaffoldInnerPadding = innerPadding,
                ),
        ) {
            ListDetailContainer(
                target = selectedNote,
                modifier = Modifier.fillMaxSize(),
                contentKey = { it?.id ?: "list" },
            ) { note ->
                if (note == null) {
                    Column(Modifier.fillMaxSize()) {
                    ListFilterHeader(
                        searchQuery = searchQuery,
                        onSearchQueryChange = { vm.setSearchQuery(it) },
                        searchPlaceholderRes = R.string.search_notes,
                        sortOption = sortOption,
                        onSortSelect = { scope.launch { settingsRepository.setListSortOption(it.key) } },
                        categories = noteCategories,
                        selectedCategory = selectedCategory,
                        onClearCategoryFilter = { vm.setSelectedCategory(null) },
                        onCategoryToggle = { vm.toggleCategoryChip(it) },
                        leadingChip =
                            if (noteTags.isNotEmpty() || selectedTag != null) {
                                { TagFilterChip(tags = noteTags, selectedTag = selectedTag, onSelect = { selectedTag = it }) }
                            } else {
                                null
                            },
                    )

                    ListScreenContent(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        showSkeleton = loading && sortedNotes.isEmpty(),
                        isRefreshing = loading && sortedNotes.isNotEmpty(),
                        error = error,
                        isEmpty = sortedNotes.isEmpty(),
                        onRetry = { vm.loadNotes() },
                        emptyIcon = Icons.AutoMirrored.Filled.Note,
                        emptyTitle = stringResource(R.string.no_notes_yet),
                        emptySubtitle = stringResource(R.string.tap_add_note),
                        onRefresh = { vm.loadNotes() },
                        content = {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(sortedNotes, key = { it.id }) { n ->
                                    val noteDeleteConfirm =
                                        stringResource(
                                            R.string.delete_note_confirm,
                                            n.title.ifBlank { stringResource(R.string.untitled) },
                                        )
                                    SwipeToDeleteContainer(
                                        enabled = swipeToDeleteEnabled,
                                        deleteConfirmMessage = noteDeleteConfirm,
                                        onDelete = {
                                            scope.launch {
                                                deleteOnlineNoteWithUndo(
                                                    note = n,
                                                    api = api,
                                                    snackbarHostState = snackbarHostState,
                                                    noteDeletedMsg = noteDeletedMsg,
                                                    undoActionLabel = undoActionLabel,
                                                    deleteFailedMsg = deleteFailedMsg,
                                                    saveFailedMsg = saveFailedMsg,
                                                    onRemovedFromList = { vm.removeNoteFromList(n.id) },
                                                    onReload = { vm.loadNotes() },
                                                )
                                            }
                                        },
                                    ) {
                                        NoteListCardWithMenu(
                                            note = n,
                                            onClick = { vm.setSelectedNote(n) },
                                            onDelete = {
                                                scope.launch {
                                                    deleteOnlineNoteWithUndo(
                                                        note = n,
                                                        api = api,
                                                        snackbarHostState = snackbarHostState,
                                                        noteDeletedMsg = noteDeletedMsg,
                                                        undoActionLabel = undoActionLabel,
                                                        deleteFailedMsg = deleteFailedMsg,
                                                        saveFailedMsg = saveFailedMsg,
                                                        onRemovedFromList = { vm.removeNoteFromList(n.id) },
                                                        onReload = { vm.loadNotes() },
                                                    )
                                                }
                                            },
                                            onArchive = { pendingArchiveNote = n },
                                            onChangeCategory = { pendingChangeCategoryNote = n },
                                            onClone = { pendingCloneNote = n },
                                            showShare = true,
                                            onShare = { shareServerNote = n },
                                            showPreview = noteListPreviewEnabled,
                                            previewMaxLines = notePreviewMaxLines,
                                            showDates = showNoteListDates,
                                            showCategories = showNoteListCategories,
                                            listDateFormat = listDateFormat,
                                            isUnlockedInSession = n.id in unlockedNoteIds,
                                        )
                                    }
                                }
                            }
                        },
                    )
                    }
                } else {
                    val noteActions = remember(api) { ApiNoteDetailActions(api) }
                    NoteDetailScreen(
                        modifier = Modifier.fillMaxSize(),
                        note = note,
                        actions = noteActions,
                        onBack = { vm.setSelectedNote(null) },
                        onUpdate = {
                            // Save responses carry no tags; keep the ones shown until the list reloads.
                            vm.setSelectedNote(if (it.tags == null) it.copy(tags = note.tags) else it)
                            vm.loadNotes()
                        },
                        onDelete = {
                            scope.launch {
                                noteActions.deleteNote(note.id)
                                vm.setSelectedNote(null)
                                vm.loadNotes()
                            }
                        },
                        onSaveFailed = { scope.launch { snackbarHostState.showSnackbar(saveFailedMsg) } },
                        imageLoader = imageLoader,
                        jottyServerUrl = jottyServerUrl,
                        apiKey = apiKey,
                        customHeaders = customHeaders,
                        serverCapabilitiesKey = serverCapabilitiesKey,
                        biometricStore = biometricStore,
                        biometricAutoUnlockEnabled = biometricAutoUnlockEnabled,
                        biometricSaveOfferEnabled = biometricSaveOfferEnabled,
                        categorySuggestions = noteCategories,
                        richEditorEnabled = richNoteEditorEnabled,
                        visualEditorSaveAsMarkdown = visualEditorSaveAsMarkdown,
                        compactTableToolbar = compactTableToolbar,
                        noteSnapshotsEnabled = noteSnapshotsEnabled,
                        openNotesInEditMode = openNotesInEditMode || openSelectedInEditMode,
                        defaultNoteEditMode = defaultNoteEditMode,
                        markdownEditorMonospace = markdownEditorMonospace,
                        api = api,
                        onClone = { pendingCloneNote = note },
                        localNotesForLinks = notes,
                        onOpenJottyItem = { ref ->
                            scope.openLinkedJottyItem(
                                ref = ref,
                                notes = notes,
                                api = api,
                                isOnline = true,
                                setSelectedNote = { vm.setSelectedNote(it) },
                                onOpenChecklist = onOpenChecklist,
                                showNotFound = { snackbarHostState.showSnackbar(linkedItemNotFoundMsg) },
                            )
                        },
                    )
                }
            }
        }
    }

    val listNoteActions = remember(api) { ApiNoteDetailActions(api) }

    pendingArchiveNote?.let { archiveNote ->
        val archived = isArchivedCategory(archiveNote.category)
        AlertDialog(
            onDismissRequest = { pendingArchiveNote = null },
            title = { Text(stringResource(if (archived) R.string.unarchive else R.string.archive)) },
            text = { Text(stringResource(R.string.archive_note_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = archiveNote
                        pendingArchiveNote = null
                        scope.launch {
                            val newCategory =
                                if (archived) {
                                    defaultUnarchiveCategory()
                                } else {
                                    JOTTY_ARCHIVE_CATEGORY
                                }
                            listNoteActions
                                .updateNote(
                                    noteId = target.id,
                                    title = target.title,
                                    content = target.content,
                                    category = newCategory,
                                    originalCategory = target.category,
                                ).onSuccess {
                                    vm.loadNotes()
                                }.onFailure {
                                    snackbarHostState.showSnackbar(saveFailedMsg)
                                }
                        }
                    },
                ) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingArchiveNote = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showTemplateDialog) {
        NoteFromTemplateDialog(
            api = api,
            onDismiss = { showTemplateDialog = false },
            onSelect = { template ->
                showTemplateDialog = false
                createAndOpenNote(
                    title = template.title.ifBlank { untitledTitle },
                    templateId = template.id,
                )
            },
        )
    }

    shareServerNote?.let { shareNote ->
        val displayTitle = shareNote.title.ifBlank { stringResource(R.string.untitled) }
        val exportTitle = stringResource(R.string.export_note)
        ShareServerDialog(
            itemType = "note",
            itemId = shareNote.id,
            itemTitle = displayTitle,
            api = api,
            capabilitiesKey = serverCapabilitiesKey,
            baseUrl = jottyServerUrl,
            onDismiss = { shareServerNote = null },
            onExportText = {
                val exported =
                    shareNoteTextExport(
                        context = context,
                        note = shareNote,
                        chooserTitle = exportTitle,
                    )
                if (!exported) {
                    scope.launch { snackbarHostState.showSnackbar(shareEncryptedLockedMsg) }
                }
                shareServerNote = null
            },
        )
    }

    pendingChangeCategoryNote?.let { targetNote ->
        ChangeCategoryDialog(
            initialCategory = targetNote.category,
            categorySuggestions = noteCategories,
            loading = changeCategoryLoading,
            onDismiss = {
                if (!changeCategoryLoading) pendingChangeCategoryNote = null
            },
            onConfirm = { newCategory ->
                scope.launch {
                    changeCategoryLoading = true
                    listNoteActions
                        .updateNote(
                            noteId = targetNote.id,
                            title = targetNote.title,
                            content = targetNote.content,
                            category = newCategory,
                            originalCategory = targetNote.category,
                        ).onSuccess {
                            pendingChangeCategoryNote = null
                            vm.loadNotes()
                        }.onFailure {
                            snackbarHostState.showSnackbar(saveFailedMsg)
                        }
                    changeCategoryLoading = false
                }
            },
        )
    }

    pendingCloneNote?.let { sourceNote ->
        CloneCategoryDialog(
            initialCategory = sourceNote.category,
            categorySuggestions = noteCategories,
            loading = cloneLoading,
            onDismiss = {
                if (!cloneLoading) pendingCloneNote = null
            },
            onConfirm = { targetCategory ->
                scope.launch {
                    cloneLoading = true
                    cloneNote(api, sourceNote, targetCategory)
                        .onSuccess { cloned ->
                            pendingCloneNote = null
                            vm.loadNotes()
                            vm.setSelectedNote(cloned)
                            snackbarHostState.showSnackbar(noteClonedMsg)
                        }
                        .onFailure { error ->
                            snackbarHostState.showSnackbar(
                                "$cloneFailedMsg: ${ApiErrorHelper.userMessage(context, error)}",
                            )
                        }
                    cloneLoading = false
                }
            },
        )
    }

}
