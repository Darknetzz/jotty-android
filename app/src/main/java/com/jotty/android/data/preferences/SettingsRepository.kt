package com.jotty.android.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.gson.Gson
import com.jotty.android.data.api.ServerTheme
import com.google.gson.reflect.TypeToken
import com.jotty.android.ui.theme.DEFAULT_CUSTOM_ACCENT_HEX
import com.jotty.android.ui.theme.normalizeThemeAccentHex
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val gson = Gson()
private val instancesType = object : TypeToken<List<JottyInstance>>() {}.type

class SettingsRepository(
    private val context: Context,
    private val apiKeyStore: ApiKeyStorage = ApiKeyStore(context),
) {
    // API keys are stored in hardware-backed EncryptedSharedPreferences when available.
    // The instances JSON in DataStore stores apiKey as "" after migration to encrypted storage.

    /** Enrich a parsed instance with API key / custom headers from [ApiKeyStore]. */
    private fun JottyInstance.withStoredSecrets(): JottyInstance {
        val storedKey = apiKeyStore.getApiKey(id)
        val storedHeaders = apiKeyStore.getCustomHeaders(id)
        // Prefer the encrypted store; fall back to JSON values (pre-migration / unencrypted mode).
        var result = this
        if (storedKey != null) result = result.copy(apiKey = storedKey)
        if (storedHeaders != null) result = result.copy(customHeaders = storedHeaders)
        return result
    }

    val instances: Flow<List<JottyInstance>> =
        context.jottySettingsDataStore.data.map { prefs ->
            parseInstances(prefs[KEY_INSTANCES]).orEmpty().map { it.withStoredSecrets() }
        }.catch { emit(emptyList()) }

    val currentInstanceId: Flow<String?> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_CURRENT_INSTANCE_ID].takeIf { !it.isNullOrBlank() }
        }.catch { emit(null) }

    /** Default instance to select when opening app (e.g. after install). */
    val defaultInstanceId: Flow<String?> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_DEFAULT_INSTANCE_ID].takeIf { !it.isNullOrBlank() }
        }.catch { emit(null) }

    val currentInstance: Flow<JottyInstance?> =
        context.jottySettingsDataStore.data.map { prefs ->
            val list = parseInstances(prefs[KEY_INSTANCES]) ?: emptyList()
            val id = prefs[KEY_CURRENT_INSTANCE_ID]?.takeIf { it.isNotBlank() }
            list.find { it.id == id }?.withStoredSecrets()
        }.catch { emit(null) }

    val serverUrl: Flow<String?> = currentInstance.map { it?.serverUrl }
    val apiKey: Flow<String?> = currentInstance.map { it?.apiKey }

    val isConfigured: Flow<Boolean> = currentInstance.map { it != null }

    /** Theme mode: null/"system" = follow system; "light"; "dark". */
    val themeMode: Flow<String?> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_THEME_MODE].takeIf { !it.isNullOrBlank() }
                ?: migrateThemeModeFromLegacy(prefs[KEY_THEME])
        }.catch { emit(null) }

    /** Theme color: preset id or "custom". Default "default". */
    val themeColor: Flow<String> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_THEME_COLOR].takeIf { !it.isNullOrBlank() }
                ?: migrateThemeColorFromLegacy(prefs[KEY_THEME])
                ?: "default"
        }.catch { emit("default") }

    /** Custom accent `#RRGGBB` when [themeColor] is "custom". Default [DEFAULT_CUSTOM_ACCENT_HEX]. */
    val themeCustomAccentHex: Flow<String> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_THEME_CUSTOM_ACCENT]?.takeIf { !it.isNullOrBlank() }
                ?: DEFAULT_CUSTOM_ACCENT_HEX
        }.catch { emit(DEFAULT_CUSTOM_ACCENT_HEX) }

    /** Tint background/surface with the custom accent (vs neutral gray bases). Default false. */
    val themeCustomTintedBackgrounds: Flow<Boolean> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_THEME_CUSTOM_TINTED] ?: false
        }.catch { emit(false) }

    /** The Jotty theme last fetched for [instanceId] (theme colour "server"); null when none is cached. */
    fun serverTheme(instanceId: String?): Flow<ServerTheme?> =
        context.jottySettingsDataStore.data.map { prefs ->
            instanceId
                ?.let { prefs[serverThemeKey(it)] }
                ?.let { json -> runCatching { gson.fromJson(json, ServerTheme::class.java) }.getOrNull() }
        }.catch { emit(null) }

    suspend fun setServerTheme(
        instanceId: String,
        theme: ServerTheme?,
    ) {
        context.jottySettingsDataStore.edit {
            if (theme == null) it.remove(serverThemeKey(instanceId)) else it[serverThemeKey(instanceId)] = gson.toJson(theme)
        }
    }

    /** Start tab: "checklists", "notes", "settings". Default checklists. */
    val startTab: Flow<String?> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_START_TAB].takeIf { !it.isNullOrBlank() }
        }.catch { emit(null) }

    /** Swipe to delete list/note rows. Default false. */
    val swipeToDeleteEnabled: Flow<Boolean> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_SWIPE_TO_DELETE] ?: false
        }.catch { emit(false) }

    /** Drag handle to reorder checklist items among siblings. Default true. */
    val checklistDragReorderEnabled: Flow<Boolean> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_CHECKLIST_DRAG_REORDER] ?: true
        }.catch { emit(true) }

    /** Keyword emoji prefixes on checklist item labels (display only). Default true. */
    val showChecklistEmojis: Flow<Boolean> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_SHOW_CHECKLIST_EMOJIS] ?: true
        }.catch { emit(true) }

    /** Local note backups before save (encrypted and plaintext). Default true. */
    val noteSnapshotsEnabled: Flow<Boolean> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_NOTE_SNAPSHOTS] ?: true
        }.catch { emit(true) }

    /** Rich WYSIWYG note editor (WebView) instead of markdown source. Default false. */
    val richNoteEditorEnabled: Flow<Boolean> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_RICH_NOTE_EDITOR] ?: false
        }.catch { emit(false) }

    /** When enabled, visual editor saves convert HTML back to GFM/markdown when possible. Default false. */
    val visualEditorSaveAsMarkdownEnabled: Flow<Boolean> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_VISUAL_EDITOR_SAVE_AS_MARKDOWN] ?: false
        }.catch { emit(false) }

    /** Hide quick table toolbar buttons; table actions appear in the menu only. Default false. */
    val compactTableToolbarEnabled: Flow<Boolean> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_COMPACT_TABLE_TOOLBAR] ?: false
        }.catch { emit(false) }

    /** Hide Kanban columns with no tasks on project boards. Default false. */
    val kanbanHideEmptyColumns: Flow<Boolean> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_KANBAN_HIDE_EMPTY_COLUMNS] ?: false
        }.catch { emit(false) }

    /** Show note body preview on list cards. Default true. */
    val noteListPreviewEnabled: Flow<Boolean> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_NOTE_LIST_PREVIEW] ?: true
        }.catch { emit(true) }

    /** Max preview lines on note list cards when [noteListPreviewEnabled]; 0 = title only. Default 2. */
    val notePreviewMaxLines: Flow<Int> =
        context.jottySettingsDataStore.data.map { prefs ->
            normalizeNotePreviewMaxLines(prefs[KEY_NOTE_PREVIEW_MAX_LINES])
        }.catch { emit(DEFAULT_NOTE_PREVIEW_MAX_LINES) }

    /** Show updated date on note list cards. Default true. */
    val showNoteListDates: Flow<Boolean> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_SHOW_NOTE_LIST_DATES] ?: true
        }.catch { emit(true) }

    /** Show category on note list cards. Default true. */
    val showNoteListCategories: Flow<Boolean> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_SHOW_NOTE_LIST_CATEGORIES] ?: true
        }.catch { emit(true) }

    /** Note list date format: "date" (YYYY-MM-DD) or "relative". Default "date". */
    val listDateFormat: Flow<String> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_LIST_DATE_FORMAT].takeIf { it in LIST_DATE_FORMATS } ?: "date"
        }.catch { emit("date") }

    /** Monospace font for the markdown note editor. Default false. */
    val markdownEditorMonospace: Flow<Boolean> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_MARKDOWN_EDITOR_MONOSPACE] ?: false
        }.catch { emit(false) }

    /** Bottom nav labels: "show" or "icons_only". Default "show". */
    val bottomNavLabels: Flow<String> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_BOTTOM_NAV_LABELS].takeIf { it in BOTTOM_NAV_LABEL_MODES } ?: "show"
        }.catch { emit("show") }

    /** Open existing notes directly in edit mode. Default false. */
    val openNotesInEditMode: Flow<Boolean> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_OPEN_NOTES_IN_EDIT_MODE] ?: false
        }.catch { emit(false) }

    /** Default editor when rich editor is on: "markdown" or "visual". Default "markdown". */
    val defaultNoteEditMode: Flow<String> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_DEFAULT_NOTE_EDIT_MODE].takeIf { it in DEFAULT_NOTE_EDIT_MODES } ?: "markdown"
        }.catch { emit("markdown") }

    /** Default category for new notes; blank = uncategorized. */
    val defaultNoteCategory: Flow<String?> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_DEFAULT_NOTE_CATEGORY].takeIf { !it.isNullOrBlank() }
        }.catch { emit(null) }

    /** Default category for new checklists; blank = uncategorized. */
    val defaultChecklistCategory: Flow<String?> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_DEFAULT_CHECKLIST_CATEGORY].takeIf { !it.isNullOrBlank() }
        }.catch { emit(null) }

    /** Content padding: "compact" (8dp vertical) or "comfortable" (16dp vertical). Default "comfortable". */
    val contentPaddingMode: Flow<String> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_CONTENT_PADDING].takeIf { !it.isNullOrBlank() } ?: "comfortable"
        }.catch { emit("comfortable") }

    /** List sort order for notes and checklists: "updated", "created", "title". Default "updated". */
    val listSortOption: Flow<String> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_LIST_SORT].takeIf { !it.isNullOrBlank() } ?: "updated"
        }.catch { emit("updated") }

    /** Persisted category filter for the notes list; null = all categories. */
    val notesCategoryFilter: Flow<String?> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_NOTES_CATEGORY_FILTER].takeIf { !it.isNullOrBlank() }
        }.catch { emit(null) }

    /** Persisted category filter for the checklists list; null = all categories. */
    val checklistsCategoryFilter: Flow<String?> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_CHECKLISTS_CATEGORY_FILTER].takeIf { !it.isNullOrBlank() }
        }.catch { emit(null) }

    /** Reader text scale for note content and editor: 0.75, 0.85, 1.0, 1.15, 1.3. Default 1.0. */
    val readerTextScale: Flow<Float> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_READER_TEXT_SCALE] ?: 1.0f
        }.catch { emit(1.0f) }

    /** Motion effects: unset/"on" = off (default); "off" = on; "system" = follow device accessibility. */
    val reducedMotionMode: Flow<String?> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_REDUCED_MOTION].takeIf { !it.isNullOrBlank() }
        }.catch { emit(null) }

    /** Local storage & sync: enable local cache and sync. Default true. */
    val offlineModeEnabled: Flow<Boolean> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_OFFLINE_MODE] ?: true
        }.catch { emit(true) }

    /** Auto-prompt biometric when opening an encrypted note with a stored passphrase. Default true. */
    val biometricAutoUnlockEnabled: Flow<Boolean> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_BIOMETRIC_AUTO_UNLOCK] ?: true
        }.catch { emit(true) }

    /** Offer to remember passphrase with biometric after password decrypt. Default true. */
    val biometricSaveOfferEnabled: Flow<Boolean> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_BIOMETRIC_SAVE_OFFER] ?: true
        }.catch { emit(true) }

    /**
     * GitHub update check channel: `"stable"` (latest semver release) or `"dev"` (`dev-latest` pre-release).
     * Default stable.
     */
    val updateChannel: Flow<String> =
        context.jottySettingsDataStore.data.map { prefs ->
            prefs[KEY_UPDATE_CHANNEL].takeIf { !it.isNullOrBlank() } ?: "stable"
        }.catch { emit("stable") }

    /**
     * Adds or updates an instance. When [setAsCurrent] is true, also sets it as the current instance.
     *
     * When [ApiKeyStore.isEncrypted] is true (typical):
     *  - API key and custom headers are written to [ApiKeyStore] (commit, durable) BEFORE the DataStore edit.
     *    A crash after the encrypted write leaves a harmless orphan, never a missing secret.
     *  - DataStore JSON stores `apiKey=""` and empty `customHeaders` so secrets are never on disk in plain text.
     *
     * When encryption is unavailable: instance is stored as-is in DataStore (plain text).
     */
    suspend fun addInstance(
        instance: JottyInstance,
        setAsCurrent: Boolean = true,
    ) {
        val encrypted = apiKeyStore.isEncrypted
        if (encrypted) {
            apiKeyStore.setApiKey(instance.id, instance.apiKey) // commit + Dispatchers.IO inside
            apiKeyStore.setCustomHeaders(instance.id, instance.customHeaders)
        }
        context.jottySettingsDataStore.edit { prefs ->
            val toStore =
                if (encrypted) {
                    instance.copy(apiKey = "", customHeaders = emptyMap())
                } else {
                    instance
                }
            val list = parseInstances(prefs[KEY_INSTANCES]).orEmpty().toMutableList()
            if (list.none { it.id == toStore.id }) {
                list.add(toStore)
            } else {
                list[list.indexOfFirst { it.id == toStore.id }] = toStore
            }
            prefs[KEY_INSTANCES] = gson.toJson(list)
            if (setAsCurrent) prefs[KEY_CURRENT_INSTANCE_ID] = instance.id
        }
    }

    suspend fun removeInstance(id: String) {
        // Remove instance from DataStore first, then clean up secrets.
        // A crash between the two leaves an orphan secret — harmless, never an instance with no key.
        context.jottySettingsDataStore.edit { prefs ->
            val list = parseInstances(prefs[KEY_INSTANCES]).orEmpty().filter { it.id != id }
            prefs[KEY_INSTANCES] = gson.toJson(list)
            if (prefs[KEY_CURRENT_INSTANCE_ID] == id) {
                val defaultId = prefs[KEY_DEFAULT_INSTANCE_ID]?.takeIf { it != id }
                val fallback =
                    defaultId?.takeIf { list.any { inst -> inst.id == defaultId } }
                        ?: list.firstOrNull()?.id
                if (fallback != null) {
                    prefs[KEY_CURRENT_INSTANCE_ID] = fallback
                } else {
                    prefs.remove(KEY_CURRENT_INSTANCE_ID)
                }
            }
            if (prefs[KEY_DEFAULT_INSTANCE_ID] == id) prefs.remove(KEY_DEFAULT_INSTANCE_ID)
            prefs.remove(serverThemeKey(id))
        }
        apiKeyStore.removeApiKey(id)
        apiKeyStore.removeCustomHeaders(id)
    }

    suspend fun setCurrentInstanceId(id: String?) {
        context.jottySettingsDataStore.edit {
            if (id.isNullOrBlank()) it.remove(KEY_CURRENT_INSTANCE_ID) else it[KEY_CURRENT_INSTANCE_ID] = id
        }
    }

    suspend fun setDefaultInstanceId(id: String?) {
        context.jottySettingsDataStore.edit {
            val safeId = id?.takeIf { it.isNotBlank() }
            if (safeId == null) it.remove(KEY_DEFAULT_INSTANCE_ID) else it[KEY_DEFAULT_INSTANCE_ID] = safeId
        }
    }

    /** Disconnect: clear current instance but keep all instances saved. */
    suspend fun disconnect() {
        context.jottySettingsDataStore.edit { it.remove(KEY_CURRENT_INSTANCE_ID) }
    }

    suspend fun setThemeMode(value: String?) {
        context.jottySettingsDataStore.edit {
            if (value.isNullOrBlank()) it.remove(KEY_THEME_MODE) else it[KEY_THEME_MODE] = value
        }
    }

    suspend fun setThemeColor(value: String) {
        context.jottySettingsDataStore.edit {
            if (value == "default") it.remove(KEY_THEME_COLOR) else it[KEY_THEME_COLOR] = value
        }
    }

    suspend fun setThemeCustomAccentHex(hex: String) {
        val normalized = normalizeThemeAccentHex(hex) ?: DEFAULT_CUSTOM_ACCENT_HEX
        context.jottySettingsDataStore.edit {
            if (normalized == DEFAULT_CUSTOM_ACCENT_HEX) {
                it.remove(KEY_THEME_CUSTOM_ACCENT)
            } else {
                it[KEY_THEME_CUSTOM_ACCENT] = normalized
            }
            it[KEY_THEME_COLOR] = "custom"
        }
    }

    suspend fun setThemeCustomTintedBackgrounds(value: Boolean) {
        context.jottySettingsDataStore.edit {
            if (value) it[KEY_THEME_CUSTOM_TINTED] = true else it.remove(KEY_THEME_CUSTOM_TINTED)
        }
    }

    suspend fun setStartTab(value: String?) {
        context.jottySettingsDataStore.edit {
            if (value.isNullOrBlank()) it.remove(KEY_START_TAB) else it[KEY_START_TAB] = value
        }
    }

    suspend fun setSwipeToDeleteEnabled(value: Boolean) {
        context.jottySettingsDataStore.edit { it[KEY_SWIPE_TO_DELETE] = value }
    }

    suspend fun setChecklistDragReorderEnabled(value: Boolean) {
        context.jottySettingsDataStore.edit {
            if (value) it.remove(KEY_CHECKLIST_DRAG_REORDER) else it[KEY_CHECKLIST_DRAG_REORDER] = false
        }
    }

    suspend fun setShowChecklistEmojis(value: Boolean) {
        context.jottySettingsDataStore.edit {
            if (value) it.remove(KEY_SHOW_CHECKLIST_EMOJIS) else it[KEY_SHOW_CHECKLIST_EMOJIS] = false
        }
    }

    suspend fun setNoteSnapshotsEnabled(value: Boolean) {
        context.jottySettingsDataStore.edit {
            if (value) it.remove(KEY_NOTE_SNAPSHOTS) else it[KEY_NOTE_SNAPSHOTS] = false
        }
    }

    suspend fun setRichNoteEditorEnabled(value: Boolean) {
        context.jottySettingsDataStore.edit {
            if (value) it[KEY_RICH_NOTE_EDITOR] = true else it.remove(KEY_RICH_NOTE_EDITOR)
        }
    }

    suspend fun setVisualEditorSaveAsMarkdownEnabled(value: Boolean) {
        context.jottySettingsDataStore.edit {
            if (value) {
                it[KEY_VISUAL_EDITOR_SAVE_AS_MARKDOWN] = true
            } else {
                it.remove(KEY_VISUAL_EDITOR_SAVE_AS_MARKDOWN)
            }
        }
    }

    suspend fun setCompactTableToolbarEnabled(value: Boolean) {
        context.jottySettingsDataStore.edit {
            if (value) it[KEY_COMPACT_TABLE_TOOLBAR] = true else it.remove(KEY_COMPACT_TABLE_TOOLBAR)
        }
    }

    suspend fun setKanbanHideEmptyColumns(value: Boolean) {
        context.jottySettingsDataStore.edit {
            if (value) it[KEY_KANBAN_HIDE_EMPTY_COLUMNS] = true else it.remove(KEY_KANBAN_HIDE_EMPTY_COLUMNS)
        }
    }

    suspend fun setNoteListPreviewEnabled(value: Boolean) {
        context.jottySettingsDataStore.edit {
            if (value) it.remove(KEY_NOTE_LIST_PREVIEW) else it[KEY_NOTE_LIST_PREVIEW] = false
        }
    }

    suspend fun setNotePreviewMaxLines(value: Int) {
        val normalized = normalizeNotePreviewMaxLines(value)
        context.jottySettingsDataStore.edit {
            if (normalized == DEFAULT_NOTE_PREVIEW_MAX_LINES) {
                it.remove(KEY_NOTE_PREVIEW_MAX_LINES)
            } else {
                it[KEY_NOTE_PREVIEW_MAX_LINES] = normalized
            }
        }
    }

    suspend fun setShowNoteListDates(value: Boolean) {
        context.jottySettingsDataStore.edit {
            if (value) it.remove(KEY_SHOW_NOTE_LIST_DATES) else it[KEY_SHOW_NOTE_LIST_DATES] = false
        }
    }

    suspend fun setShowNoteListCategories(value: Boolean) {
        context.jottySettingsDataStore.edit {
            if (value) it.remove(KEY_SHOW_NOTE_LIST_CATEGORIES) else it[KEY_SHOW_NOTE_LIST_CATEGORIES] = false
        }
    }

    suspend fun setListDateFormat(value: String) {
        context.jottySettingsDataStore.edit {
            val v = value.lowercase().trim()
            if (v == "date" || v.isBlank()) it.remove(KEY_LIST_DATE_FORMAT) else it[KEY_LIST_DATE_FORMAT] = v
        }
    }

    suspend fun setMarkdownEditorMonospace(value: Boolean) {
        context.jottySettingsDataStore.edit {
            if (value) it[KEY_MARKDOWN_EDITOR_MONOSPACE] = true else it.remove(KEY_MARKDOWN_EDITOR_MONOSPACE)
        }
    }

    suspend fun setBottomNavLabels(value: String) {
        context.jottySettingsDataStore.edit {
            val v = value.lowercase().trim()
            if (v == "show" || v.isBlank()) it.remove(KEY_BOTTOM_NAV_LABELS) else it[KEY_BOTTOM_NAV_LABELS] = v
        }
    }

    suspend fun setOpenNotesInEditMode(value: Boolean) {
        context.jottySettingsDataStore.edit {
            if (value) it[KEY_OPEN_NOTES_IN_EDIT_MODE] = true else it.remove(KEY_OPEN_NOTES_IN_EDIT_MODE)
        }
    }

    suspend fun setDefaultNoteEditMode(value: String) {
        context.jottySettingsDataStore.edit {
            val v = value.lowercase().trim()
            if (v == "markdown" || v.isBlank()) {
                it.remove(KEY_DEFAULT_NOTE_EDIT_MODE)
            } else {
                it[KEY_DEFAULT_NOTE_EDIT_MODE] = v
            }
        }
    }

    suspend fun setDefaultNoteCategory(value: String?) {
        context.jottySettingsDataStore.edit {
            val trimmed = value?.trim().orEmpty()
            if (trimmed.isBlank()) it.remove(KEY_DEFAULT_NOTE_CATEGORY) else it[KEY_DEFAULT_NOTE_CATEGORY] = trimmed
        }
    }

    suspend fun setDefaultChecklistCategory(value: String?) {
        context.jottySettingsDataStore.edit {
            val trimmed = value?.trim().orEmpty()
            if (trimmed.isBlank()) {
                it.remove(KEY_DEFAULT_CHECKLIST_CATEGORY)
            } else {
                it[KEY_DEFAULT_CHECKLIST_CATEGORY] = trimmed
            }
        }
    }

    suspend fun setContentPaddingMode(value: String) {
        context.jottySettingsDataStore.edit {
            if (value == "comfortable") it.remove(KEY_CONTENT_PADDING) else it[KEY_CONTENT_PADDING] = value
        }
    }

    suspend fun setListSortOption(value: String) {
        context.jottySettingsDataStore.edit {
            if (value == "updated") it.remove(KEY_LIST_SORT) else it[KEY_LIST_SORT] = value
        }
    }

    suspend fun setNotesCategoryFilter(value: String?) {
        context.jottySettingsDataStore.edit {
            if (value.isNullOrBlank()) it.remove(KEY_NOTES_CATEGORY_FILTER) else it[KEY_NOTES_CATEGORY_FILTER] = value
        }
    }

    suspend fun setChecklistsCategoryFilter(value: String?) {
        context.jottySettingsDataStore.edit {
            if (value.isNullOrBlank()) it.remove(KEY_CHECKLISTS_CATEGORY_FILTER) else it[KEY_CHECKLISTS_CATEGORY_FILTER] = value
        }
    }

    suspend fun setReaderTextScale(value: Float) {
        context.jottySettingsDataStore.edit {
            if (value == 1.0f) it.remove(KEY_READER_TEXT_SCALE) else it[KEY_READER_TEXT_SCALE] = value
        }
    }

    suspend fun setReducedMotionMode(value: String?) {
        context.jottySettingsDataStore.edit {
            val v = value?.lowercase()?.trim()
            when {
                v.isNullOrBlank() -> it.remove(KEY_REDUCED_MOTION)
                v == "system" -> it[KEY_REDUCED_MOTION] = "system"
                else -> it[KEY_REDUCED_MOTION] = v
            }
        }
    }

    suspend fun setBiometricAutoUnlockEnabled(value: Boolean) {
        context.jottySettingsDataStore.edit { it[KEY_BIOMETRIC_AUTO_UNLOCK] = value }
    }

    suspend fun setBiometricSaveOfferEnabled(value: Boolean) {
        context.jottySettingsDataStore.edit { it[KEY_BIOMETRIC_SAVE_OFFER] = value }
    }

    suspend fun setOfflineModeEnabled(value: Boolean) {
        context.jottySettingsDataStore.edit { it[KEY_OFFLINE_MODE] = value }
    }

    suspend fun setUpdateChannel(value: String) {
        context.jottySettingsDataStore.edit {
            val v = value.lowercase().trim()
            if (v == "stable") it.remove(KEY_UPDATE_CHANNEL) else it[KEY_UPDATE_CHANNEL] = v
        }
    }

    /** Clear all data (instances + app preferences) including encrypted API keys. */
    suspend fun clearAll() {
        // DataStore first: a crash before the encrypted clear leaves harmless orphan keys.
        // The reverse would leave instances with no keys, breaking auth with no remediation.
        context.jottySettingsDataStore.edit { it.clear() }
        apiKeyStore.clearAll()
    }

    /**
     * One-time migration: if old server_url/api_key exist and no instances, create one instance and clear legacy keys.
     *
     * When [ApiKeyStorage.isEncrypted] is false, the API key stays in the instances JSON (same as pre-migration storage)
     * so we never clear legacy keys without retaining a usable credential.
     */
    suspend fun migrateFromLegacyIfNeeded() {
        val prefs = context.jottySettingsDataStore.data.first()
        if (!prefs[KEY_INSTANCES].isNullOrBlank()) return
        val url = prefs[KEY_SERVER_URL]?.takeIf { it.isNotBlank() } ?: return
        val key = prefs[KEY_API_KEY]?.takeIf { it.isNotBlank() } ?: return
        val trimmedKey = key.trim()
        val encrypted = apiKeyStore.isEncrypted
        val instance =
            JottyInstance(
                id = UUID.randomUUID().toString(),
                name = "Jotty",
                serverUrl = url.trim(),
                apiKey = if (encrypted) "" else trimmedKey,
            )
        if (encrypted) {
            // Write encrypted key (commit, durable) before DataStore edit.
            // A crash after this write and before the edit leaves a harmless orphan key;
            // the next launch re-runs this migration with a fresh UUID.
            apiKeyStore.setApiKey(instance.id, trimmedKey)
        }
        context.jottySettingsDataStore.edit { p ->
            if (!p[KEY_INSTANCES].isNullOrBlank()) return@edit // concurrent re-entry guard
            p[KEY_INSTANCES] = gson.toJson(listOf(instance))
            p[KEY_CURRENT_INSTANCE_ID] = instance.id
            p.remove(KEY_SERVER_URL)
            p.remove(KEY_API_KEY)
        }
    }

    /**
     * One-time migration: move any API keys still stored as plain text in the instances JSON
     * to [ApiKeyStore] (EncryptedSharedPreferences), then blank them out in DataStore.
     *
     * Safe to call on every launch — it is a no-op when all keys are already encrypted.
     * No-op when [ApiKeyStore.isEncrypted] is false (Keystore unavailable).
     */
    suspend fun migrateApiKeysToEncryptedStoreIfNeeded() {
        if (!apiKeyStore.isEncrypted) return
        val prefs = context.jottySettingsDataStore.data.first()
        val list = parseInstances(prefs[KEY_INSTANCES]).orEmpty()
        val plainTextInstances = list.filter { it.apiKey.isNotBlank() }
        if (plainTextInstances.isEmpty()) return
        // Write all keys to encrypted store first (commit, durable).
        // A crash before the DataStore edit leaves encrypted keys written but DataStore unchanged;
        // the next launch finds the same plaintext keys and re-runs — fully idempotent.
        plainTextInstances.forEach { instance ->
            if (apiKeyStore.getApiKey(instance.id) == null) {
                apiKeyStore.setApiKey(instance.id, instance.apiKey)
            }
            // If already in encrypted store (key non-null), the DataStore copy is stale —
            // still blank it below regardless.
        }
        context.jottySettingsDataStore.edit { p ->
            val current = parseInstances(p[KEY_INSTANCES]).orEmpty()
            val migrated = current.map { if (it.apiKey.isNotBlank()) it.copy(apiKey = "") else it }
            p[KEY_INSTANCES] = gson.toJson(migrated)
        }
    }

    /**
     * One-time migration: move custom HTTP headers stored in the instances JSON
     * to [ApiKeyStore], then clear them from DataStore.
     *
     * Safe to call on every launch. No-op when encryption is unavailable or nothing to migrate.
     */
    suspend fun migrateCustomHeadersToEncryptedStoreIfNeeded() {
        if (!apiKeyStore.isEncrypted) return
        val prefs = context.jottySettingsDataStore.data.first()
        val list = parseInstances(prefs[KEY_INSTANCES]).orEmpty()
        val plainTextHeaders = list.filter { it.customHeaders.isNotEmpty() }
        if (plainTextHeaders.isEmpty()) return
        plainTextHeaders.forEach { instance ->
            if (apiKeyStore.getCustomHeaders(instance.id) == null) {
                apiKeyStore.setCustomHeaders(instance.id, instance.customHeaders)
            }
        }
        context.jottySettingsDataStore.edit { p ->
            val current = parseInstances(p[KEY_INSTANCES]).orEmpty()
            val migrated =
                current.map {
                    if (it.customHeaders.isNotEmpty()) it.copy(customHeaders = emptyMap()) else it
                }
            p[KEY_INSTANCES] = gson.toJson(migrated)
        }
    }

    /** One-time migration: split legacy KEY_THEME into KEY_THEME_MODE and KEY_THEME_COLOR. */
    suspend fun migrateThemeToModeAndColorIfNeeded() {
        context.jottySettingsDataStore.edit { prefs ->
            val old = prefs[KEY_THEME]?.takeIf { it.isNotBlank() } ?: return@edit
            if (prefs[KEY_THEME_MODE] != null) return@edit
            val (mode, color) =
                when (old) {
                    "light" -> "light" to "default"
                    "dark" -> "dark" to "default"
                    "amoled" -> "dark" to "amoled"
                    "sepia" -> "light" to "sepia"
                    "midnight" -> "dark" to "midnight"
                    "rose" -> "light" to "rose"
                    "ocean" -> "light" to "ocean"
                    "forest" -> "light" to "forest"
                    else -> null to "default"
                }
            if (mode != null) prefs[KEY_THEME_MODE] = mode
            if (color != "default") prefs[KEY_THEME_COLOR] = color
            prefs.remove(KEY_THEME)
        }
    }

    companion object {
        private val KEY_INSTANCES = stringPreferencesKey("instances")
        private val KEY_CURRENT_INSTANCE_ID = stringPreferencesKey("current_instance_id")
        private val KEY_DEFAULT_INSTANCE_ID = stringPreferencesKey("default_instance_id")
        private val KEY_SERVER_URL = stringPreferencesKey("server_url")
        private val KEY_API_KEY = stringPreferencesKey("api_key")
        private val KEY_THEME = stringPreferencesKey("theme")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_THEME_COLOR = stringPreferencesKey("theme_color")
        private val KEY_THEME_CUSTOM_ACCENT = stringPreferencesKey("theme_custom_accent")
        private val KEY_THEME_CUSTOM_TINTED = booleanPreferencesKey("theme_custom_tinted")

        private fun serverThemeKey(instanceId: String) = stringPreferencesKey("server_theme_$instanceId")

        private fun migrateThemeModeFromLegacy(oldTheme: String?): String? {
            if (oldTheme.isNullOrBlank()) return null
            return when (oldTheme) {
                "light" -> "light"
                "dark", "amoled", "midnight" -> "dark"
                "sepia", "rose", "ocean", "forest" -> "light"
                else -> null
            }
        }

        private fun migrateThemeColorFromLegacy(oldTheme: String?): String? {
            if (oldTheme.isNullOrBlank()) return null
            return when (oldTheme) {
                "light", "dark" -> "default"
                "amoled" -> "amoled"
                "sepia" -> "sepia"
                "midnight" -> "midnight"
                "rose" -> "rose"
                "ocean" -> "ocean"
                "forest" -> "forest"
                else -> "default"
            }
        }

        private val KEY_START_TAB = stringPreferencesKey("start_tab")
        private val KEY_SWIPE_TO_DELETE = booleanPreferencesKey("swipe_to_delete_enabled")
        private val KEY_NOTE_SNAPSHOTS = booleanPreferencesKey("note_snapshots_enabled")
        private val KEY_RICH_NOTE_EDITOR = booleanPreferencesKey("rich_note_editor_enabled")
        private val KEY_VISUAL_EDITOR_SAVE_AS_MARKDOWN =
            booleanPreferencesKey("visual_editor_save_as_markdown_enabled")
        private val KEY_COMPACT_TABLE_TOOLBAR = booleanPreferencesKey("compact_table_toolbar_enabled")
        private val KEY_CHECKLIST_DRAG_REORDER = booleanPreferencesKey("checklist_drag_reorder_enabled")
        private val KEY_SHOW_CHECKLIST_EMOJIS = booleanPreferencesKey("show_checklist_emojis")
        private val KEY_KANBAN_HIDE_EMPTY_COLUMNS = booleanPreferencesKey("kanban_hide_empty_columns")
        private val KEY_NOTE_LIST_PREVIEW = booleanPreferencesKey("note_list_preview_enabled")
        private val KEY_NOTE_PREVIEW_MAX_LINES = intPreferencesKey("note_preview_max_lines")
        private val KEY_SHOW_NOTE_LIST_DATES = booleanPreferencesKey("show_note_list_dates")
        private val KEY_SHOW_NOTE_LIST_CATEGORIES = booleanPreferencesKey("show_note_list_categories")
        private val KEY_LIST_DATE_FORMAT = stringPreferencesKey("list_date_format")
        private val KEY_MARKDOWN_EDITOR_MONOSPACE = booleanPreferencesKey("markdown_editor_monospace")
        private val KEY_BOTTOM_NAV_LABELS = stringPreferencesKey("bottom_nav_labels")
        private val KEY_OPEN_NOTES_IN_EDIT_MODE = booleanPreferencesKey("open_notes_in_edit_mode")
        private val KEY_DEFAULT_NOTE_EDIT_MODE = stringPreferencesKey("default_note_edit_mode")
        private val KEY_DEFAULT_NOTE_CATEGORY = stringPreferencesKey("default_note_category")
        private val KEY_DEFAULT_CHECKLIST_CATEGORY = stringPreferencesKey("default_checklist_category")

        const val DEFAULT_NOTE_PREVIEW_MAX_LINES = 2
        private val NOTE_PREVIEW_MAX_LINES_OPTIONS = setOf(0, 1, 2, 4)
        private val LIST_DATE_FORMATS = setOf("date", "relative")
        private val BOTTOM_NAV_LABEL_MODES = setOf("show", "icons_only")
        private val DEFAULT_NOTE_EDIT_MODES = setOf("markdown", "visual")

        private fun normalizeNotePreviewMaxLines(value: Int?): Int =
            value?.takeIf { it in NOTE_PREVIEW_MAX_LINES_OPTIONS } ?: DEFAULT_NOTE_PREVIEW_MAX_LINES

        private val KEY_CONTENT_PADDING = stringPreferencesKey("content_padding")
        private val KEY_LIST_SORT = stringPreferencesKey("list_sort_option")
        private val KEY_NOTES_CATEGORY_FILTER = stringPreferencesKey("notes_category_filter")
        private val KEY_CHECKLISTS_CATEGORY_FILTER = stringPreferencesKey("checklists_category_filter")
        private val KEY_READER_TEXT_SCALE = floatPreferencesKey("reader_text_scale")
        private val KEY_REDUCED_MOTION = stringPreferencesKey("reduced_motion_mode")
        private val KEY_BIOMETRIC_AUTO_UNLOCK = booleanPreferencesKey("biometric_auto_unlock_enabled")
        private val KEY_BIOMETRIC_SAVE_OFFER = booleanPreferencesKey("biometric_save_offer_enabled")
        private val KEY_OFFLINE_MODE = booleanPreferencesKey("offline_mode_enabled")
        private val KEY_UPDATE_CHANNEL = stringPreferencesKey("update_channel")

        private fun parseInstances(json: String?): List<JottyInstance>? {
            if (json.isNullOrBlank()) return null
            return try {
                // Gson ignores Kotlin default values: older instance JSON without `customHeaders`
                // deserializes that property as null and would NPE on `.isNotEmpty()` / normalize.
                gson.fromJson<List<JottyInstance>>(json, instancesType)
                    ?.map { it.withNullSafeFields() }
                    ?: emptyList()
            } catch (_: Exception) {
                null
            }
        }

        /**
         * Coerce fields Gson may leave null despite non-null Kotlin types
         * (defaults are not applied when the property is missing from JSON).
         */
        private fun JottyInstance.withNullSafeFields(): JottyInstance {
            @Suppress("USELESS_ELVIS")
            val headers = customHeaders ?: emptyMap()
            @Suppress("USELESS_ELVIS")
            val key = apiKey ?: ""
            return if (headers === customHeaders && key === apiKey) this else copy(customHeaders = headers, apiKey = key)
        }
    }
}
