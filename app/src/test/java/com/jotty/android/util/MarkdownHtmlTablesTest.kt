package com.jotty.android.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownHtmlTablesTest {
    @Test
    fun `convertHtmlFontFamilySpans unwraps jotty web font span`() {
        val html =
            """<span style="font-family: 'Andale Mono', monospace">**My secretest secrets**</span>"""
        val result = convertHtmlFontFamilySpans(html)
        assertEquals("**My secretest secrets**", result)
    }

    @Test
    fun `convertHtmlFontFamilySpans removes invisible chars before span when combined with strip`() {
        val html =
            """\uFEFF<span style="font-family: 'Andale Mono', monospace">text</span>"""
                .replace("\\uFEFF", "\uFEFF")
        val result = convertHtmlFontFamilySpans(stripInvisibleUnicode(html))
        assertEquals("text", result)
    }

    @Test
    fun `convertHtmlColorSpans converts span with hex color`() {
        val html = """Start <span style="color: #22aa55;">green text</span> end"""
        val result = convertHtmlColorSpans(html)
        assertEquals("""Start <font color="#22aa55">green text</font> end""", result)
    }

    @Test
    fun `convertHtmlColorSpans converts span with rgb color`() {
        val html = """<span style="font-weight:700; color: rgb(34, 170, 85);">text</span>"""
        val result = convertHtmlColorSpans(html)
        assertEquals("""<font color="#22aa55">text</font>""", result)
    }

    @Test
    fun `convertHtmlColorSpans leaves spans without color unchanged`() {
        val html = """before <span style="font-weight:700">text</span> after"""
        val result = convertHtmlColorSpans(html)
        assertEquals(html, result)
    }

    @Test
    fun `convertHtmlImagesToMarkdown leaves markdown without images unchanged`() {
        val md = "Hello ![world](https://example.com/x.png)"
        assertEquals(md, convertHtmlImagesToMarkdown(md))
    }

    @Test
    fun `convertHtmlImagesToMarkdown converts html image to markdown`() {
        val html = """Before <img src="/api/image/123" alt="Sample image" /> after"""
        val result = convertHtmlImagesToMarkdown(html)
        assertEquals("Before ![Sample image](/api/image/123) after", result)
    }

    @Test
    fun `convertHtmlImagesToMarkdown keeps tag when src is missing`() {
        val html = """Text <img alt="No src" /> tail"""
        val result = convertHtmlImagesToMarkdown(html)
        assertEquals(html, result)
    }

    @Test
    fun `convertHtmlImagesToMarkdown converts figure with image`() {
        val html =
            """
            Intro
            <figure class="image">
              <img src="https://example.com/figure.png" alt="Figure image">
              <figcaption>Caption</figcaption>
            </figure>
            Outro
            """.trimIndent()
        val result = convertHtmlImagesToMarkdown(html)
        assertTrue(result.contains("![Figure image](https://example.com/figure.png)"))
        assertFalse(result.contains("<figure"))
    }

    @Test
    fun `convertHtmlImagesToMarkdown converts picture with source and image`() {
        val html =
            """
            <picture>
              <source srcset="https://example.com/image.webp" type="image/webp" />
              <img src='https://example.com/image.jpg' alt='Picture image'>
            </picture>
            """.trimIndent()
        val result = convertHtmlImagesToMarkdown(html)
        assertEquals("![Picture image](https://example.com/image.jpg)", result)
    }

    @Test
    fun `convertHtmlImagesToMarkdown supports unquoted src attribute`() {
        val html = """<img src=/api/image/456 alt="Inline image">"""
        val result = convertHtmlImagesToMarkdown(html)
        assertEquals("![Inline image](/api/image/456)", result)
    }

    @Test
    fun `convertHtmlTablesToGfm leaves markdown without tables unchanged`() {
        val md =
            """
            | A | B |
            | - | - |
            | 1 | 2 |
            """.trimIndent()
        assertEquals(md, convertHtmlTablesToGfm(md))
    }

    @Test
    fun `convertHtmlTablesToGfm converts jotty-style html table`() {
        val html =
            """
            ## Cheating shit players
            <table>
              <tbody>
                <tr>
                  <th><p>Date</p></th>
                  <th><p>Name</p></th>
                  <th><p>Description</p></th>
                </tr>
                <tr>
                  <td><p>2026-03-13</p></td>
                  <td><p><a href="https://example.com">Player</a></p></td>
                  <td><p>Inferno, superobvious</p></td>
                </tr>
              </tbody>
            </table>
            """.trimIndent()
        val result = convertHtmlTablesToGfm(html)
        assertTrue(result.contains("| Date | Name | Description |"))
        assertTrue(result.contains("| --- | --- | --- |"))
        assertTrue(result.contains("| 2026-03-13 | [Player](https://example.com) | Inferno, superobvious |"))
        assertFalse(result.contains("<table"))
    }

    @Test
    fun `convertHtmlTablesToGfm handles nested paragraph in cell`() {
        val html =
            """
            <table><tr><td><p>Cell with <strong>bold</strong></p></td></tr></table>
            """.trimIndent()
        val result = convertHtmlTablesToGfm(html)
        assertTrue(result.contains("**bold**"))
        assertFalse(result.contains("<table"))
    }

    @Test
    fun `separateMarkdownHeadingsFromTables splits merged heading and table row`() {
        val broken = "# test| Navn | asd | Kommentar |\n| --- | --- | --- |"
        val fixed = separateMarkdownHeadingsFromTables(broken)
        assertTrue(fixed.startsWith("# test\n\n| Navn"))
    }

    @Test
    fun `convertHtmlStructuralElementsToMarkdown converts heading and table wrapper`() {
        val html = "<h1>test</h1><table><tr><th>Navn</th><th>asd</th></tr><tr><td>a</td><td>b</td></tr></table>"
        val md = convertHtmlStructuralElementsToMarkdown(html)
        assertTrue(md.contains("# test"))
        assertTrue(md.contains("<table"))
    }

    @Test
    fun `convertHtmlStructuralElementsToMarkdown keeps newline after bare text before div`() {
        // Android WebView contenteditable: Enter after plain text wraps the new line in <div>.
        val html = "Hov1 svensk<div>Viva La Bam</div><div>Boyka</div>"
        val md = convertHtmlStructuralElementsToMarkdown(html)
        assertFalse("must not glue lines", md.contains("svenskViva"))
        assertTrue(md.contains("Hov1 svensk"))
        assertTrue(md.contains("Viva La Bam"))
        assertTrue(md.contains("Boyka"))
        assertTrue(md.indexOf("Hov1 svensk") < md.indexOf("Viva La Bam"))
        assertTrue(md.indexOf("Viva La Bam") < md.indexOf("Boyka"))
        assertTrue(md.contains("svensk\n"))
    }

    @Test
    fun `convertHtmlStructuralElementsToMarkdown keeps blank line from empty div`() {
        val html = "Hov1 svensk<div><br></div><div>Viva La Bam</div>"
        val md = convertHtmlStructuralElementsToMarkdown(html)
        assertFalse(md.contains("svenskViva"))
        assertTrue(md.contains("Hov1 svensk\n\nViva La Bam") || md.contains("Hov1 svensk\nViva La Bam"))
    }

    @Test
    fun `convertHtmlStructuralElementsToMarkdown preserves multiple empty div blank lines`() {
        val oneBlank = "A<div><br></div><div>B</div>"
        val fiveBlanks =
            "A" +
                "<div><br></div>".repeat(5) +
                "<div>B</div>"
        val one = convertHtmlStructuralElementsToMarkdown(oneBlank)
        val five = convertHtmlStructuralElementsToMarkdown(fiveBlanks)
        val newlinesOne = one.substringAfter("A").substringBefore("B").count { it == '\n' }
        val newlinesFive = five.substringAfter("A").substringBefore("B").count { it == '\n' }
        assertTrue(
            "expected more newlines for 5 blank divs than 1, got $newlinesFive vs $newlinesOne",
            newlinesFive > newlinesOne,
        )
        assertTrue(newlinesFive >= 5)
    }

    @Test
    fun `preserveExtraBlankLinesForDisplay pads extra blank lines with nbsp paragraphs`() {
        val md = "A\n\n\n\n\nB"
        val displayed = preserveExtraBlankLinesForDisplay(md)
        assertEquals("A\n\n&nbsp;\n\n&nbsp;\n\n&nbsp;\n\nB", displayed)
    }

    @Test
    fun `preserveExtraBlankLinesForDisplay keeps single blank lines unchanged`() {
        val md = "# Title\n\n*intro*\n\n## Section\n- **a**\n- b\n"
        assertEquals(md, preserveExtraBlankLinesForDisplay(md))
    }

    @Test
    fun `preserveExtraBlankLinesForDisplay leaves fenced code blocks untouched`() {
        val md = "```\nline 1\n\n\n\nline 2\n```\n\n~~~kotlin\na\n\n\nb\n~~~"
        assertEquals(md, preserveExtraBlankLinesForDisplay(md))
        val padded = preserveExtraBlankLinesForDisplay("```\na\n\n\nb\n```\n\n\nafter")
        assertEquals("```\na\n\n\nb\n```\n\n&nbsp;\n\nafter", padded)
    }

    @Test
    fun `preserveExtraBlankLinesForDisplay does not pad leading or trailing blank lines`() {
        val md = "\n\n\nA\n\n\n"
        assertEquals(md, preserveExtraBlankLinesForDisplay(md))
    }

    @Test
    fun `prepareNoteContentForDisplay keeps blank lines after headings as block separators`() {
        // GitHub #116: a `<br>`-only line after a heading opened an HTML block that swallowed
        // the rest of the note, so markdown showed as raw text.
        val md = "# Title\n\n*intro*\n\n## Section\n- **a**\n- b"
        val displayed = prepareNoteContentForDisplay(md, null)
        assertEquals(md, displayed)
        assertFalse(displayed.contains("<br>"))
    }

    @Test
    fun `prepareNoteContentForDisplay does not inject br into code blocks`() {
        val md = "```\nPS> ipconfig\n\nWindows IP Configuration\n\nEthernet adapter\n```"
        assertEquals(md, prepareNoteContentForDisplay(md, null))
    }

    @Test
    fun `prepareNoteContentForDisplay preserves multiple blank lines from empty divs`() {
        val oneBlank = "A<div><br></div><div>B</div>"
        val fiveBlanks =
            "A" +
                "<div><br></div>".repeat(5) +
                "<div>B</div>"
        val one = prepareNoteContentForDisplay(oneBlank, null)
        val five = prepareNoteContentForDisplay(fiveBlanks, null)
        val padOne = Regex("&nbsp;").findAll(one).count()
        val padFive = Regex("&nbsp;").findAll(five).count()
        assertEquals(0, padOne)
        assertEquals(4, padFive)
        assertFalse(five.contains("<br>"))
    }

    @Test
    fun `prepareNoteContentForDisplay preserves newlines from webview divs`() {
        val html = "Hov1 svensk<div>Viva La Bam</div><div>Boyka</div>"
        val displayed = prepareNoteContentForDisplay(html, null)
        assertFalse(displayed.contains("svenskViva"))
        assertTrue(displayed.contains("Hov1 svensk"))
        assertTrue(displayed.contains("Viva La Bam"))
        assertTrue(displayed.contains("Boyka"))
    }

    @Test
    fun `prepareWysiwygHtmlForMarkdown preserves newlines from webview divs`() {
        val html = "Hov1 svensk<div>Viva La Bam</div><div>Boyka</div>"
        val md = prepareWysiwygHtmlForMarkdown(html)
        assertFalse(md.contains("svenskViva"))
        assertTrue(md.lines().any { it.contains("Hov1 svensk") })
        assertTrue(md.lines().any { it.contains("Viva La Bam") })
    }

    @Test
    fun `prepareNoteContentForDisplay converts table wrapped in paragraph`() {
        val html =
            """
            <p>
            <table>
              <tbody>
                <tr>
                  <th><p>Hvem</p></th>
                  <th><p>Beløp</p></th>
                </tr>
                <tr>
                  <td><p>Nuqq</p></td>
                  <td><p>1000kr</p></td>
                </tr>
              </tbody>
            </table>
            </p>
            """.trimIndent()
        val displayed = prepareNoteContentForDisplay(html, null)
        assertFalse("raw th should not reach Markwon", displayed.contains("<th"))
        assertTrue(displayed.contains("| Hvem | Beløp |"))
        assertTrue(displayed.contains("| Nuqq | 1000kr |"))
    }

    @Test
    fun `prepareNoteContentForDisplay converts jotty colgroup table with th header row`() {
        val html =
            """
            <table style="width: 100%;">
              <colgroup>
                <col style="width: 25%;">
                <col style="width: 25%;">
                <col style="width: 50%;">
              </colgroup>
              <tbody>
                <tr>
                  <th colspan="1" rowspan="1"><p>Hvem</p></th>
                  <th colspan="1" rowspan="1"><p>Beløp</p></th>
                  <th colspan="1" rowspan="1"><p>Kommentar</p></th>
                </tr>
                <tr>
                  <td colspan="1" rowspan="1"><p>Nuqq</p></td>
                  <td colspan="1" rowspan="1"><p>1000kr</p></td>
                  <td colspan="1" rowspan="1"><p>2026-05-15 - Vipps</p></td>
                </tr>
              </tbody>
            </table>
            """.trimIndent()
        val displayed = prepareNoteContentForDisplay(html, null)
        assertFalse(displayed.contains("<th"))
        assertTrue(displayed.contains("| Hvem | Beløp | Kommentar |"))
        assertTrue(displayed.contains("| Nuqq | 1000kr | 2026-05-15 - Vipps |"))
    }

    @Test
    fun `prepareNoteContentForDisplay renders html heading before gfm table`() {
        val html = "<p># test</p><table><tr><th>Navn</th><th>asd</th></tr><tr><td>sada</td><td>123</td></tr></table>"
        val displayed = prepareNoteContentForDisplay(html, null)
        assertTrue(displayed.contains("# test"))
        assertTrue(displayed.contains("| Navn |"))
        assertTrue(displayed.contains("| --- |"))
        assertFalse(displayed.contains("# test|"))
    }

    @Test
    fun `convertGfmTablesToHtml converts pipe table`() {
        val md =
            """
            | Navn | asd |
            | --- | --- |
            | sada | 123 |
            """.trimIndent()
        val html = convertGfmTablesToHtml(md)
        assertTrue(html.contains("<table"))
        assertTrue(html.contains("<th>Navn</th>"))
        assertTrue(html.contains("<td>sada</td>"))
    }

    @Test
    fun `prepareWysiwygHtmlForMarkdown passes through plain markdown`() {
        val md = "# Hello\n\nSome **bold** text."
        assertEquals(md, prepareWysiwygHtmlForMarkdown(md))
    }

    @Test
    fun `prepareWysiwygHtmlForMarkdown converts wysiwyg html to markdown`() {
        val html = "<h2>Title</h2><p>Hello <strong>world</strong></p><ul><li>One</li><li>Two</li></ul>"
        val md = prepareWysiwygHtmlForMarkdown(html)
        assertTrue(md.contains("## Title"))
        assertTrue(md.contains("**world**"))
        assertTrue(md.contains("- One"))
        assertTrue(md.contains("- Two"))
    }

    @Test
    fun `prepareWysiwygHtmlForMarkdown converts html table to gfm`() {
        val html =
            """
            <table>
              <tbody>
                <tr><th>A</th><th>B</th></tr>
                <tr><td>1</td><td>2</td></tr>
              </tbody>
            </table>
            """.trimIndent()
        val md = prepareWysiwygHtmlForMarkdown(html)
        assertTrue(md.contains("| A | B |"))
        assertTrue(md.contains("| 1 | 2 |"))
    }

    @Test
    fun `prepareWysiwygHtmlForMarkdown keeps image inside block elements`() {
        val img = """<img src="/api/attachment/x.png" alt="x">"""
        val expected = "![x](/api/attachment/x.png)"
        assertEquals(expected, prepareWysiwygHtmlForMarkdown("<p>$img</p>"))
        assertEquals(expected, prepareWysiwygHtmlForMarkdown("<div>$img</div>"))
        assertEquals("- $expected", prepareWysiwygHtmlForMarkdown("<ul><li>$img</li></ul>"))
        assertEquals("Text\n$expected", prepareWysiwygHtmlForMarkdown("Text<div>$img<br></div>"))
        assertTrue(prepareWysiwygHtmlForMarkdown("<h2>Title $img</h2>").contains(expected))
        val table = prepareWysiwygHtmlForMarkdown("<table><tr><th>A</th></tr><tr><td>$img</td></tr></table>")
        assertTrue(table.contains("| $expected |"))
    }

    @Test
    fun `prepareWysiwygHtmlForMarkdown keeps quotes`() {
        assertEquals(
            "Before\n\n> quote **b**\n\nAfter",
            prepareWysiwygHtmlForMarkdown("<p>Before</p><blockquote>quote <b>b</b></blockquote><p>After</p>")
                .replace(Regex("\n{3,}"), "\n\n"),
        )
        assertEquals("> one\n> two", prepareWysiwygHtmlForMarkdown("<blockquote>one<br>two</blockquote>"))
        assertEquals(
            "> one\n> two",
            prepareWysiwygHtmlForMarkdown("<blockquote>one</blockquote><blockquote>two</blockquote>"),
        )
        assertEquals("> a < b", prepareWysiwygHtmlForMarkdown("<blockquote>a &lt; b</blockquote>"))
    }

    @Test
    fun `prepareWysiwygHtmlForMarkdown keeps items of list nested in paragraph`() {
        assertEquals("- one\n- two", prepareWysiwygHtmlForMarkdown("<p><ul><li>one</li><li>two</li></ul></p>"))
        assertEquals(
            "- one\n- two\n\n\nafter",
            prepareWysiwygHtmlForMarkdown("<p><ul><li>one</li><li>two</li></ul><p>after</p></p>"),
        )
        assertTrue(prepareWysiwygHtmlForMarkdown("<p>text<ul><li>one</li><li>two</li></ul></p>").endsWith("\n- one\n- two"))
        assertEquals("1. one\n2. two", prepareWysiwygHtmlForMarkdown("<p><ol><li>one</li><li>two</li></ol></p>"))
    }

    @Test
    fun `prepareWysiwygHtmlForMarkdown keeps attachment links`() {
        val link = """<a href="/api/attachment/f.pdf">f.pdf</a>&nbsp;"""
        val expected = "[f.pdf](/api/attachment/f.pdf)"
        assertEquals(expected, prepareWysiwygHtmlForMarkdown("<p>$link</p>"))
        assertEquals("Before $expected", prepareWysiwygHtmlForMarkdown("Before $link"))
    }

    @Test
    fun `prepareWysiwygHtmlForMarkdown keeps linked image`() {
        val html = """<p><a href="https://example.com"><img src="/api/attachment/x.png" alt="x"></a></p>"""
        assertEquals("[![x](/api/attachment/x.png)](https://example.com)", prepareWysiwygHtmlForMarkdown(html))
    }

    @Test
    fun `prepareNoteContentForWysiwyg renders markdown images and links`() {
        val html = prepareNoteContentForWysiwyg("See ![x](/api/attachment/x.png) and [f.pdf](/api/attachment/f.pdf)")
        assertTrue(html.contains("""<img src="/api/attachment/x.png" alt="x">"""))
        assertTrue(html.contains("""<a href="/api/attachment/f.pdf">f.pdf</a>"""))
    }

    @Test
    fun `prepareNoteContentForWysiwyg leaves urls alone and escapes attributes`() {
        val html = prepareNoteContentForWysiwyg("""*a* ![say "hi"](/img/a*b*c.png?x=1&y=2) [**bold**](/f/a*b*c)""")
        assertTrue(html.contains("<em>a</em>"))
        assertTrue(html.contains("""<img src="/img/a*b*c.png?x=1&amp;y=2" alt="say &quot;hi&quot;">"""))
        assertTrue(html.contains("""<a href="/f/a*b*c"><strong>bold</strong></a>"""))
    }

    @Test
    fun `image and link survive visual to markdown round trips`() {
        val markdown = "Intro\n![x](/api/attachment/x.png)\n[f.pdf](/api/attachment/f.pdf)\n[![y](/y.png)](https://example.com)"
        val once = prepareWysiwygHtmlForMarkdown(prepareNoteContentForWysiwyg(markdown))
        assertEquals(markdown, once)
        assertEquals(markdown, prepareWysiwygHtmlForMarkdown(prepareNoteContentForWysiwyg(once)))
    }

    @Test
    fun `prepareNoteContentForWysiwyg preserves jotty web html table`() {
        val html =
            """
            <table>
              <tbody>
                <tr><th><p>Name</p></th><th><p>Value</p></th></tr>
                <tr><td><p>Alpha</p></td><td><p>1</p></td></tr>
              </tbody>
            </table>
            """.trimIndent()
        val prepared = prepareNoteContentForWysiwyg(html)
        assertTrue(prepared.contains("<table"))
        assertTrue(prepared.contains("Alpha"))
        assertFalse(prepared.isBlank())
    }

    @Test
    fun `prepareNoteContentForWysiwyg converts pipe table note like wysiwyg test`() {
        val md =
            """
            # test

            | Navn | asd | Kommentar |
            | --- | --- | --- |
            | sada | 123 | asdasd |
            | test | 321 | |
            | test | 123 | 2026-05-27 |
            | test | -123 | 2026-06-03 |
            """.trimIndent()
        val html = prepareNoteContentForWysiwyg(md)
        assertFalse(html.isBlank())
        assertTrue(html.contains("<h1>test</h1>"))
        assertTrue(html.contains("<table"))
        assertTrue(html.contains("Navn"))
        assertTrue(html.contains("asdasd"))
    }

    @Test
    fun `prepareNoteContentForWysiwyg converts markdown table to html`() {
        val md =
            """
            # test
            | Navn | asd |
            | --- | --- |
            | sada | 123 |
            """.trimIndent()
        val html = prepareNoteContentForWysiwyg(md)
        assertTrue(html.contains("<h1>test</h1>"))
        assertTrue(html.contains("<table"))
    }

    @Test
    fun `contentHasTable detects html and gfm tables`() {
        assertTrue(contentHasTable("<table><tr><td>a</td></tr></table>"))
        assertTrue(contentHasTable("| a | b |\n| --- | --- |\n| 1 | 2 |"))
        assertFalse(contentHasTable("# hello\n\nplain text"))
    }
}
