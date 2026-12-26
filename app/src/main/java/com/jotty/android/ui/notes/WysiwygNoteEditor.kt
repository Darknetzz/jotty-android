package com.jotty.android.ui.notes

import android.annotation.SuppressLint
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatListBulleted
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.StrikethroughS
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.Title
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.jotty.android.R
import com.jotty.android.ui.common.CategorySelector
import com.jotty.android.util.contentHasTable
import com.jotty.android.util.displayName
import com.jotty.android.util.isImage
import com.jotty.android.util.prepareNoteContentForWysiwyg

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun WysiwygNoteEditor(
    title: String,
    onTitleChange: (String) -> Unit,
    content: String,
    onContentChange: (String) -> Unit,
    contentReloadKey: String,
    category: String = "",
    onCategoryChange: ((String) -> Unit)? = null,
    categorySuggestions: List<String> = emptyList(),
    showHtmlSaveHint: Boolean = false,
    onEditorWebView: (android.webkit.WebView?) -> Unit = {},
    onEditorBridge: (WysiwygEditorBridge?) -> Unit = {},
    onEditorRendererGone: () -> Unit = {},
    jottyServerUrl: String? = null,
    apiKey: String? = null,
    customHeaders: Map<String, String> = emptyMap(),
    serverCapabilitiesKey: String? = null,
    compactTableToolbar: Boolean = false,
    attachmentTarget: NoteAttachmentTarget? = null,
    modifier: Modifier = Modifier,
) {
    var editorWebView by remember { mutableStateOf<WebView?>(null) }
    var editorBridge by remember { mutableStateOf<WysiwygEditorBridge?>(null) }
    var formatState by remember(contentReloadKey) { mutableStateOf(WysiwygFormatState()) }
    var showLinkDialog by remember { mutableStateOf(false) }
    var showImageDialog by rememberSaveable { mutableStateOf(false) }
    var showTableDialog by remember { mutableStateOf(false) }
    var urlInput by remember { mutableStateOf("") }
    var tableRows by remember { mutableStateOf("2") }
    var tableCols by remember { mutableStateOf("2") }
    // Snapshot HTML when entering visual mode; do not recompute when WYSIWYG sync updates [content].
    val editorHtml = remember(contentReloadKey) { prepareNoteContentForWysiwyg(content) }
    val noteHasTable = remember(contentReloadKey) { contentHasTable(editorHtml) }
    val surfaceColor = MaterialTheme.colorScheme.surface.toArgb()
    val textColor = MaterialTheme.colorScheme.onSurface.toArgb()
    val borderColor = MaterialTheme.colorScheme.outlineVariant.toArgb()

    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedTextField(
            value = title,
            onValueChange = onTitleChange,
            label = { Text(stringResource(R.string.title)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
        )
        if (onCategoryChange != null) {
            CategorySelector(
                category = category,
                onCategoryChange = onCategoryChange,
                suggestions = categorySuggestions,
            )
        }
        if (showHtmlSaveHint) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                shape = MaterialTheme.shapes.small,
            ) {
                Text(
                    text = stringResource(R.string.note_html_save_hint),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
        WysiwygFormatToolbar(
            state = formatState,
            noteHasTable = noteHasTable,
            compactTableToolbar = compactTableToolbar,
            editorWebView = editorWebView,
            onFormatStateUpdate = { formatState = it },
            onCommand = { script ->
                editorWebView?.evaluateJavascript(script) {
                    refreshWysiwygFormatState(editorWebView) { formatState = it }
                }
            },
            onInsertTable = { showTableDialog = true },
        )
        WysiwygWebEditor(
            htmlContent = editorHtml,
            contentReloadKey = contentReloadKey,
            backgroundColor = surfaceColor,
            textColor = textColor,
            borderColor = borderColor,
            onContentChange = onContentChange,
            onFormatStateChange = { formatState = it },
            onInsertLinkRequested = {
                urlInput = ""
                showLinkDialog = true
            },
            onInsertImageRequested = {
                urlInput = ""
                showImageDialog = true
            },
            onWebViewReady = {
                editorWebView = it
                onEditorWebView(it)
            },
            onBridgeReady = {
                editorBridge = it
                onEditorBridge(it)
            },
            onRendererGone = onEditorRendererGone,
            jottyServerUrl = jottyServerUrl,
            apiKey = apiKey,
            customHeaders = customHeaders,
            serverCapabilitiesKey = serverCapabilitiesKey,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .defaultMinSize(minHeight = 160.dp),
        )
    }

    if (showLinkDialog) {
        WysiwygUrlInsertDialog(
            titleRes = R.string.wysiwyg_insert_link_title,
            hintRes = R.string.wysiwyg_insert_link_hint,
            url = urlInput,
            onUrlChange = { urlInput = it },
            onDismiss = { showLinkDialog = false },
            onConfirm = { url ->
                showLinkDialog = false
                val escaped = escapeForJsString(url.trim())
                editorWebView?.evaluateJavascript("insertLinkWithUrl($escaped);", null)
            },
        )
    }
    if (showImageDialog) {
        NoteAttachmentDialog(
            target = attachmentTarget,
            onDismiss = { showImageDialog = false },
            onInsertImageUrl = { url ->
                showImageDialog = false
                val escaped = escapeForJsString(url.trim())
                editorWebView?.evaluateJavascript("insertImageWithUrl($escaped);", null)
            },
            onUploaded = { file ->
                showImageDialog = false
                val url = escapeForJsString(file.url.orEmpty())
                val name = escapeForJsString(file.displayName())
                editorWebView?.evaluateJavascript("insertAttachment($url, $name, ${file.isImage()});", null)
            },
        )
    }
    if (showTableDialog) {
        WysiwygTableInsertDialog(
            rows = tableRows,
            cols = tableCols,
            onRowsChange = { tableRows = it },
            onColsChange = { tableCols = it },
            onDismiss = { showTableDialog = false },
            onConfirm = { rows, cols ->
                showTableDialog = false
                editorWebView?.evaluateJavascript("insertTable($rows,$cols);", null)
            },
        )
    }
}

@Composable
private fun WysiwygTableInsertDialog(
    rows: String,
    cols: String,
    onRowsChange: (String) -> Unit,
    onColsChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit,
) {
    val rowCount = rows.toIntOrNull()?.coerceIn(1, 10) ?: 2
    val colCount = cols.toIntOrNull()?.coerceIn(1, 8) ?: 2
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wysiwyg_insert_table_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = rows,
                    onValueChange = { onRowsChange(it.filter { ch -> ch.isDigit() }.take(2)) },
                    label = { Text(stringResource(R.string.wysiwyg_table_rows)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = cols,
                    onValueChange = { onColsChange(it.filter { ch -> ch.isDigit() }.take(1)) },
                    label = { Text(stringResource(R.string.wysiwyg_table_cols)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(rowCount, colCount) }) {
                Text(stringResource(R.string.wysiwyg_insert))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun WysiwygUrlInsertDialog(
    titleRes: Int,
    hintRes: Int,
    url: String,
    onUrlChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(titleRes)) },
        text = {
            OutlinedTextField(
                value = url,
                onValueChange = onUrlChange,
                label = { Text(stringResource(hintRes)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(url) },
                enabled = url.isNotBlank(),
            ) {
                Text(stringResource(R.string.wysiwyg_insert))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun WysiwygFormatToolbar(
    state: WysiwygFormatState,
    noteHasTable: Boolean,
    compactTableToolbar: Boolean,
    editorWebView: WebView?,
    onFormatStateUpdate: (WysiwygFormatState) -> Unit,
    onCommand: (String) -> Unit,
    onInsertTable: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val showTableActions = noteHasTable || state.inTable
    var showTableMenu by remember { mutableStateOf(false) }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
        ) {
            WysiwygToolbarButton("undoEdit()", Icons.AutoMirrored.Filled.Undo, R.string.wysiwyg_undo, selected = false, onCommand)
            WysiwygToolbarButton("redoEdit()", Icons.AutoMirrored.Filled.Redo, R.string.wysiwyg_redo, selected = false, onCommand)
            WysiwygToolbarButton("cmd('bold')", Icons.Default.FormatBold, R.string.md_bold, state.bold, onCommand)
            WysiwygToolbarButton("cmd('italic')", Icons.Default.FormatItalic, R.string.md_italic, state.italic, onCommand)
            WysiwygToolbarButton("cmd('underline')", Icons.Default.FormatUnderlined, R.string.md_underline, state.underline, onCommand)
            WysiwygToolbarButton("cmd('strikeThrough')", Icons.Default.StrikethroughS, R.string.md_strikethrough, state.strikeThrough, onCommand)
            WysiwygToolbarButton("insertCode()", Icons.Default.Code, R.string.md_code, state.code, onCommand)
            WysiwygToolbarButton("cmd('formatBlock','H1')", Icons.Default.Title, R.string.md_heading_h1, state.heading1, onCommand)
            WysiwygToolbarButton("cmd('formatBlock','H2')", Icons.Default.Title, R.string.md_heading, state.heading2, onCommand)
            WysiwygToolbarButton("cmd('formatBlock','H3')", Icons.Default.Title, R.string.md_heading_h3, state.heading3, onCommand)
            WysiwygToolbarButton(
                "cmd('insertUnorderedList')",
                Icons.AutoMirrored.Filled.FormatListBulleted,
                R.string.md_list,
                state.unorderedList,
                onCommand,
            )
            WysiwygToolbarButton(
                "cmd('insertOrderedList')",
                Icons.Default.FormatListNumbered,
                R.string.md_numbered_list,
                state.orderedList,
                onCommand,
            )
            WysiwygToolbarButton("insertTaskList()", Icons.Default.CheckBox, R.string.md_task_list, selected = false, onCommand)
            WysiwygToolbarButton("cmd('formatBlock','blockquote')", Icons.Default.FormatQuote, R.string.md_quote, state.blockquote, onCommand)
            WysiwygToolbarButton("insertLink()", Icons.Default.Link, R.string.md_link, state.link, onCommand)
            WysiwygToolbarButton("insertImage()", Icons.Default.Image, R.string.md_image, selected = false, onCommand)
            if (showTableActions && !compactTableToolbar) {
                WysiwygToolbarButton("addTableRow(true)", Icons.Default.Add, R.string.wysiwyg_table_add_row, selected = false, onCommand)
                WysiwygToolbarButton("exitTable()", Icons.Default.ArrowDownward, R.string.wysiwyg_table_exit, selected = false, onCommand)
            }
            WysiwygTableToolbarButton(
                showTableActions = showTableActions,
                noteHasTable = noteHasTable,
                inTable = state.inTable,
                tableRows = state.tableRows,
                tableCols = state.tableCols,
                showMenu = showTableMenu,
                editorWebView = editorWebView,
                onFormatStateUpdate = onFormatStateUpdate,
                onShowMenuChange = { showTableMenu = it },
                onInsertTable = onInsertTable,
                onCommand = onCommand,
            )
        }
    }
}

@Composable
private fun WysiwygTableToolbarButton(
    showTableActions: Boolean,
    noteHasTable: Boolean,
    inTable: Boolean,
    tableRows: Int,
    tableCols: Int,
    showMenu: Boolean,
    editorWebView: WebView?,
    onFormatStateUpdate: (WysiwygFormatState) -> Unit,
    onShowMenuChange: (Boolean) -> Unit,
    onInsertTable: () -> Unit,
    onCommand: (String) -> Unit,
) {
    val tableLabel = stringResource(R.string.md_table)
    val menuLabel = stringResource(R.string.wysiwyg_table_menu)
    var menuRows by remember { mutableStateOf(tableRows) }
    var menuCols by remember { mutableStateOf(tableCols) }
    LaunchedEffect(tableRows, tableCols) {
        if (tableRows > 0) menuRows = tableRows
        if (tableCols > 0) menuCols = tableCols
    }
    val canDeleteRow = menuRows > 1 || (noteHasTable && menuRows == 0)
    val canDeleteColumn = menuCols > 1 || (noteHasTable && menuCols == 0)
    Box {
        IconButton(
            onClick = {
                if (noteHasTable) {
                    refreshWysiwygFormatState(editorWebView) { liveState ->
                        onFormatStateUpdate(liveState)
                        menuRows = liveState.tableRows
                        menuCols = liveState.tableCols
                        onShowMenuChange(true)
                    }
                    return@IconButton
                }
                refreshWysiwygFormatState(editorWebView) { liveState ->
                    onFormatStateUpdate(liveState)
                    menuRows = liveState.tableRows
                    menuCols = liveState.tableCols
                    if (liveState.inTable) {
                        onShowMenuChange(true)
                    } else {
                        onInsertTable()
                    }
                }
            },
        ) {
            Icon(
                Icons.Default.TableChart,
                contentDescription = if (showTableActions) menuLabel else tableLabel,
            )
        }
        DropdownMenu(
            expanded = showMenu && showTableActions,
            onDismissRequest = { onShowMenuChange(false) },
        ) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.wysiwyg_table_add_row_above)) },
            onClick = {
                onShowMenuChange(false)
                onCommand("addTableRow(false)")
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.wysiwyg_table_add_row)) },
            onClick = {
                onShowMenuChange(false)
                onCommand("addTableRow(true)")
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.wysiwyg_table_add_column_before)) },
            onClick = {
                onShowMenuChange(false)
                onCommand("addTableColumn(false)")
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.wysiwyg_table_add_column)) },
            onClick = {
                onShowMenuChange(false)
                onCommand("addTableColumn(true)")
            },
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.wysiwyg_table_delete_row)) },
            onClick = {
                onShowMenuChange(false)
                onCommand("deleteTableRow()")
            },
            enabled = canDeleteRow,
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.wysiwyg_table_delete_column)) },
            onClick = {
                onShowMenuChange(false)
                onCommand("deleteTableColumn()")
            },
            enabled = canDeleteColumn,
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.wysiwyg_table_exit)) },
            onClick = {
                onShowMenuChange(false)
                onCommand("exitTable()")
            },
        )
        if (noteHasTable) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.wysiwyg_insert_table_title)) },
                onClick = {
                    onShowMenuChange(false)
                    onInsertTable()
                },
            )
        }
        }
    }
}

@Composable
private fun WysiwygToolbarButton(
    script: String,
    icon: ImageVector,
    contentDescriptionRes: Int,
    selected: Boolean,
    onCommand: (String) -> Unit,
) {
    val label = stringResource(contentDescriptionRes)
    val filterSelectedDesc = stringResource(R.string.cd_filter_selected)
    val filterNotSelectedDesc = stringResource(R.string.cd_filter_not_selected)
    val backgroundColor =
        if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            Color.Transparent
        }
    val contentColor =
        if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    IconButton(
        onClick = {
            if (script.isNotBlank()) {
                onCommand(script)
            } else {
                onCommand("")
            }
        },
        modifier =
            Modifier
                .clip(CircleShape)
                .background(backgroundColor)
                .semantics {
                    stateDescription = if (selected) filterSelectedDesc else filterNotSelectedDesc
                },
        colors = IconButtonDefaults.iconButtonColors(contentColor = contentColor),
    ) {
        Icon(icon, contentDescription = label)
    }
}

private fun refreshWysiwygFormatState(
    webView: WebView?,
    onState: (WysiwygFormatState) -> Unit,
) {
    webView?.evaluateJavascript("getFormatState();") { result ->
        val json = parseWebViewJsonResult(result)
        if (json != null) {
            onState(parseWysiwygFormatStateJson(json))
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WysiwygWebEditor(
    htmlContent: String,
    contentReloadKey: String,
    backgroundColor: Int,
    textColor: Int,
    borderColor: Int,
    onContentChange: (String) -> Unit,
    onFormatStateChange: (WysiwygFormatState) -> Unit,
    onInsertLinkRequested: () -> Unit,
    onInsertImageRequested: () -> Unit,
    onWebViewReady: (WebView) -> Unit,
    onBridgeReady: (WysiwygEditorBridge) -> Unit,
    onRendererGone: () -> Unit,
    jottyServerUrl: String? = null,
    apiKey: String? = null,
    customHeaders: Map<String, String> = emptyMap(),
    serverCapabilitiesKey: String? = null,
    modifier: Modifier = Modifier,
) {
    val documentHtml =
        remember(contentReloadKey, htmlContent, backgroundColor, textColor, borderColor) {
            buildWysiwygEditorDocument(htmlContent, backgroundColor, textColor, borderColor)
        }
    val bridge =
        remember(contentReloadKey) {
            WysiwygEditorBridge(
                object : WysiwygEditorBridge.Listener {
                    override fun onContentChanged(html: String) {
                        onContentChange(html)
                    }

                    override fun onFormatStateChanged(json: String) {
                        onFormatStateChange(parseWysiwygFormatStateJson(json))
                    }

                    override fun onInsertLinkRequested() {
                        onInsertLinkRequested()
                    }

                    override fun onInsertImageRequested() {
                        onInsertImageRequested()
                    }
                },
            )
        }

    key(contentReloadKey) {
        AndroidView(
            modifier = modifier,
            factory = { context ->
                WebView(context).apply {
                    layoutParams =
                        ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                    setBackgroundColor(backgroundColor)
                    overScrollMode = View.OVER_SCROLL_NEVER
                    isVerticalScrollBarEnabled = true
                    isFocusable = true
                    isFocusableInTouchMode = true
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = false
                    settings.allowFileAccess = true
                    bridge.attachTo(this)
                    onBridgeReady(bridge)
                    val pageFinished: (WebView?) -> Unit = { view ->
                        bridge.endLoad()
                        view?.evaluateJavascript(
                            "(function(){ seedTableUiFromContent(); notifyFormatState(); })();",
                            null,
                        )
                        view?.requestFocus()
                    }
                    webViewClient =
                        if (!jottyServerUrl.isNullOrBlank() && !apiKey.isNullOrBlank()) {
                            WysiwygAuthWebViewClient(
                                baseUrl = jottyServerUrl,
                                apiKey = apiKey,
                                customHeaders = customHeaders,
                                capabilitiesKey = serverCapabilitiesKey,
                                onPageFinished = pageFinished,
                                onRendererGone = onRendererGone,
                            )
                        } else {
                            object : WebViewClient() {
                                override fun onPageFinished(
                                    view: WebView?,
                                    url: String?,
                                ) {
                                    pageFinished(view)
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?,
                                ): Boolean {
                                    onRendererGone()
                                    return true
                                }
                            }
                        }
                    loadDataWithBaseURL(
                        "file:///android_asset/",
                        documentHtml,
                        "text/html",
                        "UTF-8",
                        null,
                    )
                    onWebViewReady(this)
                }
            },
            update = { view ->
                view.setBackgroundColor(backgroundColor)
                onWebViewReady(view)
            },
            onRelease = { it.destroy() },
        )
    }
}

/**
 * Reads WYSIWYG HTML for save. Uses [WysiwygEditorBridge.deliverContentSnapshot] so large bodies
 * are not returned through evaluateJavascript JSON (which can mangle or truncate HTML).
 * When the user did not edit in the visual editor, [sessionContent] is returned unchanged.
 */
internal fun flushWysiwygContentForSave(
    webView: WebView?,
    bridge: WysiwygEditorBridge?,
    sessionContent: String,
    callback: (String) -> Unit,
) {
    if (webView == null || bridge == null) {
        callback(sessionContent)
        return
    }
    // Ask the page first: text typed just before saving may not have been reported yet.
    webView.evaluateJavascript("1") {
        if (bridge.wasEditedByUser()) {
            bridge.requestContentSnapshot { html -> callback(html) }
            webView.evaluateJavascript("AndroidBridge.deliverContentSnapshot(getContent());", null)
        } else {
            callback(sessionContent)
        }
    }
}
