package com.jotty.android.util

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Append-only log file with one rotation: when [CURRENT] would grow past [maxBytes] it becomes
 * [PREVIOUS] (replacing the older one), so at most about `2 * maxBytes` stay on disk.
 *
 * Lines are written straight to the file (no buffering) so they survive a process kill. I/O
 * failures are swallowed: logging must never crash the app, and it cannot log its own failure.
 */
class PersistentLogStore(
    private val dir: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
) {
    private val current = File(dir, CURRENT)
    private val previous = File(dir, PREVIOUS)
    private var out: FileOutputStream? = null
    private var size = 0L

    @Synchronized
    fun append(line: String) {
        try {
            val bytes = (line + "\n").toByteArray(Charsets.UTF_8)
            var stream = open()
            if (size > 0 && size + bytes.size > maxBytes) {
                rotate()
                stream = open()
            }
            stream.write(bytes)
            size += bytes.size
        } catch (_: IOException) {
            close()
        } catch (_: SecurityException) {
            close()
        }
    }

    /** Previous file followed by the current one, oldest line first. */
    @Synchronized
    fun readAll(): String =
        try {
            listOf(previous, current)
                .filter { it.isFile }
                .joinToString(separator = "") { it.readText(Charsets.UTF_8) }
                .trimEnd('\n')
        } catch (_: IOException) {
            ""
        } catch (_: SecurityException) {
            ""
        }

    @Synchronized
    fun clear() {
        close()
        current.delete()
        previous.delete()
    }

    private fun open(): FileOutputStream =
        out ?: run {
            dir.mkdirs()
            size = current.length()
            FileOutputStream(current, true).also { out = it }
        }

    private fun rotate() {
        close()
        previous.delete()
        if (!current.renameTo(previous)) current.delete()
    }

    private fun close() {
        try {
            out?.close()
        } catch (_: IOException) {
            // Nothing useful to do; the next append reopens the file.
        }
        out = null
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 512L * 1024
        private const val CURRENT = "jotty.log"
        private const val PREVIOUS = "jotty.log.1"
    }
}
