package com.jotty.android.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WysiwygMarkdownBlocksTest {
    private fun roundTrip(markdown: String): String = prepareWysiwygHtmlForMarkdown(prepareNoteContentForWysiwyg(markdown))

    @Test
    fun `markdown survives opening and saving in the visual editor`() {
        val notes =
            listOf(
                "- one\n- two",
                "Intro\n- one\n- two\nafter",
                "Intro\n\n- one\n- two\n\nafter\n\n\nmore",
                "- a\n  - b\n    - c\n  - d\n- e",
                "1. a\n   - b\n   - c\n2. d",
                "3. three\n4. four",
                "- a\n\n- b",
                "- a\n  second line\n- b",
                "- [ ] open\n- [x] done **b**\n  - [ ] nested",
                "> quote\n> more\n\nafter",
                "Intro\n\n> quote\n\n- list\n\n> quote",
                "> - a\n> - b\n>\n> text",
                "> outer\n> > nested",
                "> a < b",
                "Use `<div>` and `a*b*c` here",
                "- item with `<b>` and ~~old~~ [l](https://a.b/?x=1&y=2)",
                "# T\n\n| A | B | C | D |\n| :--- | :---: | ---: | --- |\n| 1 | `a \\| b` | 3 | 4 |\n\n## After\n\n\ntext",
                "# T\n\n<img src=\"/api/x.png\" alt=\"x\" width=\"320\">\n\ntext",
                "- a\n\n\n# T\n\n\n- b\n\n\n> q\n\n\n- c\n\n\n| A |\n| --- |\n| 1 |",
                "Press <kbd>Ctrl</kbd> for <abbr title=\"HyperText\">HT</abbr>",
                "<details>\n<summary>More</summary>\nhidden\n</details>",
                "# A\n\n## B\n\n\n### C",
                "# Title\n\nbody\n\n## Second `code`\n\n- a\n\n### Third\n\n> q",
                "```\n# comment\n- not a list\n  > nor a quote\n\n| a |\n```\n\nafter",
                "- a\n  ```\n  code\n  ```",
                "```html\n<div>\n  <p>x</p>\n</div>\n```\n- a",
                "- a\n\n  - loose nested",
                "one\n\n---\n\n* * *\n\ntwo",
                "2 * 3 * 4 and - dash",
                "Escaped &lt;b&gt; &amp; plain a & b < c",
                "One line & more",
                "**x** <u>under</u>",
                "# T <u>u</u>\n\ntext <span style=\"color: rgb(1, 2, 3)\">red **b**</span>\n- <mark>m</mark>",
                "| **A** | <u>B</u> |\n| --- | --- |\n| 1 | 2 |",
                "| A | B |\n| --- | --- |\n| 1 | 2 |\n\n- after table\n\ntext",
            )
        assertEquals(notes.joinToString("\n=====\n"), notes.joinToString("\n=====\n") { roundTrip(it) })
    }

    @Test
    fun `equivalent markdown settles after one save`() {
        val notes =
            listOf(
                "# A\n## B\ntext",
                "* a\n    * b\n+ c",
                "- a\n1. b",
                "> a\n\n> b",
                "> a\nlazy",
                "\t- tab",
                "- a\n\t- b",
            )
        for (note in notes) {
            val once = roundTrip(note)
            assertEquals(once, roundTrip(once))
        }
    }

    @Test
    fun `lists quotes code and tasks are rendered`() {
        assertEquals("<ul><li>a<ul><li>b</li></ul></li><li>c</li></ul>", prepareNoteContentForWysiwyg("- a\n  - b\n- c"))
        assertEquals("<blockquote>a<br>b</blockquote>", prepareNoteContentForWysiwyg("> a\n> b"))
        assertEquals("x <code>&lt;b&gt;</code>", prepareNoteContentForWysiwyg("x `<b>`"))
        assertEquals(
            "<ul><li><input type=\"checkbox\">&nbsp;a</li><li><input type=\"checkbox\" checked=\"\">&nbsp;b</li></ul>",
            prepareNoteContentForWysiwyg("- [ ] a\n- [x] b"),
        )
        assertFalse(prepareNoteContentForWysiwyg("```\n# x\n- y\n```").contains("<h1>"))
    }

    @Test
    fun `markdown typed in a note saved as html is rendered`() {
        assertEquals(
            "<h1>Claude</h1><br>Try <strong>this</strong><br><ul><li>a</li></ul>",
            prepareNoteContentForWysiwyg("<p>#&nbsp;Claude</p><p><br></p><p>Try **this**</p><p>- a</p>"),
        )
        assertEquals("<h1>Claude</h1>text", prepareNoteContentForWysiwyg("<div># Claude</div><div>text</div>"))
        // Alignment has no Markdown form: keep the HTML, but still show the heading.
        assertEquals(
            "<h1>Claude &amp; <b>co</b></h1><p style=\"text-align: center\">x</p>",
            prepareNoteContentForWysiwyg("<p>#&nbsp;Claude &amp; <b>co</b><br></p><p style=\"text-align: center\">x</p>"),
        )
    }

    @Test
    fun `html sections in an html note are kept`() {
        assertEquals(
            "<details><summary>More</summary>\n\nhidden <kbd>K</kbd>\n\n</details>",
            prepareWysiwygHtmlForMarkdown("<details><summary>More</summary><p>hidden <kbd>K</kbd></p></details>"),
        )
    }

    @Test
    fun `extra table cells keep their text`() {
        assertEquals("| A |\n| --- |\n| 1 \\| 2 |", roundTrip("| A |\n| --- |\n| 1 | 2 |"))
    }

    @Test
    fun `enter in the editor saves one blank line`() {
        assertEquals("a\n\nb", prepareWysiwygHtmlForMarkdown("<p>a</p><p>b</p>"))
        assertEquals("a\n\n\nb", prepareWysiwygHtmlForMarkdown("<p>a</p><p><br></p><p>b</p>"))
        assertEquals("# T\n\nb", prepareWysiwygHtmlForMarkdown("<h1>T</h1><p>b</p>"))
    }

    @Test
    fun `colours fonts and underline are kept and editor noise is dropped`() {
        assertEquals(
            "a <u>b</u> <span style=\"font-family: &quot;X Y&quot;\">c</span> d",
            prepareWysiwygHtmlForMarkdown(
                "<p>a <u>b</u> <span style=\"font-family: &quot;X Y&quot;\">c</span><span style=\"font-size: 16px;\"> d</span></p>",
            ),
        )
    }

    @Test
    fun `lists as other editors write them`() {
        assertEquals("- a\n  - b", prepareWysiwygHtmlForMarkdown("<ul><li>a</li><ul><li>b</li></ul></ul>"))
        val tipTap =
            """<ul data-type="taskList"><li data-checked="true"><label><input type="checkbox" checked="checked"><span></span></label>""" +
                """<div><p>done</p></div></li></ul>"""
        assertEquals("- [x] done", prepareWysiwygHtmlForMarkdown(tipTap))
    }

    @Test
    fun `note saved as html is shown and reopened`() {
        val html = "one<br><ul><li><input type=\"checkbox\" checked=\"\">&nbsp;a</li></ul><blockquote>q</blockquote>x <code>&lt;b&gt;</code>"
        assertEquals(html, prepareNoteContentForWysiwyg(html))
        val shown = prepareNoteContentForDisplay(html, null)
        assertTrue(shown, shown.contains("- [x] a\n\n> q\n\nx `<b>`"))
    }
}
