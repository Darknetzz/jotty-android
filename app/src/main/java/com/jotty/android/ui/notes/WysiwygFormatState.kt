package com.jotty.android.ui.notes

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.jotty.android.util.decodeJsonUnicodeEscapes

internal data class WysiwygFormatState(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strikeThrough: Boolean = false,
    val unorderedList: Boolean = false,
    val orderedList: Boolean = false,
    val heading: Boolean = false,
    val heading1: Boolean = false,
    val heading2: Boolean = false,
    val heading3: Boolean = false,
    val blockquote: Boolean = false,
    val code: Boolean = false,
    val link: Boolean = false,
    val inTable: Boolean = false,
    val tableRows: Int = 0,
    val tableCols: Int = 0,
)

private val wysiwygFormatStateGson = Gson()

/**
 * Reads the keys by name instead of through Gson reflection: R8 renames the fields of
 * [WysiwygFormatState] in minified builds, and reflection then matches no key (#131).
 */
internal fun parseWysiwygFormatStateJson(json: String): WysiwygFormatState {
    val obj =
        try {
            JsonParser.parseString(json) as? JsonObject
        } catch (_: Exception) {
            null
        } ?: return WysiwygFormatState()

    fun primitive(key: String): JsonPrimitive? = obj.get(key) as? JsonPrimitive

    fun bool(key: String): Boolean = primitive(key)?.takeIf { it.isBoolean }?.asBoolean ?: false

    fun int(key: String): Int = primitive(key)?.takeIf { it.isNumber }?.asInt ?: 0

    return WysiwygFormatState(
        bold = bool("bold"),
        italic = bool("italic"),
        underline = bool("underline"),
        strikeThrough = bool("strikeThrough"),
        unorderedList = bool("unorderedList"),
        orderedList = bool("orderedList"),
        heading = bool("heading"),
        heading1 = bool("heading1"),
        heading2 = bool("heading2"),
        heading3 = bool("heading3"),
        blockquote = bool("blockquote"),
        code = bool("code"),
        link = bool("link"),
        inTable = bool("inTable"),
        tableRows = int("tableRows"),
        tableCols = int("tableCols"),
    )
}

/** Unwraps a JSON string returned from [android.webkit.WebView.evaluateJavascript]. */
internal fun parseWebViewJsonResult(result: String?): String? {
    if (result.isNullOrBlank() || result == "null") return null
    val trimmed = result.trim()
    if (trimmed.length < 2 || trimmed.first() != '"') return trimmed
    return try {
        wysiwygFormatStateGson.fromJson(trimmed, String::class.java)
    } catch (_: Exception) {
        trimmed
            .removeSurrounding("\"")
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
            .replace("\\n", "\n")
            .let(::decodeJsonUnicodeEscapes)
    }
}
