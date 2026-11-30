package io.github.sentinel6systems.fieldmap.debug

import java.io.File
import java.io.FileWriter
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * The debug log's two files on the phone: the one being written and, once that is full, the one
 * before it. So the log never holds more than twice `maxBytes`, and the oldest lines go first.
 * Safe to call from any thread.
 */
class LogFiles(private val dir: File, private val maxBytes: Long) {
    private val now = File(dir, "log.txt")
    private val before = File(dir, "log.1.txt")
    private var out: Writer? = null

    @Synchronized
    fun append(line: String) {
        try {
            val w = out ?: run { dir.mkdirs(); FileWriter(now, true).also { out = it } }
            w.write(line)
            if (!line.endsWith("\n")) w.write("\n")
            // Written at once: the line just before a crash is the one that counts.
            w.flush()
            if (now.length() >= maxBytes) {
                close()
                before.delete()
                now.renameTo(before)
            }
        } catch (e: Exception) {
            close()
        }
    }

    /** Both files, the older first. */
    @Synchronized
    fun read(): String = listOf(before, now).filter { it.isFile }.joinToString("") { it.readText() }

    @Synchronized
    fun size(): Long = before.length() + now.length()

    /** When the oldest line kept was written (ms), or null for an empty log. */
    @Synchronized
    fun since(): Long? = listOf(before, now).firstOrNull { it.isFile && it.length() > 0 }?.let { f ->
        f.bufferedReader().use { it.readLine() }?.let(::time)
    }

    @Synchronized
    fun clear() {
        close()
        before.delete()
        now.delete()
    }

    @Synchronized
    fun close() {
        try { out?.close() } catch (e: Exception) {}
        out = null
    }

    companion object {
        private const val PATTERN = "yyyy-MM-dd HH:mm:ss.SSS"
        private fun format() = SimpleDateFormat(PATTERN, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

        /** One line of the log: the time (UTC), the level, the tag, the thread, the words; a stack trace under it. */
        fun line(ms: Long, level: Char, tag: String, thread: String, message: String, error: Throwable? = null): String {
            val head = "${format().format(Date(ms))}Z $level $tag [$thread] "
            val text = message.replace("\n", "\n    ")
            return head + text + (error?.let { "\n    " + it.stackTraceToString().trimEnd().replace("\n", "\n    ") } ?: "")
        }

        /** The time at the start of a line, or null. */
        fun time(line: String): Long? = try { format().parse(line.take(PATTERN.length))?.time } catch (e: Exception) { null }

        // Query values that may be a secret: never written to the log.
        private val SECRET = Regex("([?&](?:[^=&#]*(?:token|key|secret|code|pin|pass|auth|sig|cert)[^=&#]*)=)[^&#]*", RegexOption.IGNORE_CASE)

        /** An address as it goes into the log: no user name or password in it, and no secret in its query. */
        fun redact(url: String): String = url
            .replace(Regex("^([a-zA-Z][a-zA-Z0-9+.-]*://)[^/@?#]*@"), "$1")
            .replace(SECRET, "$1<redacted>")
    }
}
