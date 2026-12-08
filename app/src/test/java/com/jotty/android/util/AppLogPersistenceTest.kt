package com.jotty.android.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppLogPersistenceTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun loggedLinesAndStackTracesReachTheFile() {
        AppLog.i("test", "logged before the file existed")
        AppLog.enablePersistence(temp.root)
        AppLog.e("crash", "Uncaught on main", IllegalStateException("boom"))

        val snapshot = AppLog.snapshot()
        val onDisk = PersistentLogStore(temp.root).readAll()

        assertTrue(snapshot.contains("logged before the file existed"))
        assertTrue(onDisk.contains("E/Jotty/crash: Uncaught on main"))
        assertTrue(onDisk.contains("IllegalStateException: boom"))
        assertTrue(onDisk.contains("logged before the file existed"))
    }

    @Test
    fun clearEmptiesTheFile() {
        AppLog.enablePersistence(temp.root)
        AppLog.i("test", "to be removed")
        AppLog.clear()

        assertFalse(AppLog.snapshot().contains("to be removed"))
        assertTrue(PersistentLogStore(temp.root).readAll().isEmpty())
    }
}
