package com.jotty.android.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PersistentLogStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun logDir() = File(temp.root, "logs")

    @Test
    fun linesSurviveANewStoreOnTheSameDirectory() {
        PersistentLogStore(logDir()).apply {
            append("first session")
            append("crash trace\n\tat Foo.bar")
        }

        val reopened = PersistentLogStore(logDir())
        reopened.append("second session")

        assertEquals("first session\ncrash trace\n\tat Foo.bar\nsecond session", reopened.readAll())
    }

    @Test
    fun rotatesAndKeepsOnlyOnePreviousFile() {
        // Each line is 10 bytes with its newline; three fit in a 30-byte file.
        val store = PersistentLogStore(logDir(), maxBytes = 30)
        (1..10).forEach { store.append("line %04d".format(it)) }

        val kept = store.readAll().lines()
        assertEquals((7..10).map { "line %04d".format(it) }, kept)
        assertTrue(File(logDir(), "jotty.log").length() <= 30)
        assertTrue(File(logDir(), "jotty.log.1").length() <= 30)
    }

    @Test
    fun aLineLongerThanTheLimitIsStillWritten() {
        val store = PersistentLogStore(logDir(), maxBytes = 10)
        val long = "x".repeat(50)
        store.append("short")
        store.append(long)

        assertEquals("short\n$long", store.readAll())
    }

    @Test
    fun clearDeletesBothFilesAndAllowsNewLines() {
        val store = PersistentLogStore(logDir(), maxBytes = 30)
        (1..5).forEach { store.append("line %04d".format(it)) }

        store.clear()
        assertEquals("", store.readAll())
        assertFalse(File(logDir(), "jotty.log").exists())
        assertFalse(File(logDir(), "jotty.log.1").exists())

        store.append("after clear")
        assertEquals("after clear", store.readAll())
    }

    @Test
    fun readAllIsEmptyWhenNothingWasLogged() {
        assertEquals("", PersistentLogStore(logDir()).readAll())
    }
}
