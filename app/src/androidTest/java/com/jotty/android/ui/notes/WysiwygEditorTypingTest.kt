package com.jotty.android.ui.notes

import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.jotty.android.util.prepareWysiwygHtmlForMarkdown
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Opens, types in and saves notes in the real WebView editor, with input sent the way a keyboard
 * app does. Run it on an emulator: the behaviour depends on the device's WebView.
 */
class WysiwygEditorTypingTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()
    private var note by mutableStateOf("" to "start")
    private var webView: WebView? = null
    private var bridge: WysiwygEditorBridge? = null

    private fun js(script: String): String {
        val latch = CountDownLatch(1)
        var out = ""
        rule.runOnUiThread { webView!!.evaluateJavascript(script) {
                out = it
                latch.countDown()
            } }
        check(latch.await(10, TimeUnit.SECONDS)) { "js timeout" }
        return out
    }

    private var ic: InputConnection? = null

    private fun commit(
        text: String,
        compose: Boolean,
    ) {
        for (attempt in 0 until 100) {
            if (ic != null) break
            rule.runOnUiThread {
                webView!!.requestFocus()
                ic = webView!!.onCreateInputConnection(EditorInfo())
            }
            if (ic == null) Thread.sleep(30)
        }
        val latch = CountDownLatch(1)
        val c = checkNotNull(ic) { "no input connection" }
        val block = Runnable {
            if (text == "\n") {
                c.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                c.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
            } else {
                if (compose) for (n in 1..text.length) c.setComposingText(text.take(n), 1)
                c.commitText(text, 1)
            }
            latch.countDown()
        }
        c.handler?.post(block) ?: rule.runOnUiThread { block.run() }
        check(latch.await(10, TimeUnit.SECONDS)) { "ime timeout" }
        Thread.sleep(80)
    }

    private fun open(
        name: String,
        content: String,
    ) {
        ic = null
        rule.runOnUiThread { note = content to name }
        rule.waitForIdle()
        val end = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < end) {
            if (js("document.readyState + (typeof getContent) + (window.__seen ? 1 : 0)") == "\"completefunction0\"") break
            Thread.sleep(50)
        }
        js("window.__seen = 1; 1")
        Thread.sleep(150)
    }

    private fun save(): String {
        val latch = CountDownLatch(1)
        var out = ""
        rule.runOnUiThread { flushWysiwygContentForSave(webView, bridge, UNEDITED) {
                out = it
                latch.countDown()
            } }
        check(latch.await(10, TimeUnit.SECONDS)) { "save timeout" }
        return out
    }

    private fun showEditor() {
        rule.setContent {
            WysiwygNoteEditor(
                title = "",
                onTitleChange = {},
                content = note.first,
                onContentChange = {},
                contentReloadKey = note.second,
                onEditorWebView = { webView = it },
                onEditorBridge = { bridge = it },
            )
        }
    }

    @Test
    fun typedMarkdownIsRenderedAndSaved() {
        showEditor()

        fun assertTyped(
            expected: String,
            vararg parts: String,
        ) {
            open("type $expected", "")
            js("focusElement(editor.firstElementChild, true);1")
            parts.forEach { commit(it, compose = it.isNotBlank()) }
            assertEquals(expected, prepareWysiwygHtmlForMarkdown(save()))
        }
        assertTyped("# Title\n\nbody", "#", " ", "Title", "\n", "body")
        assertTyped("- one\n- two\n\nafter", "-", " ", "one", "\n", "two", "\n", "\n", "after")
        assertTyped("- [ ] milk\n- [ ] bread\n\nafter", "-", " ", "[", " ", "]", " ", "milk", "\n", "bread", "\n", "\n", "after")
        assertTyped("> said\n\nafter", ">", " ", "said", "\n", "\n", "after")
        assertTyped("a **bold** and *it* `x<y` end", "a", " ", "**bold**", " ", "and", " ", "*it*", " ", "`x<y`", " ", "end")
    }

    @Test
    fun codeButtonFormatsSelectionAndTypedText() {
        showEditor()

        fun assertSaved(expected: String) = assertEquals(expected, prepareWysiwygHtmlForMarkdown(save()))

        fun assertLit(expected: Boolean) = assertEquals("$expected", js("isInCode()"))

        open("selection", "one two three\n\n## Head line")
        js("editor.focus();var n=editor.firstChild;getSelection().setBaseAndExtent(n,4,n,7);insertCode();1")
        assertLit(true)
        assertSaved("one `two` three\n\n## Head line")
        js("insertCode();1")
        assertLit(false)
        assertSaved("one two three\n\n## Head line")
        js("var h=editor.querySelector('h2').firstChild;getSelection().setBaseAndExtent(h,5,h,9);insertCode();1")
        assertSaved("one two three\n\n## Head `line`")

        open("caret", "")
        js("focusElement(editor.firstElementChild, true);1")
        commit("a", compose = true)
        commit(" ", compose = false)
        js("insertCode();1")
        assertLit(true)
        commit("x<y", compose = true)
        js("insertCode();1")
        assertLit(false)
        commit(" ", compose = false)
        commit("end", compose = true)
        assertSaved("a `x<y` end")
    }

    @Test
    fun editChangesOnlyTheTypedText() {
        showEditor()
        val markdown =
            "# Title\n\nIntro **b** & `<div>`\n\n- a\n  - b\n- [x] done\n\n> quote\n\n| A | B |\n| :--- | ---: |\n| 1 | 2 |\n\n" +
                "```\n# code\n- x\n```\n\n<u>under</u> last"
        open("note", markdown)
        assertEquals(UNEDITED, save())
        js("editor.focus();getSelection().collapse(editor.querySelector('h1').firstChild, 5);1")
        commit("X", compose = false)
        assertEquals(markdown.replace("# Title", "# TitleX"), prepareWysiwygHtmlForMarkdown(save()))
    }

    private companion object {
        const val UNEDITED = "<<unedited>>"
    }
}
