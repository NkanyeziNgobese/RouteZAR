package com.example.routezar

import android.content.Context
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Simple file-based event logger for RouteZAR.
 *
 * Writes timestamped entries to [LOG_FILE_NAME] in the app's internal files directory.
 * The file is trimmed automatically when it exceeds [MAX_BYTES] so it never fills storage.
 * All writes are serialized under [writeLock]; reads are unlocked single-file reads.
 *
 * To view the log: Settings → Commute Status → scroll to "Event Log".
 * Use the Copy button to copy all entries and paste them for debugging.
 */
object RouteZarLogger {

    const val LOG_FILE_NAME = "routezar_events.log"
    private const val MAX_BYTES = 120_000L
    private const val TRIM_KEEP_BYTES = 60_000L

    private val writeLock = Any()
    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun log(context: Context, tag: String, message: String) {
        synchronized(writeLock) {
            try {
                val file = logFile(context)
                val ts = LocalDateTime.now().format(formatter)
                file.appendText("[$ts][$tag] $message\n")
                if (file.length() > MAX_BYTES) trimLog(file)
            } catch (e: Exception) {
                // Never let a logging failure crash the app.
            }
        }
    }

    fun readRecentEntries(context: Context, maxLines: Int = 150): List<String> =
        try {
            val file = logFile(context)
            if (!file.exists()) emptyList()
            else file.readLines().takeLast(maxLines)
        } catch (e: Exception) {
            emptyList()
        }

    fun readFullLog(context: Context): String =
        try {
            val file = logFile(context)
            if (!file.exists()) "" else file.readText()
        } catch (e: Exception) {
            ""
        }

    fun clearLog(context: Context) {
        synchronized(writeLock) {
            try { logFile(context).delete() } catch (e: Exception) { /* ignore */ }
        }
    }

    private fun logFile(context: Context): File = File(context.filesDir, LOG_FILE_NAME)

    private fun trimLog(file: File) {
        try {
            val text = file.readText()
            if (text.length > MAX_BYTES) {
                val trimmed = text.takeLast(TRIM_KEEP_BYTES.toInt())
                val firstNewline = trimmed.indexOf('\n')
                file.writeText(
                    if (firstNewline >= 0) trimmed.substring(firstNewline + 1) else trimmed
                )
            }
        } catch (e: Exception) {
            // Trim failure is non-fatal; the file will just grow a bit beyond the limit.
        }
    }
}
