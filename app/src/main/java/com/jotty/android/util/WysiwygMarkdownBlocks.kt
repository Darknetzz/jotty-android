package com.jotty.android.util

/*
 * Lists, quotes and inline code between Markdown and the HTML of the visual editor.
 * Loading and saving must agree on the line breaks around a block (see [EditorBlock]), or a note
 * gains blank lines every time it is edited.
 */

private val ignoreCaseDotAll = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)

/** Private-use stand-ins for literal `<`, `>` and `&`, so text such as `<div>` in code isn't stripped as a tag. */
private const val HELD_LT = '\uE002'
private const val HELD_GT = '\uE003'
private const val HELD_AMP = '\uE004'

internal fun holdEscapedText(html: String): String =
    html
        .replace("&amp;", HELD_AMP.toString())
        .replace("&lt;", HELD_LT.toString())
        .replace("&gt;", HELD_GT.toString())

internal fun releaseEscapedText(text: String): String = text.replace(HELD_LT, '<').replace(HELD_GT, '>').replace(HELD_AMP, '&')

/** Inline formatting without a Markdown form. It stays HTML in the note, as the web app writes it. */
internal val inlineHtmlTagPattern =
    Regex(
        """</(?:u|ins|mark|sub|sup|kbd|abbr|font|span)>|<(?:u|ins|mark|sub|sup|kbd|abbr|font|span)(?:\s+(?:style|color|face|class|title|data-[\w-]+)="[^"<>]*")*\s*>""" +
            // An image with a size: Markdown images have none.
            """|<img(?=[^<>]*\s(?:width|height)=)(?:\s+(?:src|alt|title|width|height|style|class|data-[\w-]+)="[^"<>]*")+\s*/?>""",
        RegexOption.IGNORE_CASE,
    )

/** Kept on save, but not rendered from Markdown: closed sections would hide their text in the editor. */
private val collapsibleTagPattern = Regex("""</?(?:details|summary)(?:\s+open(?:="[^"<>]*")?)?\s*>""", RegexOption.IGNORE_CASE)
private val keptSpanStylePattern = Regex("""color|font-family""", RegexOption.IGNORE_CASE)

/** Holds back the tags of [inlineHtmlTagPattern]; the bare or font-size spans the WebView adds are dropped. */
internal fun holdInlineHtmlTags(html: String): String {
    val keptSpans = ArrayDeque<Boolean>()
    val withSections = collapsibleTagPattern.replace(html) { match -> HELD_LT + match.value.drop(1).dropLast(1) + HELD_GT }
    return inlineHtmlTagPattern.replace(withSections) { match ->
        val tag = match.value
        val keep =
            when {
                tag.startsWith("</span", ignoreCase = true) -> keptSpans.removeLastOrNull() ?: false
                tag.startsWith("<span", ignoreCase = true) -> keptSpanStylePattern.containsMatchIn(tag).also { keptSpans.addLast(it) }
                else -> true
            }
        if (keep) HELD_LT + tag.drop(1).dropLast(1).replace('&', HELD_AMP) + HELD_GT else ""
    }
}

// region Markdown to editor HTML

private enum class EditorBlock {
    TEXT,
    HEADING,
    TABLE,
    LIST,
    QUOTE,
}

/** Newlines that saving puts between two blocks by itself, without any `<br>` between them. */
private fun newlinesFromSave(
    previous: EditorBlock,
    next: EditorBlock,
): Int {
    fun isOwnParagraph(block: EditorBlock) = block == EditorBlock.HEADING || block == EditorBlock.TABLE
    return when {
        isOwnParagraph(previous) && isOwnParagraph(next) -> 2
        isOwnParagraph(previous) || isOwnParagraph(next) -> 2
        previous == EditorBlock.TEXT && next == EditorBlock.TEXT -> 0
        previous == EditorBlock.TEXT -> 1
        previous == EditorBlock.LIST && next == EditorBlock.TEXT -> 1
        previous == EditorBlock.QUOTE && next == EditorBlock.QUOTE -> 3
        else -> 2
    }
}

private class EditorHtmlBuilder {
    private val out = StringBuilder()
    private var previous: EditorBlock? = null
    private var blankLines = 0

    fun blankLine() {
        blankLines++
    }

    fun add(
        block: EditorBlock,
        html: String,
    ) {
        val before = previous
        val breaks =
            when {
                before == null -> blankLines
                // Without a break between them two quotes would be saved as one.
                before == EditorBlock.QUOTE && block == EditorBlock.QUOTE -> maxOf(1, blankLines + 1 - newlinesFromSave(before, block))
                else -> maxOf(0, blankLines + 1 - newlinesFromSave(before, block))
            }
        repeat(breaks) { out.append("<br>") }
        out.append(html)
        previous = block
        blankLines = 0
    }

    fun build(): String {
        repeat(blankLines) { out.append("<br>") }
        return out.toString()
    }
}

private val fencePattern = Regex("""^\s*(`{3,}|~{3,})""")
private val headingPattern = Regex("""^(#{1,6})\s+(.+)$""")
private val htmlHeadingLinePattern = Regex("""<h[1-6]\b""", RegexOption.IGNORE_CASE)
private val quoteLinePattern = Regex("""^ {0,3}> ?(.*)$""")
private val listItemPattern = Regex("""^(\s*)([-*+]|\d{1,9}[.)])[ \t]+(.*)$""")
private val rulePattern = Regex("""^\s*([-*_])(?:\s*\1){2,}\s*$""")
private val taskPattern = Regex("""^\[([ xX])](?:\s+(.*))?$""")

internal fun markdownToEditorHtml(markdown: String): String {
    val html = EditorHtmlBuilder()
    val pending = ArrayList<String>()
    var openFence: String? = null

    fun flush() {
        if (pending.isNotEmpty()) addMarkdownLines(html, pending)
        pending.clear()
    }

    for (line in markdown.lines()) {
        val fence = openFence
        val marker = fencePattern.find(line)?.groupValues?.get(1)
        when {
            fence != null -> {
                // Code is shown as it is written; nothing in it is Markdown.
                if (line.isEmpty()) html.blankLine() else html.add(EditorBlock.TEXT, escapeHtmlText(line))
                val trimmed = line.trim()
                if (trimmed.length >= fence.length && trimmed.all { it == fence[0] }) openFence = null
            }
            marker != null -> {
                flush()
                openFence = marker
                html.add(EditorBlock.TEXT, escapeHtmlText(line))
            }
            else -> pending.add(line)
        }
    }
    flush()
    return html.build()
}

private fun addMarkdownLines(
    html: EditorHtmlBuilder,
    source: List<String>,
) {
    // A converted table takes the line breaks after it along, so start a new line there.
    val lines =
        convertGfmTablesToHtml(source.joinToString("\n"))
            .replace(Regex("""</table>(?=[^\n])"""), "</table>\n")
            .split('\n')
    var index = 0
    while (index < lines.size) {
        val line = lines[index]
        val heading = headingPattern.find(line)
        when {
            line.isBlank() -> html.blankLine()
            line.contains("<table", ignoreCase = true) -> html.add(EditorBlock.TABLE, line)
            htmlHeadingLinePattern.containsMatchIn(line) -> html.add(EditorBlock.HEADING, line)
            heading != null -> {
                val level = heading.groupValues[1].length
                html.add(EditorBlock.HEADING, "<h$level>${inlineMarkdownToHtml(heading.groupValues[2].trim())}</h$level>")
            }
            quoteLinePattern.matches(line) -> {
                val quoted = lines.drop(index).takeWhile { quoteLinePattern.matches(it) }
                addQuote(html, quoted)
                index += quoted.size
                continue
            }
            // An indented first item can belong to an item above a blank line: leave it as text.
            parseListItem(line)?.indent == 0 -> {
                val items = readListItems(lines, index)
                html.add(EditorBlock.LIST, listItemsToHtml(items))
                index += items.sumOf { it.lines.size }
                continue
            }
            else -> html.add(EditorBlock.TEXT, inlineMarkdownToHtml(line))
        }
        index++
    }
}

private fun addQuote(
    html: EditorHtmlBuilder,
    quoted: List<String>,
) {
    val inner = quoted.map { quoteLinePattern.find(it)?.groupValues?.get(1).orEmpty() }
    // The editor has no nested quotes, so those stay as text.
    if (inner.any { quoteLinePattern.matches(it) } || inner.all { it.isBlank() }) {
        quoted.forEach { html.add(EditorBlock.TEXT, inlineMarkdownToHtml(it)) }
    } else {
        html.add(EditorBlock.QUOTE, "<blockquote>${markdownToEditorHtml(inner.joinToString("\n"))}</blockquote>")
    }
}

private class MarkdownListItem(
    val indent: Int,
    val orderedNumber: Int?,
    val contentIndent: Int,
    text: String,
) {
    val lines = mutableListOf(text)
}

private fun indentWidth(whitespace: String): Int = whitespace.sumOf { char -> if (char == '\t') 4 else 1 }

private fun parseListItem(line: String): MarkdownListItem? {
    if (rulePattern.matches(line)) return null
    val match = listItemPattern.find(line) ?: return null
    val (space, marker, text) = match.destructured
    val indent = indentWidth(space)
    return MarkdownListItem(indent, marker.dropLast(1).toIntOrNull(), indent + marker.length + 1, text)
}

/** Items from [start] up to the first line that is neither an item nor an indented continuation. */
private fun readListItems(
    lines: List<String>,
    start: Int,
): List<MarkdownListItem> {
    val items = ArrayList<MarkdownListItem>()
    for (line in lines.drop(start)) {
        if (line.isBlank() || rulePattern.matches(line)) break
        val item = parseListItem(line)
        if (item != null) {
            items.add(item)
            continue
        }
        val last = items.last()
        if (indentWidth(line.takeWhile { it.isWhitespace() }) < last.contentIndent) break
        last.lines.add(line.trim())
    }
    return items
}

private fun listItemsToHtml(items: List<MarkdownListItem>): String {
    class OpenList(
        val indent: Int,
        val tag: String,
    )

    val out = StringBuilder()
    val open = ArrayDeque<OpenList>()

    fun close() {
        out.append("</li></${open.removeLast().tag}>")
    }

    for (item in items) {
        val tag = if (item.orderedNumber != null) "ol" else "ul"
        // Less than two extra spaces is not enough to nest an item.
        while (open.size > 1 && item.indent < open[open.size - 2].indent + 2) close()
        val current = open.lastOrNull()
        val isNested = current != null && item.indent >= current.indent + 2
        when {
            current == null || isNested -> Unit
            current.tag == tag -> out.append("</li>")
            else -> close()
        }
        if (current == null || isNested || current.tag != tag) {
            val start = item.orderedNumber?.takeIf { it != 1 }?.let { " start=\"$it\"" }.orEmpty()
            out.append("<$tag$start>")
            open.addLast(OpenList(item.indent, tag))
        }
        out.append("<li>").append(listItemTextToHtml(item.lines))
    }
    while (open.isNotEmpty()) close()
    return out.toString()
}

private fun listItemTextToHtml(lines: List<String>): String {
    val task = taskPattern.find(lines.first())
    val checkbox =
        when (task?.groupValues?.get(1)) {
            null -> ""
            " " -> "<input type=\"checkbox\">&nbsp;"
            else -> "<input type=\"checkbox\" checked=\"\">&nbsp;"
        }
    val first = if (task != null) task.groupValues[2] else lines.first()
    return checkbox + (listOf(first) + lines.drop(1)).joinToString("<br>") { inlineMarkdownToHtml(it) }
}

// endregion

// region Editor HTML to Markdown

private val endsWithParagraphPattern = Regex("""(?:</(?:p|h[1-6])>\s*|\n|$PARAGRAPH_EDGE)(?:<br\s*/?>)*$""", RegexOption.IGNORE_CASE)
private val startsWithParagraphPattern = Regex("""^(?:</p>)*(?:\n|(?:</p>|<br\s*/?>)*(?:<(?:p|h[1-6])\b|$PARAGRAPH_EDGE))""", RegexOption.IGNORE_CASE)
private val endsWithListPattern = Regex("""</[uo]l>\s*$""", RegexOption.IGNORE_CASE)

/** Paragraphs, headings and converted tables bring their own blank line. */
private fun followsParagraph(
    html: String,
    start: Int,
): Boolean = endsWithParagraphPattern.containsMatchIn(html.substring(maxOf(0, start - 64), start))

private fun precedesParagraph(
    html: String,
    end: Int,
): Boolean = startsWithParagraphPattern.containsMatchIn(html.substring(end, minOf(html.length, end + 64)))

private val paragraphOrListTagPattern = Regex("""<(/?)(p|ul|ol)\b[^>]*>""", RegexOption.IGNORE_CASE)

/**
 * The WebView's list command nests the list in the current paragraph, which would flatten the
 * list to one line. Ends the paragraph before the list instead (a leftover `</p>` is harmless).
 */
private fun endParagraphsBeforeLists(html: String): String {
    val out = StringBuilder(html.length)
    var copied = 0
    var openParagraph: MatchResult? = null
    for (tag in paragraphOrListTagPattern.findAll(html)) {
        val isOpening = tag.groupValues[1].isEmpty()
        if (tag.groupValues[2].equals("p", ignoreCase = true)) {
            openParagraph = tag.takeIf { isOpening }
            continue
        }
        val paragraph = openParagraph ?: continue
        openParagraph = null
        if (!isOpening) continue
        val textStart = paragraph.range.last + 1
        val text = html.substring(textStart, tag.range.first)
        if (text.isBlank()) {
            out.append(html, copied, paragraph.range.first)
        } else {
            out.append(html, copied, tag.range.first).append("</p>")
        }
        copied = tag.range.first
    }
    return out.append(html, copied, html.length).toString()
}

private val listTagPattern = Regex("""<(/?)(ul|ol|li)\b([^>]*)>""", RegexOption.IGNORE_CASE)
private val startAttributePattern = Regex("""\bstart\s*=\s*["']?(\d{1,9})""", RegexOption.IGNORE_CASE)

/** Converts HTML lists from the visual editor, nested ones and checkboxes too, into markdown list lines. */
fun convertHtmlListsToMarkdown(content: String): String {
    if (!content.contains("<li", ignoreCase = true)) {
        return content
    }
    val html = endParagraphsBeforeLists(content)
    val out = StringBuilder(html.length)
    var copied = 0
    var listStart = 0
    var writer: MarkdownListWriter? = null
    for (tag in listTagPattern.findAll(html)) {
        val isOpening = tag.groupValues[1].isEmpty()
        val name = tag.groupValues[2].lowercase()
        val current = writer
        if (current == null) {
            if (!isOpening || name == "li") continue
            listStart = tag.range.first
            out.append(html, copied, listStart)
            copied = tag.range.last + 1
            writer = MarkdownListWriter().apply { openList(name, tag.groupValues[3]) }
            continue
        }
        current.text(html.substring(copied, tag.range.first))
        copied = tag.range.last + 1
        when {
            name == "li" && isOpening -> current.openItem()
            name == "li" -> current.closeItem()
            isOpening -> current.openList(name, tag.groupValues[3])
            else -> current.closeList()
        }
        if (current.isDone) {
            out.append(current.markdownBetween(html, listStart, copied))
            writer = null
        }
    }
    writer?.let { out.append(it.markdownBetween(html, listStart, html.length)) }
    return out.append(html, copied, html.length).toString()
}

private class MarkdownListWriter {
    private class OpenList(
        val ordered: Boolean,
        var number: Int,
        val indent: Int,
    ) {
        var contentIndent = indent + 2
        var itemHasLine = true
    }

    private val lists = ArrayDeque<OpenList>()
    private val lines = ArrayList<String>()
    private val buffer = StringBuilder()

    val isDone: Boolean get() = lists.isEmpty()

    fun openList(
        name: String,
        attributes: String,
    ) {
        flush()
        val start = startAttributePattern.find(attributes)?.groupValues?.get(1)?.toIntOrNull() ?: 1
        lists.addLast(OpenList(name == "ol", start, lists.lastOrNull()?.contentIndent ?: 0))
    }

    fun closeList() {
        flush()
        lists.removeLastOrNull()
    }

    fun openItem() {
        flush()
        lists.lastOrNull()?.itemHasLine = false
    }

    fun closeItem() {
        val list = lists.lastOrNull() ?: return
        if (list.itemHasLine) flush() else writeItem(list)
    }

    fun text(html: String) {
        buffer.append(html)
    }

    private fun flush() {
        val list = lists.lastOrNull()
        when {
            list == null -> buffer.clear()
            !list.itemHasLine -> writeItem(list)
            else -> {
                itemLines(buffer.toString()).forEach { lines.add(" ".repeat(list.contentIndent) + it) }
                buffer.clear()
            }
        }
    }

    private fun writeItem(list: OpenList) {
        val html = buffer.toString()
        buffer.clear()
        val marker = if (list.ordered) "${list.number++}." else "-"
        list.contentIndent = list.indent + marker.length + 1
        list.itemHasLine = true
        val checkbox = checkboxPattern.find(html)?.value
        val task =
            when {
                checkbox == null -> ""
                checkedPattern.containsMatchIn(checkbox) -> "[x] "
                else -> "[ ] "
            }
        val text = itemLines(html)
        lines.add(" ".repeat(list.indent) + "$marker $task${text.firstOrNull().orEmpty()}")
        text.drop(1).forEach { lines.add(" ".repeat(list.contentIndent) + it) }
    }

    private fun itemLines(html: String): List<String> =
        html
            .split(itemLineBreakPattern)
            .map { htmlInlineToMarkdown(it) }
            .filter { it.isNotBlank() }

    fun markdownBetween(
        html: String,
        start: Int,
        end: Int,
    ): String {
        while (lists.isNotEmpty()) closeList()
        if (lines.isEmpty()) return ""
        val before = if (followsParagraph(html, start)) "" else "\n"
        val after = if (precedesParagraph(html, end)) "" else "\n"
        return before + lines.joinToString("\n") + after
    }

    private companion object {
        val checkboxPattern = Regex("""<input\b[^>]*\bcheckbox\b[^>]*>""", RegexOption.IGNORE_CASE)
        val checkedPattern = Regex("""\schecked\b""", RegexOption.IGNORE_CASE)
        val itemLineBreakPattern = Regex("""<br\s*/?>|</(?:p|div)>\s*<(?:p|div)\b[^>]*>""", RegexOption.IGNORE_CASE)
    }
}

private val htmlBlockquotePattern = Regex("""<blockquote\b[^>]*>(.*?)</blockquote>""", ignoreCaseDotAll)
private val adjacentBlockquotePattern = Regex("""</blockquote>\s*<blockquote\b[^>]*>""", RegexOption.IGNORE_CASE)

/** Converts HTML quotes from the visual editor into `> ` lines. */
fun convertHtmlBlockquotesToMarkdown(content: String): String {
    if (!content.contains("<blockquote", ignoreCase = true)) {
        return content
    }
    // Enter in a quote starts a new <blockquote>; keep those together as one quote.
    val html = adjacentBlockquotePattern.replace(content, "<br>")
    return htmlBlockquotePattern.replace(html) { match ->
        val text = convertHtmlStructuralElementsToMarkdown(convertHtmlListsToMarkdown(match.groupValues[1]))
        val start = match.range.first
        val before =
            when {
                followsParagraph(html, start) -> ""
                endsWithListPattern.containsMatchIn(html.substring(maxOf(0, start - 16), start)) -> "\n\n"
                else -> "\n"
            }
        // Text right below a quote would become part of it, so a blank line has to follow.
        val after = if (precedesParagraph(html, match.range.last + 1)) "" else "\n\n"
        // The marker is held back as well: a bare `>` could close a stray `<`.
        val lines = text.lines().joinToString("\n") { line -> if (line.isBlank()) "$HELD_GT" else "$HELD_GT $line" }
        if (text.isBlank()) "" else before + lines + after
    }
}

private val htmlCodePattern = Regex("""(<pre\b[^>]*>\s*)?<code\b[^>]*>(.*?)</code>""", ignoreCaseDotAll)

/** Converts inline `<code>` to backticks. Follow up with [releaseEscapedText]. */
internal fun convertHtmlCodeToMarkdown(content: String): String {
    if (!content.contains("<code", ignoreCase = true)) {
        return content
    }
    return htmlCodePattern.replace(content) { match ->
        val text = match.groupValues[2].replace(Regex("<[^>]+>"), "")
        when {
            match.groupValues[1].isNotEmpty() -> match.value
            text.isEmpty() -> ""
            else -> "`${holdEscapedText(text)}`"
        }
    }
}

// endregion
