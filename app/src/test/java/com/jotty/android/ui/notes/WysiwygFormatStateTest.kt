package com.jotty.android.ui.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WysiwygFormatStateTest {
    @Test
    fun parseWysiwygFormatStateJson_readsAllFlags() {
        val json =
            """
            {
              "bold": true,
              "italic": true,
              "underline": false,
              "strikeThrough": true,
              "unorderedList": false,
              "orderedList": true,
              "heading": true,
              "blockquote": false,
              "code": true,
              "link": false
            }
            """.trimIndent()

        val state = parseWysiwygFormatStateJson(json)

        assertTrue(state.bold)
        assertTrue(state.italic)
        assertFalse(state.underline)
        assertTrue(state.strikeThrough)
        assertFalse(state.unorderedList)
        assertTrue(state.orderedList)
        assertTrue(state.heading)
        assertFalse(state.blockquote)
        assertTrue(state.code)
        assertFalse(state.link)
    }

    @Test
    fun parseWysiwygFormatStateJson_readsHeadingLevels() {
        val json =
            """
            {
              "heading1": true,
              "heading2": false,
              "heading3": true,
              "heading": false
            }
            """.trimIndent()

        val state = parseWysiwygFormatStateJson(json)

        assertTrue(state.heading1)
        assertFalse(state.heading2)
        assertTrue(state.heading3)
        assertFalse(state.heading)
    }

    @Test
    fun parseWysiwygFormatStateJson_readsTableState() {
        val json =
            """
            {
              "inTable": true,
              "tableRows": 3,
              "tableCols": 4
            }
            """.trimIndent()

        val state = parseWysiwygFormatStateJson(json)

        assertTrue(state.inTable)
        assertEquals(3, state.tableRows)
        assertEquals(4, state.tableCols)
    }

    @Test
    fun parseWysiwygFormatStateJson_invalidJson_returnsDefaults() {
        val state = parseWysiwygFormatStateJson("not-json")
        assertEquals(WysiwygFormatState(), state)
    }

    @Test
    fun parseWysiwygFormatStateJson_missingOrWrongTypedKeys_fallBackToDefaults() {
        val json = """{"bold": true, "italic": "yes", "underline": null, "tableRows": "3", "tableCols": [1]}"""

        val state = parseWysiwygFormatStateJson(json)

        assertEquals(WysiwygFormatState(bold = true), state)
    }

    @Test
    fun parseWysiwygFormatStateJson_notAnObject_returnsDefaults() {
        assertEquals(WysiwygFormatState(), parseWysiwygFormatStateJson("[true]"))
        assertEquals(WysiwygFormatState(), parseWysiwygFormatStateJson(""))
    }

    @Test
    fun parseWebViewJsonResult_unwrapsQuotedJson() {
        val raw = "\"{\\\"bold\\\":true,\\\"italic\\\":false}\""
        assertEquals("{\"bold\":true,\"italic\":false}", parseWebViewJsonResult(raw))
    }

    @Test
    fun parseWebViewJsonResult_decodesUnicodeEscapedHtml() {
        val raw = "\"\\u003Ctable\\u003E\\u003Ctd\\u003E\""
        assertEquals("<table><td>", parseWebViewJsonResult(raw))
    }
}
