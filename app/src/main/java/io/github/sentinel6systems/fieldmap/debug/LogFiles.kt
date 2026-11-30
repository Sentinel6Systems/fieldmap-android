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

        // Device and item IDs: a UUID, or a run of 16 or more letters and digits with a digit in it
        // (a style's name, with its hyphens and no digits, stays readable).
        private val ID = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}|(?<![A-Za-z0-9_-])(?=[A-Za-z_]*[0-9])[A-Za-z0-9_]{16,}(?![A-Za-z0-9_-])")

        /** An ID as it goes into the log: its last four characters only. */
        fun shortId(id: String): String = "…" + id.takeLast(4)

        /**
         * An address as it goes into the log: no user name or password in it, no secret in its
         * query, and each ID in it (a device's in `?for=`, an item's in the path) shortened.
         */
        fun redact(url: String): String {
            val plain = url.replace(Regex("^([a-zA-Z][a-zA-Z0-9+.-]*://)[^/@?#]*@"), "$1").replace(SECRET, "$1<redacted>")
            // The host is left as it is: the server's name may be long, and is needed.
            val start = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://[^/?#]*").find(plain)?.value?.length ?: 0
            return plain.take(start) + plain.drop(start).replace(ID) { shortId(it.value) }.replace(COORD) { round(it.value) }
        }

        // A coordinate in an address (a route's points): a number with three or more decimals.
        private val COORD = Regex("(?<![0-9.])-?[0-9]{1,3}\\.[0-9]{3,}(?![0-9.])")

        private fun round(v: String): String = String.format(Locale.US, "%.2f", v.toDouble())

        /** A position as it may go into the log: to two decimals, about a kilometer. */
        fun near(lat: Double, lon: Double): String = String.format(Locale.US, "%.2f, %.2f", lat, lon)
    }
}
