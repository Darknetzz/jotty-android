package com.jotty.android.util

/**
 * Jotty web often stores tables as HTML (user setting `tableSyntax: html`, the default).
 * [compose-markdown] / Markwon renders GFM pipe tables but not HTML `<table>` blocks, so cells
 * appear as a vertical stack of paragraphs. Convert HTML tables to GFM before display.
 */
private val regexDotIgnoreCase = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)

fun convertHtmlTablesToGfm(markdown: String): String {
    if (!markdown.contains("<table", ignoreCase = true)) {
        return markdown
    }
    val tablePattern = Regex("""<table\b[^>]*>.*?</table>""", regexDotIgnoreCase)
    return tablePattern
        .replace(markdown) { match ->
            "\n\n${htmlTableToGfm(match.value)}\n\n"
        }.replace(Regex("""\n{3,}"""), "\n\n")
}

/** Like [convertHtmlTablesToGfm], but keeps the note's own blank lines. */
private fun convertEditorTablesToGfm(html: String): String =
    editorTablePattern.replace(html) { match -> "$PARAGRAPH_EDGE${htmlTableToGfm(match.value)}$PARAGRAPH_EDGE" }

private val editorTablePattern = Regex("""<table\b[^>]*>.*?</table>""", regexDotIgnoreCase)

/**
 * Converts inline HTML color spans (common in web-authored notes) to a simpler
 * `<font color="...">...</font>` format that Markwon's HTML support can render.
 */
/**
 * Unwraps font-family spans from the Jotty web editor (TipTap) so Markwon sees plain text /
 * inner markdown instead of raw HTML that renders as broken tags (e.g. `pan style=...`).
 */
fun convertHtmlFontFamilySpans(markdown: String): String {
    if (!markdown.contains("font-family", ignoreCase = true)) {
        return markdown
    }
    val spanPattern =
        Regex(
            """<span\b[^>]*\bstyle\s*=\s*(['"])(?:(?!\1).)*font-family\s*:[^;'"]+(?:(?!\1).)*\1[^>]*>(.*?)</span>""",
            regexDotIgnoreCase,
        )
    var result = markdown
    var previous: String
    do {
        previous = result
        result = spanPattern.replace(result) { match -> match.groupValues[2] }
    } while (result != previous)
    return result
}

fun convertHtmlColorSpans(markdown: String): String {
    if (!markdown.contains("<span", ignoreCase = true)) {
        return markdown
    }
    val spanPattern =
        Regex("""<span\b([^>]*?)style\s*=\s*(['"])(.*?)\2([^>]*)>(.*?)</span>""", regexDotIgnoreCase)
    return spanPattern.replace(markdown) { match ->
        val styleValue = match.groupValues[3]
        val innerHtml = match.groupValues[5]
        val colorValue = extractCssColor(styleValue)?.let(::normalizeHtmlColor) ?: return@replace match.value
        """<font color="$colorValue">$innerHtml</font>"""
    }
}

private fun extractCssColor(styleValue: String): String? {
    val colorPattern = Regex("""(?:^|;)\s*color\s*:\s*([^;]+)""", RegexOption.IGNORE_CASE)
    return colorPattern.find(styleValue)?.groupValues?.getOrNull(1)?.trim()
}

private fun normalizeHtmlColor(rawColor: String): String {
    val color = rawColor.trim().removeSurrounding("\"").removeSurrounding("'")
    if (color.startsWith("#")) {
        return color
    }
    val rgbPattern = Regex("""rgba?\s*\(\s*(\d{1,3})\s*,\s*(\d{1,3})\s*,\s*(\d{1,3})(?:\s*,\s*[\d.]+\s*)?\)""", RegexOption.IGNORE_CASE)
    val rgbMatch = rgbPattern.matchEntire(color)
    if (rgbMatch != null) {
        val channels =
            (1..3).map { index ->
                rgbMatch.groupValues[index].toIntOrNull()?.coerceIn(0, 255) ?: 0
            }
        return "#%02x%02x%02x".format(channels[0], channels[1], channels[2])
    }
    return color
}

/**
 * Converts HTML `<img>` tags to Markdown image syntax.
 *
 * Jotty notes can contain HTML images (for example from pasted rich content).
 * `compose-markdown` does not reliably render those tags, but it does render
 * Markdown images.
 */
fun convertHtmlImagesToMarkdown(markdown: String): String {
    if (!markdown.contains("<img", ignoreCase = true) &&
        !markdown.contains("<figure", ignoreCase = true) &&
        !markdown.contains("<picture", ignoreCase = true)
    ) {
        return markdown
    }
    var result = markdown
    result = convertHtmlImageContainers(result, "figure")
    result = convertHtmlImageContainers(result, "picture")
    return convertStandaloneHtmlImgTags(result)
}

private fun convertHtmlImageContainers(
    markdown: String,
    tagName: String,
): String {
    val containerPattern =
        Regex("""<$tagName\b[^>]*>.*?</$tagName>""", regexDotIgnoreCase)
    return containerPattern.replace(markdown) { match ->
        val converted = convertSingleHtmlImageTag(match.value)
        converted ?: match.value
    }
}

private fun convertStandaloneHtmlImgTags(markdown: String): String {
    val imgPattern = Regex("""<img\b[^>]*?>""", RegexOption.IGNORE_CASE)
    return imgPattern.replace(markdown) { match ->
        convertSingleHtmlImageTag(match.value) ?: match.value
    }
}

private fun convertSingleHtmlImageTag(html: String): String? {
    val imgTagMatch = Regex("""<img\b[^>]*?>""", RegexOption.IGNORE_CASE).find(html)
    val imgTag = imgTagMatch?.value ?: return null
    val src = extractHtmlAttribute(imgTag, "src")?.trim().orEmpty()
    if (src.isBlank()) {
        return null
    }
    val alt = extractHtmlAttribute(imgTag, "alt")?.trim().orEmpty()
    return "![${escapeImageAltText(alt)}]($src)"
}

private fun extractHtmlAttribute(
    tag: String,
    attributeName: String,
): String? {
    val quotedPattern =
        Regex("""\b$attributeName\s*=\s*(['"])(.*?)\1""", regexDotIgnoreCase)
    quotedPattern.find(tag)?.groupValues?.getOrNull(2)?.let { return it }
    val unquotedPattern = Regex("""\b$attributeName\s*=\s*([^\s"'<>`]+)""", RegexOption.IGNORE_CASE)
    return unquotedPattern.find(tag)?.groupValues?.getOrNull(1)
}

private fun escapeImageAltText(alt: String): String =
    alt
        .replace("[", "\\[")
        .replace("]", "\\]")
        .replace("\n", " ")
        .trim()

private val rowPattern = Regex("""<tr\b[^>]*>(.*?)</tr>""", regexDotIgnoreCase)
private val cellPattern = Regex("""<t([hd])\b[^>]*>(.*?)</t\1>""", regexDotIgnoreCase)
private val cellAlignPattern =
    Regex("""^<t[hd]\b[^>]*?(?:\balign\s*=\s*["']?|\btext-align\s*:\s*)(left|center|right)""", RegexOption.IGNORE_CASE)

private fun gfmDelimiter(alignment: String?): String =
    when (alignment?.lowercase()) {
        "left" -> ":---"
        "center" -> ":---:"
        "right" -> "---:"
        else -> "---"
    }

private fun htmlTableToGfm(html: String): String {
    val rows =
        rowPattern.findAll(html).map { rowMatch ->
            val cells =
                cellPattern.findAll(rowMatch.groupValues[1]).map { cellMatch ->
                    val isHeader = cellMatch.groupValues[1].equals("h", ignoreCase = true)
                    htmlInlineToMarkdown(cellMatch.groupValues[2]) to isHeader
                }.toList()
            cells
        }.filter { it.isNotEmpty() }
            .toList()
    if (rows.isEmpty()) {
        return html
    }

    val headerRowIndex = rows.indexOfFirst { row -> row.any { it.second } }.takeIf { it >= 0 } ?: 0
    val headerCells = rows[headerRowIndex].map { it.first }
    val columnCount = headerCells.size.coerceAtLeast(rows.maxOfOrNull { it.size } ?: 0)
    if (columnCount == 0) {
        return html
    }

    val alignments =
        rowPattern
            .findAll(html)
            .map { row -> cellPattern.findAll(row.groupValues[1]).map { cellAlignPattern.find(it.value)?.groupValues?.get(1) }.toList() }
            .filter { it.isNotEmpty() }
            .elementAtOrNull(headerRowIndex)
            .orEmpty()
    val normalizedHeader = padRow(headerCells, columnCount)
    val dataRows =
        rows.withIndex()
            .filter { (index, _) -> index != headerRowIndex }
            .map { (_, row) -> padRow(row.map { it.first }, columnCount) }

    return buildString {
        appendLine("| ${normalizedHeader.joinToString(" | ")} |")
        appendLine("| ${List(columnCount) { gfmDelimiter(alignments.getOrNull(it)) }.joinToString(" | ")} |")
        for (row in dataRows) {
            appendLine("| ${row.joinToString(" | ")} |")
        }
    }.trimEnd()
}

private fun padRow(
    cells: List<String>,
    columnCount: Int,
): List<String> =
    buildList(columnCount) {
        for (i in 0 until columnCount) {
            add(escapeTableCell(cells.getOrElse(i) { "" }))
        }
    }

private fun escapeTableCell(text: String): String = text.replace("|", "\\|").replace("\n", " ").trim()

private val anchorPattern =
    Regex("""<a\s+[^>]*href\s*=\s*["']([^"']+)["'][^>]*>(.*?)</a>""", regexDotIgnoreCase)
private val tagPattern = Regex("<[^>]+>")

private fun htmlAnchorToMarkdown(match: MatchResult): String {
    val href = match.groupValues[1]
    val label = htmlInlineToMarkdown(match.groupValues[2]).ifBlank { href }
    return "[$label]($href)"
}

internal fun htmlInlineToMarkdown(html: String): String {
    // Images first: every tag still left after the loop below is dropped.
    var text = decodeBasicHtmlEntities(convertStandaloneHtmlImgTags(html.trim()))
    text = text.replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), " ")
    var iterations = 0
    while (iterations < 8) {
        val next =
            text
                .replace(anchorPattern, ::htmlAnchorToMarkdown)
                .replace(Regex("""<(strong|b)\b[^>]*>(.*?)</\1>""", regexDotIgnoreCase), "**$2**")
                .replace(Regex("""<(em|i)\b[^>]*>(.*?)</\1>""", regexDotIgnoreCase), "*$2*")
                .replace(htmlStrikePattern, "~~$1~~")
                .replace(Regex("""<code\b[^>]*>(.*?)</code>""", regexDotIgnoreCase), "`$1`")
                .replace(Regex("""<p\b[^>]*>""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""</p>""", RegexOption.IGNORE_CASE), " ")
                .replace(tagPattern, "")
        if (next == text) break
        text = next
        iterations++
    }
    return decodeBasicHtmlEntities(text).replace(Regex("\\s+"), " ").trim()
}

private val decimalEntityPattern = Regex("""&#(\d{1,7});""")
private val hexEntityPattern = Regex("""&#x([0-9a-fA-F]{1,6});""")

private fun decodeBasicHtmlEntities(text: String): String {
    val withNumeric =
        text
            .replace(decimalEntityPattern) { match ->
                val codePoint = match.groupValues[1].toIntOrNull() ?: return@replace match.value
                codePointToString(codePoint) ?: match.value
            }.replace(hexEntityPattern) { match ->
                val codePoint = match.groupValues[1].toIntOrNull(16) ?: return@replace match.value
                codePointToString(codePoint) ?: match.value
            }
    return withNumeric
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
}

private fun codePointToString(codePoint: Int): String? {
    if (codePoint < 0 || codePoint > 0x10FFFF) return null
    if (codePoint in 0xD800..0xDFFF) return null
    return String(Character.toChars(codePoint))
}

private val htmlHeadingPattern =
    Regex("""<h([1-6])\b[^>]*>(.*?)</h\1>""", regexDotIgnoreCase)
private val htmlParagraphPattern =
    Regex("""<p\b[^>]*>(.*?)</p>""", regexDotIgnoreCase)
private val htmlDivPattern =
    Regex("""<div\b[^>]*>(.*?)</div>""", regexDotIgnoreCase)
private val htmlStrikePattern =
    Regex("""<(?:strike|s|del)\b[^>]*>(.*?)</(?:strike|s|del)>""", regexDotIgnoreCase)

/** Private-use mark for the start and end of a paragraph or heading. */
internal const val PARAGRAPH_EDGE = '\uE005'
private val paragraphGapPattern = Regex("""$PARAGRAPH_EDGE(\n*)$PARAGRAPH_EDGE""")

/** Neighbouring paragraphs share one blank line. */
private fun resolveParagraphEdges(text: String): String =
    paragraphGapPattern
        .replace(text) { match -> "\n\n" + match.groupValues[1] }
        .replace(PARAGRAPH_EDGE.toString(), "\n\n")

/**
 * Converts block-level HTML from WYSIWYG saves into markdown before table/image conversion.
 *
 * Android WebView contenteditable often wraps Enter in `<div>` (or `<p>`) after bare text.
 * Replacements must include a leading newline so `Hello<div>World</div>` does not become
 * `HelloWorld`.
 */
fun convertHtmlStructuralElementsToMarkdown(content: String): String {
    if (!content.contains('<')) {
        return resolveParagraphEdges(content)
    }
    var result = content
    result =
        result.replace(htmlHeadingPattern) { match ->
            val level = match.groupValues[1].toIntOrNull() ?: 1
            val prefix = "#".repeat(level.coerceIn(1, 6))
            val text = htmlInlineToMarkdown(match.groupValues[2])
            "$PARAGRAPH_EDGE$prefix $text$PARAGRAPH_EDGE"
        }
    result =
        result.replace(htmlStrikePattern) { match ->
            "~~${htmlInlineToMarkdown(match.groupValues[1])}~~"
        }
    result =
        result.replace(htmlParagraphPattern) { match ->
            val text = htmlInlineToMarkdown(match.groupValues[1])
            // Empty <p><br></p> is one Enter blank line (same as empty div).
            if (text.isBlank()) "\n" else "$PARAGRAPH_EDGE$text$PARAGRAPH_EDGE"
        }
    result =
        result.replace(htmlDivPattern) { match ->
            val text = htmlInlineToMarkdown(match.groupValues[1])
            // Empty divs (often `<div><br></div>`) are blank lines from Enter.
            if (text.isBlank()) "\n" else "\n$text\n"
        }
    result = result.replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
    result = resolveParagraphEdges(result)
    // Do not collapse \n{3,} here — multiple Enter blank lines must survive for display/save.
    return result.trim()
}

/**
 * CommonMark/Markwon treat any run of blank lines like a single paragraph break.
 * Add one `&nbsp;` paragraph per blank line beyond the first so 1 vs 5 blank lines stay visibly
 * different in [NoteView].
 *
 * The first blank line of a run is always kept as a real blank line: it is the block separator,
 * and replacing it (e.g. with `<br>`) makes a tag-only line open a CommonMark HTML block that
 * swallows the rest of the note as raw text (GitHub #116). Fenced code blocks are left untouched.
 */
fun preserveExtraBlankLinesForDisplay(content: String): String {
    if (!content.contains('\n')) {
        return content
    }
    val out = ArrayList<String>()
    val pendingBlank = ArrayList<String>()
    var openFence: String? = null
    var seenContent = false

    fun flushBlank(pad: Boolean) {
        pendingBlank.forEachIndexed { index, blank ->
            if (pad && index > 0) {
                out.add(EXTRA_BLANK_LINE_PARAGRAPH)
            }
            out.add(blank)
        }
        pendingBlank.clear()
    }

    for (line in content.split('\n')) {
        val fence = openFence
        if (fence != null) {
            out.add(line)
            if (closesCodeFence(line, fence)) {
                openFence = null
            }
            continue
        }
        if (line.isBlank()) {
            pendingBlank.add(line)
            continue
        }
        flushBlank(pad = seenContent)
        seenContent = true
        out.add(line)
        openFence = codeFenceOpenPattern.find(line)?.groupValues?.get(1)
    }
    flushBlank(pad = false)
    return out.joinToString("\n")
}

private const val EXTRA_BLANK_LINE_PARAGRAPH = "&nbsp;"

/** Opening code fence: up to 3 spaces of indent, then 3+ backticks or tildes. */
private val codeFenceOpenPattern = Regex("""^ {0,3}(`{3,}|~{3,})""")

private fun closesCodeFence(
    line: String,
    openFence: String,
): Boolean {
    val trimmed = line.trim()
    return trimmed.length >= openFence.length && trimmed.all { it == openFence[0] }
}

/** Prevents `# heading| col |` from being parsed as one giant heading in Markwon. */
fun separateMarkdownHeadingsFromTables(content: String): String =
    content.replace(
        Regex("""(?m)^(#{1,6}\s+[^\n|]+)\|"""),
    ) { match ->
        "${match.groupValues[1]}\n\n|"
    }

private val gfmTableBlockPattern =
    Regex(
        """(?ms)^(\|[^\n]+\|)\s*\r?\n(\|[\s:|\-]+\|)\s*\r?\n((?:\|[^\n]+\|\s*(?:\r?\n)?)*)""",
    )

/** True when body contains a GFM pipe table (header + separator rows). */
fun contentContainsGfmTable(content: String): Boolean = gfmTableBlockPattern.containsMatchIn(content)

private fun parseGfmTableRow(line: String): List<String> =
    line
        .trim()
        .removePrefix("|")
        .removeSuffix("|")
        .split(unescapedPipePattern)
        .map { it.trim().replace("\\|", "|") }

private val unescapedPipePattern = Regex("""(?<!\\)\|""")

/** Converts GFM pipe tables to HTML for the WYSIWYG editor. */
fun convertGfmTablesToHtml(content: String): String {
    if (!content.contains('|')) {
        return content
    }
    return gfmTableBlockPattern.replace(content) { match ->
        val headerCells = parseGfmTableRow(match.groupValues[1])
        val bodyRows =
            match.groupValues[3]
                .lineSequence()
                .map { it.trim() }
                .filter { it.startsWith("|") }
                .map { parseGfmTableRow(it) }
                .toList()
        buildHtmlTable(headerCells, bodyRows, parseGfmTableRow(match.groupValues[2]).map(::alignAttribute))
    }
}

private fun alignAttribute(delimiter: String): String {
    val left = delimiter.startsWith(":")
    val right = delimiter.endsWith(":")
    return when {
        left && right -> " align=\"center\""
        left -> " align=\"left\""
        right -> " align=\"right\""
        else -> ""
    }
}

private fun buildHtmlTable(
    headerCells: List<String>,
    bodyRows: List<List<String>>,
    alignAttributes: List<String>,
): String {
    if (headerCells.isEmpty()) {
        return ""
    }
    return buildString {
        append("<table><thead><tr>")
        for ((i, cell) in headerCells.withIndex()) {
            append("<th${alignAttributes.getOrElse(i) { "" }}>").append(inlineMarkdownToHtml(cell)).append("</th>")
        }
        append("</tr></thead><tbody>")
        for (row in bodyRows) {
            append("<tr>")
            for (i in headerCells.indices) {
                // Cells beyond the last column are not shown in Markdown; keep their text in the last one.
                val cell = if (i == headerCells.lastIndex) row.drop(i).joinToString(" | ") else row.getOrElse(i) { "" }
                append("<td${alignAttributes.getOrElse(i) { "" }}>").append(inlineMarkdownToHtml(cell)).append("</td>")
            }
            append("</tr>")
        }
        append("</tbody></table>")
    }
}

private val markdownImagePattern = Regex("""!\[((?:\\.|[^\]\\])*)]\(([^)\s]+)\)""")
private val markdownCodePattern = Regex("""(?<!`)`([^`]+)`(?!`)""")
private val markdownLinkPattern = Regex("""\[((?:\\.|[^\]\\])+)]\(([^)\s]+)\)""")

/** Private-use markers around the index of an image/link held back from escaping and emphasis. */
private const val HELD_OPEN = ''
private const val HELD_CLOSE = ''

private fun markdownEmphasisToHtml(text: String): String =
    escapeHtmlText(text)
        .replace(Regex("""\*\*(.+?)\*\*"""), "<strong>$1</strong>")
        .replace(Regex("""\*(.+?)\*"""), "<em>$1</em>")
        .replace(Regex("""~~(.+?)~~"""), "<s>$1</s>")

internal fun inlineMarkdownToHtml(text: String): String {
    // Code, images and links are taken out first so a `*` or `&` in a URL is left alone.
    val held = ArrayList<String>()

    fun hold(html: String): String {
        held.add(html)
        return "$HELD_OPEN${held.lastIndex}$HELD_CLOSE"
    }

    var result = markdownCodePattern.replace(text) { match -> hold("<code>${escapeHtmlText(match.groupValues[1])}</code>") }
    result =
        markdownImagePattern.replace(result) { match ->
            val alt = match.groupValues[1].replace("\\[", "[").replace("\\]", "]")
            hold("""<img src="${escapeHtmlAttribute(match.groupValues[2])}" alt="${escapeHtmlAttribute(alt)}">""")
        }
    result =
        markdownLinkPattern.replace(result) { match ->
            val label = markdownEmphasisToHtml(match.groupValues[1])
            hold("""<a href="${escapeHtmlAttribute(match.groupValues[2])}">$label</a>""")
        }
    result = inlineHtmlTagPattern.replace(result) { match -> hold(match.value) }
    result = markdownEmphasisToHtml(result)
    // Last held first: a link's label can hold an image.
    for (index in held.indices.reversed()) {
        result = result.replace("$HELD_OPEN$index$HELD_CLOSE", held[index])
    }
    return result
}

internal fun escapeHtmlText(text: String): String =
    text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

private fun escapeHtmlAttribute(text: String): String = escapeHtmlText(text).replace("\"", "&quot;")

private val paragraphHeadingPattern =
    Regex(
        """<(p|div)\b[^>]*>(?:\s|&nbsp;)*(#{1,6})(?:\s|&nbsp;)+((?:[^<]|<(?!/?(?:p|div|br)\b))+?)(?:\s|&nbsp;|<br\s*/?>)*</\1>""",
        RegexOption.IGNORE_CASE,
    )

/** Renders markdown headings that were typed as text in a paragraph of an HTML note. */
fun normalizeHtmlParagraphHeadings(html: String): String =
    paragraphHeadingPattern.replace(html) { match ->
        val level = match.groupValues[2].length
        "<h$level>${match.groupValues[3]}</h$level>"
    }

/** Prepares note body for loading into the WYSIWYG WebView (HTML). */
fun prepareNoteContentForWysiwyg(content: String): String {
    val stripped = stripInvisibleUnicode(content)
    // Tags in Markdown code, or for a colour or underline, don't make it an HTML note.
    val structure = stripped.replace(markdownCodeTextPattern, "").replace(inlineHtmlTagPattern, "")
    if (noteContentContainsRawHtml(structure) || isSingleLineEditorHtml(structure)) {
        // Older versions saved typed Markdown as text in HTML paragraphs. Notes with only simple
        // HTML go through Markdown so that text is rendered; others keep their layout.
        val codeHasTags = markdownCodeTextPattern.findAll(stripped).any { it.value.contains('<') }
        return if (!codeHasTags && hasOnlySimpleHtml(stripped)) {
            markdownToEditorHtml(prepareWysiwygHtmlForMarkdown(stripped))
        } else {
            normalizeHtmlParagraphHeadings(stripped)
        }
    }
    return markdownToEditorHtml(stripped)
}

private val markdownCodeTextPattern = Regex("""(?m)^\s*```[\s\S]*?^\s*```|`[^`\n]+`""")

private val simpleHtmlTagPattern =
    Regex(
        """</?(?:p|div|br|h[1-6]|ul|ol|li|blockquote|strong|b|em|i|s|strike|del|code)\s*/?>|</a>|""" +
            """<a\s+href="[^"<>]*"\s*>|<img(?:\s+(?:src|alt)="[^"<>]*")+\s*/?>|""" +
            """<ol\s+start="\d+"\s*>|<input\s+type="checkbox"(?:\s+(?:checked|disabled)(?:="[^"<>]*")?)*\s*/?>""",
        RegexOption.IGNORE_CASE,
    )

/** True when every tag has a Markdown form, so nothing is lost by converting. */
private fun hasOnlySimpleHtml(html: String): Boolean =
    !html.replace(simpleHtmlTagPattern, "").replace(inlineHtmlTagPattern, "").contains('<')

private val editorTagPattern =
    Regex("""<(?:br|b|strong|i|em|u|s|strike|del|code|a|h[1-6]|ul|ol|blockquote)\b[^>]*>""", RegexOption.IGNORE_CASE)

/** HTML saved by the visual editor can lack the tags above, but it is always one line. */
private fun isSingleLineEditorHtml(content: String): Boolean =
    !content.contains('\n') && !content.contains('`') && editorTagPattern.containsMatchIn(content)

fun noteNeedsRichEditor(content: String): Boolean =
    noteContentContainsRawHtml(content) || contentContainsGfmTable(content)

/** True when the note body contains a markdown or HTML table. */
fun contentHasTable(content: String): Boolean =
    content.contains("<table", ignoreCase = true) || contentContainsGfmTable(content)

/**
 * Converts WYSIWYG / HTML note body back to markdown when switching to source mode.
 * Only for HTML from the editor: Markdown that mentions tags or entities would lose them.
 */
fun prepareWysiwygHtmlForMarkdown(content: String): String {
    val stripped = stripInvisibleUnicode(content)
    if (!stripped.contains('<')) {
        return releaseEscapedText(decodeBasicHtmlEntities(holdEscapedText(stripped)))
    }
    var result = holdInlineHtmlTags(convertHtmlCodeToMarkdown(holdEscapedText(stripped)))
    result = convertEditorTablesToGfm(result)
    result = convertHtmlBlockquotesToMarkdown(result)
    result = convertHtmlListsToMarkdown(result)
    result = convertHtmlStructuralElementsToMarkdown(result)
    result = convertHtmlImagesToMarkdown(result)
    result = result.replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
    // Links outside any block (e.g. an attached file inserted on a bare line).
    result = result.replace(anchorPattern, ::htmlAnchorToMarkdown)
    result =
        result
            .replace(Regex("""<(strong|b)\b[^>]*>(.*?)</\1>""", regexDotIgnoreCase), "**$2**")
            .replace(Regex("""<(em|i)\b[^>]*>(.*?)</\1>""", regexDotIgnoreCase), "*$2*")
            .replace(Regex("""<code\b[^>]*>(.*?)</code>""", regexDotIgnoreCase), "`$1`")
    result = result.replace(tagPattern, "")
    result = releaseEscapedText(decodeBasicHtmlEntities(result))
    result = separateMarkdownHeadingsFromTables(result)
    // Keep multiple blank lines (do not collapse \n{3,} → \n\n); view mode maps them to <br>.
    return result.trim()
}
