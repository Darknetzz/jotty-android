package com.jotty.android.util

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import com.jotty.android.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Tagged logging for filtering by feature (e.g. "notes", "encryption", "checklists").
 * All levels are captured for export via [DebugLogExporter]: in a small in-memory buffer and, once
 * [init] has run, in a rotating file ([PersistentLogStore]) that survives crashes and restarts.
 * [d] also mirrors to logcat in debug builds.
 */
object AppLog {
    private const val PREFIX = "Jotty"
    private const val MAX_BUFFER_LINES = 1000
    private const val LOG_DIR = "logs"
    private const val FLUSH_TIMEOUT_MS = 2000L

    private val lock = Any()
    private val buffer = ArrayDeque<String>()
    private val timestampFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    /** File writes happen here, in order, so logging never blocks the caller on disk I/O. */
    private val writer =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "jotty-log").apply { isDaemon = true }
        }

    private var store: PersistentLogStore? = null

    @Volatile
    private var crashHandlerInstalled = false

    /**
     * Starts writing the log to app-private storage (kept out of backups), records uncaught
     * exceptions and notes why the previous process ended. Call once from
     * [android.app.Application.onCreate].
     */
    fun init(context: Context) {
        val appContext = context.applicationContext
        synchronized(lock) {
            if (store != null) return
        }
        enablePersistence(File(appContext.noBackupFilesDir, LOG_DIR))
        installCrashHandler()
        i(
            "app",
            "──── Session start: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), " +
                "Android ${Build.VERSION.RELEASE} ────",
        )
        writer.execute { previousExitSummary(appContext)?.let { i("app", it) } }
    }

    /** Lines logged before this call are written to the file first. */
    internal fun enablePersistence(dir: File) {
        synchronized(lock) {
            val newStore = PersistentLogStore(dir)
            val backlog = buffer.toList()
            writer.execute { backlog.forEach(newStore::append) }
            store = newStore
        }
    }

    /** Records uncaught exceptions and makes sure they reach the log file before the process dies. */
    fun installCrashHandler() {
        if (crashHandlerInstalled) return
        crashHandlerInstalled = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            e("crash", "Uncaught on ${thread.name}", throwable)
            flush()
            previous?.uncaughtException(thread, throwable)
        }
    }

    /** Everything kept on disk (previous sessions included), or the in-memory buffer without a file. */
    fun snapshot(): String {
        val current = synchronized(lock) { store }
        if (current != null) {
            flush()
            current.readAll().takeIf { it.isNotBlank() }?.let { return it }
        }
        return synchronized(lock) { buffer.joinToString(separator = "\n") }
    }

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            store?.let { s -> writer.execute { s.clear() } }
        }
    }

    /** Waits (briefly) until every line logged so far is in the file. */
    private fun flush() {
        runCatching { writer.submit {}.get(FLUSH_TIMEOUT_MS, TimeUnit.MILLISECONDS) }
    }

    /** Why the last process ended (Android 11+): a crash, ANR or low-memory kill leaves no log line of its own. */
    private fun previousExitSummary(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return runCatching {
            val manager = context.getSystemService(ActivityManager::class.java) ?: return null
            val info = manager.getHistoricalProcessExitReasons(null, 0, 1).firstOrNull() ?: return null
            val time = synchronized(lock) { timestampFormat.format(Date(info.timestamp)) }
            val description = info.description?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
            "Previous exit: ${exitReasonName(info.reason)}$description at $time"
        }.getOrNull()
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun exitReasonName(reason: Int): String =
        when (reason) {
            ApplicationExitInfo.REASON_EXIT_SELF -> "exit self"
            ApplicationExitInfo.REASON_SIGNALED -> "killed by signal"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory"
            ApplicationExitInfo.REASON_CRASH -> "crash"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
            ApplicationExitInfo.REASON_ANR -> "ANR"
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "initialization failure"
            ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "permission change"
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "excessive resource usage"
            ApplicationExitInfo.REASON_USER_REQUESTED -> "user requested"
            ApplicationExitInfo.REASON_USER_STOPPED -> "user stopped"
            ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "dependency died"
            ApplicationExitInfo.REASON_OTHER -> "other"
            else -> "unknown ($reason)"
        }

    fun d(
        tag: String,
        message: String,
    ) {
        append("D", tag, message)
        if (BuildConfig.DEBUG) {
            Log.d("$PREFIX/$tag", message)
        }
    }

    fun i(
        tag: String,
        message: String,
    ) {
        append("I", tag, message)
        Log.i("$PREFIX/$tag", message)
    }

    fun w(
        tag: String,
        message: String,
    ) {
        append("W", tag, message)
        Log.w("$PREFIX/$tag", message)
    }

    fun e(
        tag: String,
        message: String,
    ) {
        append("E", tag, message)
        Log.e("$PREFIX/$tag", message)
    }

    fun e(
        tag: String,
        message: String,
        t: Throwable,
    ) {
        append("E", tag, "$message\n${Log.getStackTraceString(t)}")
        Log.e("$PREFIX/$tag", message, t)
    }

    private fun append(
        level: String,
        tag: String,
        message: String,
    ) {
        synchronized(lock) {
            val line = "${timestampFormat.format(Date())} $level/$PREFIX/$tag: $message"
            buffer.addLast(line)
            while (buffer.size > MAX_BUFFER_LINES) {
                buffer.pollFirst()
            }
            store?.let { s -> writer.execute { s.append(line) } }
        }
    }
}
