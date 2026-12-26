# Feature reference

How each feature behaves and where it lives in the code. For conventions and the "where to change what" table, see [AGENTS.md](../AGENTS.md). Offline storage and sync have their own page: [OFFLINE_SYNC.md](OFFLINE_SYNC.md).

Paths are relative to `app/src/main/java/com/jotty/android/`.

## Checklists

**Types.** Simple lists, and task projects (type `"task"`) that use `apiPath` for hierarchy and can show a Kanban board.

**List screen**
- Cards show progress "X / Y done", counting nested items.
- Pull to refresh, empty and error states, category filter chips including **Archived**.
- Swipe a card left to delete it (off by default; Settings → Behavior).
- Default category for new checklists: Settings → Behavior.
- Changes made elsewhere (web app, API) show up without a pull: the list is checked against the server when it is shown or returned to, and an open checklist on open, on return and every 30 seconds (`ui/common/RefreshOnResumeEffect.kt`, `data/local/ChecklistStaleness.kt`). See [Revalidation](OFFLINE_SYNC.md#revalidation-checklists).

**Simple checklist detail**
- Nested children are flattened with indentation; progress counts all of them.
- Checkbox completes or reopens an item. Tapping the text edits it inline.
- Renaming (including parents and nested paths) is an in-place `PATCH /api/checklists/{id}/items/{index}` via `updateChecklistItemText`; offline it queues an `UPDATE` op.
- Reorder among siblings with up/down buttons or a drag handle when the server exposes item ids (drag handle optional, Settings → Behavior). See [CHECKLIST_REORDER.md](CHECKLIST_REORDER.md).
- Section header ⋮ bulk actions: **To Do** → Check all / Clear all; **Completed** → Uncheck all / Clear all. Jotty has no bulk endpoint, so `util/ChecklistBulkActions.kt` turns each action into per-item ops (clears delete top-level items, highest index first, so paths stay valid). Offline-capable path: `OfflineChecklistsRepository.applyBulkItemOps`. Clearing asks for confirmation; the menus show a spinner while an action runs, because a second action would use stale positions.

**Kanban (task projects)**
- Inline title edit, drag reorder within a column (Settings → Behavior), column height follows content.
- Column status management and moving tasks between columns. Item fields (priority, dates, metadata) when the server supports them (`util/KanbanItemFieldsProbe.kt`).

**Detail and list ⋮ menus:** share (`/api/shares` on Jotty 1.29+, otherwise a text export), **Sort items** (simple lists, Jotty 1.29+), archive / unarchive (moves to category `Archive`), rename, **Change category**, **Clone** (with category picker, `util/JottyCloneHelper.kt`), delete.

## Notes

**List screen**
- Search, category filter chips including **Archived**, pull to refresh, empty and error states.
- **Tags:** a **Tags** chip before the category chips opens a menu of the tags on the listed notes with note counts; picking one keeps the notes with that tag or one nested under it (`home` also matches `home/garden`). Cards and the note view show the note's tags. Tags are read from the `tags` field of the notes the server returns (its `#hashtags`, Jotty 1.28+) and stored in Room, so the filter works offline; the app never calls `/api/tags`. A note edited offline keeps its old tags until it syncs. The chip is hidden when no note has tags (`util/NoteTags.kt`, `ui/common/TagFilterChip.kt`).
- **+**, the home-screen widget and the Android share sheet all create an "Untitled" note in the default category and open it in the editor.
- Overflow **New from template** (online, Jotty 1.29+): `GET /api/templates`, then create with `templateId`.
- Swipe a card left to delete (off by default; Settings → Behavior).

**Viewing**
- Markdown rendering with selectable text (`SelectionContainer`), clickable links (open in the browser), GFM tables.
- Jotty's HTML `<table>` blocks are converted to GFM in `util/MarkdownHtmlTables.kt` before rendering (Markwon does not lay out HTML tables).
- Extra blank lines are kept as spacing; see `preserveExtraBlankLinesForDisplay` ([#116](https://github.com/Darknetzz/jotty-android/issues/116)).

**Editing**
- Default: Markdown source editor with toolbar and list continuation on Enter (`NoteEditor.kt`, `MarkdownToolbar.kt`, `MarkdownEditing.kt`).
- Optional rich editor: Settings → Behavior → rich note editor, a bundled WebView WYSIWYG editor (`ui/notes/WysiwygNoteEditor.kt`).
- The visual editor renders Markdown as it is typed (`applyTypedMarkdown` in `ui/notes/WysiwygEditorDocument.kt`): block markers on the following space, inline markers when closed. It only reacts to typing (not paste or undo), waits for `compositionend` while the keyboard is composing, and skips code; block markers are also ignored in tables and lists. Anything it renders must survive `prepareWysiwygHtmlForMarkdown`.
- Switching between **Visual** and **Markdown** converts the body with `util/MarkdownHtmlTables.kt`: `prepareWysiwygHtmlForMarkdown` (also used on save when "save as Markdown" is on) and `prepareNoteContentForWysiwyg`. Both directions must keep images and links (`<img>` ↔ `![alt](url)`, `<a>` ↔ `[text](url)`), inside blocks too. Lists, quotes, tasks and inline code are in `util/WysiwygMarkdownBlocks.kt`; opening and saving must leave a note unchanged, line breaks included (`WysiwygMarkdownBlocksTest`; `WysiwygEditorTypingTest` types into the real WebView and needs an emulator, CI does not run it). View mode runs the same list, quote and code conversion, for notes saved as HTML ("Save visual edits as Markdown" off; it is on by default). Underline, colour and font tags stay as inline HTML (`inlineHtmlTagPattern`). `NoteDetailScreen` only converts a body the visual editor has changed (`bodyIsEditorHtml`).
- Editing web-origin HTML or tables shows a save hint (`NoteSaveBehavior.kt`).
- Drafts autosave to `NoteDraftStore` (files in `noBackupFilesDir`, not Room) until saved or discarded; opening a note with a draft offers to restore it. Never store encrypted-note plaintext there.

**Detail and list ⋮ menus:** copy, **Change category**, server share (`/api/shares` when available), archive / unarchive, **Clone** (encrypted bodies are copied as stored), delete (with confirmation), export / share (title and content).

### Encrypted notes

- XChaCha20-Poly1305 only; PGP-encrypted notes show a message pointing to the Jotty web app. Format details in [AGENTS.md → Encryption](../AGENTS.md#encryption-jotty).
- Lock icon on encrypted notes. **Decrypt** asks for the passphrase; the plaintext is cached for the session in `NoteDecryptionSession` (`ConcurrentHashMap`).
- **Encrypt** opens `EncryptNoteDialog` (passphrase of at least 12 characters) and wraps the body in frontmatter via `XChaCha20Encryptor`. If encryption returns null, the dialog shows an error.
- Encrypt and decrypt run on `Dispatchers.Default`; the dialogs show a loading state.
- **Biometric unlock (per note):** after a password decrypt, "Remember with biometric" stores the passphrase in `BiometricPassphraseStore` (Android Keystore, strong biometric). Reopening can auto-prompt, or the decrypt dialog offers the fingerprint (`BiometricNoteUnlock.kt`). Settings → Security controls auto-prompt, the remember offer, and clearing all stored passphrases.

### Images

- Markdown images `![alt](url)` render through compose-markdown with Coil.
- Jotty 1.29+ serves attachments at `/api/attachment/{noteUuid}/{name}`, which works with the API key. Older `/api/image|file|video/{user}/{file}` paths still appear in unmigrated or encrypted notes and need a browser session. `NoteImageUrls.isJottyMediaPath` recognises both for host rewriting.
- Images on the same host as the Jotty server are requested with `x-api-key` and the instance's custom headers: `util/NoteImageLoader.kt`, `createNoteImageLoader(context, baseUrl, apiKey, customHeaders)`; loaders are cached per base URL, key and headers. `MainScreen.kt` creates the loader and passes it to `NotesScreen`.
- The visual editor page is a local file, so a relative `/api/attachment/...` image arrives as `file:///api/attachment/...`; `WysiwygAuthWebViewClient` maps it to the instance (`wysiwygMediaRequestUrl`) and fetches it with the API key.

### Attachments (upload)

- The editor's image button (visual and Markdown) opens `ui/notes/NoteAttachmentDialog.kt`: **Photo or video** (Android photo picker), **File** (system file picker), or an image URL. No storage permission is needed.
- A picked file is streamed to `POST /api/attachment/{noteId}` (multipart field `file`, Jotty 1.31+) by `util/NoteAttachmentUpload.kt` (`NoteAttachmentUploader`). The server only stores the file; the app then inserts the returned root-relative `url` into the note: `![name](url)` for images, `[name](url)` for everything else. The note still has to be saved.
- **Older servers (1.25 to 1.30):** the upload answers 404/405. The app then reads `GET api/health`; a version below 1.31 shows "needs Jotty 1.31 or newer" and is remembered per instance for the session. An unknown version or a 404 on 1.31+ is shown as a normal error (the note may be gone).
- **Online only:** nothing is queued. The buttons are disabled with a reason when the server is unreachable or the key is rejected, and for a note that only exists on the device (`OfflineNotesRepository.attachmentTargetId` is null for local-only notes and conflict copies).
- **Encrypted notes:** the file is stored unencrypted on the server, so the app asks for confirmation once per dialog before opening the picker.
- Errors: 413 (over the server's maximum file size), 403 (not allowed to edit), no answer from the server, anything else via `ApiErrorHelper`. The file is uploaded as it is, without resizing.
- A file uploaded and then not saved into the note stays on the server; `DELETE /api/attachment/{noteId}/{name}` is in `JottyApi` but has no UI yet.

## Instances and setup

- Instances live in `SettingsRepository` (`JottyInstance`): URL, API key, optional accent colour (`colorHex`) and custom HTTP headers.
- **Custom headers** (for example reverse-proxy auth) are encrypted with the instance when the Keystore is available, sent on every API request and on same-host note images (including the WYSIWYG editor), and redacted from debug HTTP logs (`util/CustomHttpHeaders.kt`).
- **Default instance** (`defaultInstanceId`) is opened when the app starts without a current instance; set it with the star in Setup or Settings.
- Settings → **Manage instances** adds, edits and deletes instances without disconnecting. **Disconnect** clears only the current instance.
- **Test connection** (and Save) runs `ConnectionDiagnostics`: `api/health`, then an authenticated `api/summary`. `ConnectionTestResultCard` shows user, version and latency, or a titled failure with likely causes. A 401 or 403 failure carries `ConnectionDiagnostics.Action.OpenApiKeySettings`, shown as an **Open API key settings in Jotty** button.
- **Jotty's API key page** is `/settings/user-info` on the instance (Settings → Profile in the web app, the same route since 1.25). The route is in one place, `apiKeySettingsUrlFromServerUrl()` in `util/ServerUrlInput.kt`; the setup button, the failed connection test and the rejected-key states all open it in the browser. The browser has its own Jotty session and does not send the instance's custom headers.
- Servers older than Jotty 1.25.0 are refused at setup (`util/JottyServerVersion.kt`); a missing or unparsable version is allowed.

## Settings

- **Overview:** dashboard from `api/summary` plus an **Account** card from `GET api/user` (avatar, username, role, encryption method, last login), health check (`api/health`). The avatar loads through the instance's image loader; without one the initials are shown.
- **Connection status:** the Overview card shows **Connected**, **Server unreachable** (`api/health` failed) or **API key rejected** (the server answered 401 to an authenticated call). A rejected key also shows a banner on every screen; see [OFFLINE_SYNC.md](OFFLINE_SYNC.md#rejected-api-key).
- **Manage instances**, **Manage categories** (browse-only notes and checklist categories from `GET api/categories`; also in list overflow menus).
- **Appearance:** language, theme, palettes, accent hex, reader text size, content padding. Theme colour **Jotty server** uses the theme chosen in Jotty on the current instance (`GET api/theme`, Jotty 1.29+), mapped to Material colours in `ui/theme/ServerColorScheme.kt`. It is cached per instance in DataStore (`SettingsRepository.serverTheme`) and refreshed on start, on instance switch and when selected (`util/ServerThemeSync.kt`). A fixed Jotty theme overrides light/dark mode; a `system` one follows it. With nothing cached, or on a 404/405, the default palette is used.
- **Behavior:** rich note editor, drag reorder for checklists and Kanban, swipe to delete, default note and checklist categories, **Local storage & sync**, **Manage pending** ([OFFLINE_SYNC.md](OFFLINE_SYNC.md)).
- **Security:** biometric unlock status, auto-prompt on open, remember-passphrase offer, clear all stored passphrases.
- **Troubleshooting:** export or clear debug logs (`AppLog`'s rotating log file, `util/DebugLogExporter.kt`).
- **About:** version, changelog, **Check for updates** (see below).

## Entry points

- **Deep link** `jotty-android://open/note/{noteId}` opens a note. `MainActivity` is `singleTask` and reads the id in both `onCreate` and `onNewIntent`; `JottyAppContent` → `MainScreen` → `NotesScreen` pass it down and clear it after opening.
- **Share target:** `ACTION_SEND` with `text/plain` from another app creates a note from the shared subject and text (`MainActivity`).
- **Home-screen widget:** `widget/QuickAddNoteWidget.kt` (Glance) is a single button that launches `MainActivity` with `EXTRA_QUICK_ADD_NOTE`, which reuses the share flow to open a new empty note.

## In-app updates

- Settings → About → **Check for updates** queries the GitHub releases API (`data/updates/UpdateChecker.kt`, `GitHubApi.kt`) on the selected **update channel**: Stable (latest release) or Dev (`dev-latest` pre-release). Results are cached for 5 minutes; errors are not.
- The changelog shown for an update comes from the bundled `CHANGELOG.md` asset (`BundledChangelog.kt`, copied from the repository root at build time) or from GitHub for newer versions.
- The APK is downloaded to the app cache and installed with the system installer (`util/ApkInstallHelper.kt`). Signing-key mismatches and version-code downgrades (for example dev → stable) are detected and explained instead of failing silently.
- Network access is only on demand; see [PRIVACY_POLICY.md](PRIVACY_POLICY.md).

## Diagnostics

- `util/AppLog.kt`: tagged logging into a rotating file in app-private, non-backed-up storage (`util/PersistentLogStore.kt`: two files of up to 512 KB), so logs survive crashes and restarts. Uncaught exceptions are flushed to the file before the process dies, and each start logs a session marker and, on Android 11+, why the previous process ended (crash, ANR, low memory). `d` also goes to logcat in debug builds. Exported or cleared from Settings → Troubleshooting.
- HTTP logging (`ApiClient`) only in debug builds.
- ProGuard keeps Gson, Bouncy Castle and all data model classes (`app/proguard-rules.pro`).

## Languages

English (default, `res/values/`) and Norwegian Bokmål (`res/values-nb/`). The app follows the phone's language unless one is picked under **Settings → Appearance → Language** (`util/AppLocale.kt`):

- Android 13+: the choice is stored by the system (`LocaleManager`), and the app also appears in the system's per-app language settings via `res/xml/locales_config.xml`.
- Android 12 and older: the choice is a small preference applied in `attachBaseContext` of `MainActivity` and `JottyApp`. The activity is recreated at once; text produced through the application context (some sync and error messages) switches after the app is restarted.

To add a language: add `res/values-xx/strings.xml` (same names and placeholders; leave out `translatable="false"` entries), list it in `locales_config.xml` and `AppLocale.SUPPORTED`, and add its endonym as a non-translatable `app_language_name_xx` string.
