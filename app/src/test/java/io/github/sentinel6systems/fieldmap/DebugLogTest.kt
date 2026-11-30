package io.github.sentinel6systems.fieldmap

import io.github.sentinel6systems.fieldmap.debug.LogFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.UUID

/** Menu › Settings › Debug Log: its files, its lines, and what never goes into it. */
class DebugLogTest {
    private fun dir() = Files.createTempDirectory("debuglog").toFile()

    @Test fun lineHasTimeLevelTagThreadAndWords() {
        val line = LogFiles.line(0L, 'I', "FieldmapVoice", "main", "status: OFF -> CHECKING")
        assertEquals("1970-01-01 00:00:00.000Z I FieldmapVoice [main] status: OFF -> CHECKING", line)
        assertEquals(0L, LogFiles.time(line))
    }

    @Test fun moreLinesAndStackTraceAreIndented() {
        val line = LogFiles.line(0L, 'E', "Fieldmap", "main", "CRASH\nsecond", IllegalStateException("boom"))
        val rows = line.split("\n")
        assertEquals("    second", rows[1])
        assertTrue(rows[2].startsWith("    java.lang.IllegalStateException: boom"))
        assertTrue(rows.drop(1).all { it.startsWith("    ") })
    }

    @Test fun secretsInAddressesAreRedacted() {
        assertEquals("http://192.0.2.10/mapvoice/clips?for=abc", LogFiles.redact("http://192.0.2.10/mapvoice/clips?for=abc"))
        // Device IDs: the last four characters only, in the query and in the path; the host stays.
        val one = UUID(0, 1)
        val two = UUID(0, 2)
        assertEquals("http://192.0.2.10/mapvoice/clips?for=…0001", LogFiles.redact("http://192.0.2.10/mapvoice/clips?for=$one"))
        assertEquals("http://192.0.2.10/mapshare/messages?for=…0001,…0002&since=5",
            LogFiles.redact("http://192.0.2.10/mapshare/messages?for=$one,$two&since=5"))
        assertEquals("http://192.0.2.10/mapshare/markers/…cdef", LogFiles.redact("http://192.0.2.10/mapshare/markers/0123456789abcdef"))
        assertEquals("http://a-very-long-server-hostname.lan/styles/topo-usgs/style.json", LogFiles.redact("http://a-very-long-server-hostname.lan/styles/topo-usgs/style.json"))
        assertEquals("http://192.0.2.10/data/v3/14/4823/6160.pbf", LogFiles.redact("http://192.0.2.10/data/v3/14/4823/6160.pbf"))
        // Positions: to two decimals (about a kilometer).
        assertEquals("http://192.0.2.10/route/route?lonlats=-105.12,39.57%7C-105.13,39.58&profile=car&v=3&format=geojson",
            LogFiles.redact("http://192.0.2.10/route/route?lonlats=-105.123456,39.567891%7C-105.129999,39.581234&profile=car&v=3&format=geojson"))
        assertEquals("0.00, -0.00", LogFiles.near(0.001, -0.004))
        assertEquals("https://tak.example.com/x?token=<redacted>&a=1", LogFiles.redact("https://tak.example.com/x?token=s3cr3t&a=1"))
        assertEquals("https://tak.example.com/x?a=1&setupKey=<redacted>", LogFiles.redact("https://tak.example.com/x?a=1&setupKey=AAAA-BBBB"))
        assertEquals("http://192.0.2.10/?pin=<redacted>#top", LogFiles.redact("http://192.0.2.10/?pin=1234#top"))
        assertEquals("http://192.0.2.10/styles.json", LogFiles.redact("http://user:pass@192.0.2.10/styles.json"))
    }

    @Test fun filesKeepTheNewestTwoAndAreDeleted() {
        val d = dir()
        val f = LogFiles(d, 1000)
        assertEquals(0L, f.size())
        assertNull(f.since())
        repeat(100) { f.append(LogFiles.line(it * 1000L, 'D', "T", "main", "line $it")) }
        val text = f.read()
        // Never more than two files' worth; the newest line is always there, the oldest are gone.
        assertTrue(f.size() < 2 * 1000 + 100)
        assertTrue(text.contains("line 99\n"))
        assertFalse(text.contains("line 0\n"))
        // The oldest line kept is the first of the older file.
        assertEquals(LogFiles.time(text.lines().first()), f.since())
        f.clear()
        assertEquals(0L, f.size())
        assertEquals("", f.read())
        // It writes again after being deleted.
        f.append("x")
        assertEquals("x\n", f.read())
        d.deleteRecursively()
    }
}
