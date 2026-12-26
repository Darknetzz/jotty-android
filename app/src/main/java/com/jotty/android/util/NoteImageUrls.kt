package com.jotty.android.util

import com.jotty.android.data.api.ApiClient
import java.net.URI

/**
 * Resolves note image URLs for Coil / Markdown rendering.
 * Jotty stores paths such as `/api/attachment/{noteUuid}/{file}` (1.29+), legacy
 * `/api/image|file|video/{user}/{file}` (root-relative), or absolute URLs from another
 * host the user used in the web app.
 */
internal fun resolveNoteImageUrl(
    src: String,
    baseUrl: String?,
): String {
    val trimmed = unwrapMarkdownUrlSrc(src.trim())
    if (trimmed.isEmpty()) return trimmed
    if (trimmed.startsWith("data:", ignoreCase = true)) return trimmed
    if (isAbsoluteHttpUrl(trimmed)) {
        return rewriteJottyMediaHostToInstance(trimmed, baseUrl)
    }
    if (baseUrl.isNullOrBlank()) return trimmed
    val normalized = ApiClient.normalizeBaseUrl(baseUrl)
    return try {
        URI(normalized).resolve(trimmed).toString()
    } catch (_: Exception) {
        "${normalized.trimEnd('/')}/$trimmed"
    }
}

internal fun isJottyMediaPath(path: String?): Boolean {
    if (path.isNullOrBlank()) return false
    return path.startsWith("/api/attachment/") ||
        path.startsWith("/api/image/") ||
        path.startsWith("/api/file/") ||
        path.startsWith("/api/video/")
}

/**
 * URL to fetch (with the API key) for a sub-resource the WYSIWYG WebView asks for, or null when
 * the WebView should load it itself. The editor page is a local file, so a root-relative Jotty
 * media path such as `/api/attachment/...` arrives as `file:///api/attachment/...`.
 */
internal fun wysiwygMediaRequestUrl(
    requestUrl: String,
    baseUrl: String?,
): String? =
    try {
        val parsed = URI(requestUrl)
        when (parsed.scheme?.lowercase()) {
            "http", "https" -> requestUrl
            "file" ->
                if (!baseUrl.isNullOrBlank() && isJottyMediaPath(parsed.rawPath)) {
                    val pathAndQuery = parsed.rawPath + (parsed.rawQuery?.let { "?$it" } ?: "")
                    resolveNoteImageUrl(pathAndQuery, baseUrl)
                } else {
                    null
                }
            else -> null
        }
    } catch (_: Exception) {
        null
    }

/**
 * Rewrites Jotty media URLs to the configured instance origin while preserving path/query.
 * Notes authored in the web UI may reference a LAN IP or hostname that differs from the app instance URL.
 */
internal fun rewriteJottyMediaHostToInstance(
    url: String,
    baseUrl: String?,
): String {
    if (baseUrl.isNullOrBlank()) return url
    return try {
        val parsed = URI(url)
        if (!isJottyMediaPath(parsed.path)) return url
        val base = URI(ApiClient.normalizeBaseUrl(baseUrl))
        URI(
            base.scheme,
            base.userInfo,
            base.host,
            base.port,
            parsed.path,
            parsed.query,
            parsed.fragment,
        ).toString()
    } catch (_: Exception) {
        url
    }
}

private fun isAbsoluteHttpUrl(url: String): Boolean =
    url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

private fun unwrapMarkdownUrlSrc(src: String): String {
    val withoutTitle = src.trim().substringBefore(' ').trim()
    if (withoutTitle.startsWith("<") && withoutTitle.endsWith(">")) {
        return withoutTitle.substring(1, withoutTitle.length - 1).trim()
    }
    return withoutTitle
}

private val markdownImageRegex = Regex("""!\[([^\]]*)\]\(([^)]+)\)""")

private val htmlImgSrcRegex =
    Regex(
        """(<img\b[^>]*\bsrc\s*=\s*)(['"])(.*?)\2""",
        RegexOption.IGNORE_CASE,
    )

internal fun resolveNoteImageUrlsInHtml(
    html: String,
    baseUrl: String?,
): String {
    if (baseUrl.isNullOrBlank() || !html.contains("<img", ignoreCase = true)) return html
    return htmlImgSrcRegex.replace(html) { match ->
        val prefix = match.groupValues[1]
        val quote = match.groupValues[2]
        val resolved = resolveNoteImageUrl(match.groupValues[3], baseUrl)
        "$prefix$quote$resolved$quote"
    }
}

internal fun resolveNoteImageUrlsInMarkdown(
    markdown: String,
    baseUrl: String?,
): String {
    if (baseUrl.isNullOrBlank() || !markdown.contains("](")) return markdown
    return markdownImageRegex.replace(markdown) { match ->
        val alt = match.groupValues[1]
        val resolved = resolveNoteImageUrl(match.groupValues[2], baseUrl)
        "![$alt]($resolved)"
    }
}

/** True when [content] references Jotty-hosted media (e.g. `/api/attachment/...`). */
internal fun noteContainsJottyMediaUrls(content: String): Boolean {
    if (content.isBlank()) return false
    return content.contains("/api/attachment/", ignoreCase = true) ||
        content.contains("/api/image/", ignoreCase = true) ||
        content.contains("/api/file/", ignoreCase = true) ||
        content.contains("/api/video/", ignoreCase = true)
}

/** Prepares note body markdown/HTML for [NoteView] / Markwon rendering. */
internal fun prepareNoteContentForDisplay(
    content: String,
    jottyServerUrl: String?,
): String {
    val stripped = stripInvisibleUnicode(content)
    val withFonts = convertHtmlFontFamilySpans(stripped)
    val withColors = convertHtmlColorSpans(withFonts)
    val withResolvedHtmlSrc = resolveNoteImageUrlsInHtml(withColors, jottyServerUrl)
    val withImages = convertHtmlImagesToMarkdown(withResolvedHtmlSrc)
    // HTML tables must become GFM before structural HTML→markdown: the paragraph regex
    // stops at the first </p> and breaks layout when cells (or a wrapper <p>) contain tables.
    val withTables = convertHtmlTablesToGfm(withImages)
    val withCode = convertHtmlCodeToMarkdown(withTables)
    val withLists = convertHtmlListsToMarkdown(convertHtmlBlockquotesToMarkdown(withCode))
    val withStructure = releaseAngleBrackets(convertHtmlStructuralElementsToMarkdown(withLists))
    val separated = separateMarkdownHeadingsFromTables(withStructure)
    val withBreaks = preserveExtraBlankLinesForDisplay(separated)
    return resolveNoteImageUrlsInMarkdown(withBreaks, jottyServerUrl)
}
