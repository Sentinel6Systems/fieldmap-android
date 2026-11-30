package io.github.sentinel6systems.fieldmap

import io.github.sentinel6systems.fieldmap.voice.Outbox
import io.github.sentinel6systems.fieldmap.voice.Recording
import io.github.sentinel6systems.fieldmap.voice.TalkFile
import io.github.sentinel6systems.fieldmap.voice.VoiceCodec
import io.github.sentinel6systems.fieldmap.voice.VoiceJson
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Talks kept on the phone: what was said before the floor came, and talks waiting to go whole. */
class VoiceOutboxTest {
    /** A Codec 2 message at 1600 bit/s: `n` frames of 8 bytes, 40 ms each. */
    private fun frame(n: Int) = ByteArray(n * 8) { it.toByte() }

    @Test fun whatWasSaidWhileWaitingGoesFirst() {
        val r = Recording("", "*", "2026-11-30T12:00:00Z", VoiceCodec.C2_1600)
        val sent = ArrayList<ByteArray>()
        r.add(frame(10)) { sent += it }
        r.add(frame(11)) { sent += it }
        assertTrue("nothing goes before the floor", sent.isEmpty())
        r.goLive { sent += it }
        r.add(frame(12)) { sent += it }
        assertEquals(listOf(80, 88, 96), sent.map { it.size })
        r.stopLive()
        r.add(frame(13)) { sent += it }
        assertEquals("kept, not sent, after the connection broke", 3, sent.size)
        assertEquals(4, r.packets().size)
        assertEquals((10 + 11 + 12 + 13) * 40, r.ms)
    }

    @Test fun talksWaitUntilSent() {
        val dir = Files.createTempDirectory("ptt-out").toFile()
        try {
            val box = Outbox(dir)
            val r = Recording("0123456789abcdef0123456789abcdef", "test-phone-0002", "2026-11-30T12:00:00Z", VoiceCodec.C2_1600)
            repeat(5) { r.add(frame(12)) {} }
            box.save(r)
            assertEquals(1, box.size)
            val item = box.items().single()
            assertEquals("test-phone-0002", item.to)
            assertEquals(5 * 480, item.ms)
            assertEquals(5, TalkFile.read(item.bytes)!!.size)
            // A week later, the server would not keep it any more.
            box.prune(item.saved + 8 * 86_400_000L)
            assertEquals(0, box.size)
            box.save(Recording("x".repeat(32), "*", "t", VoiceCodec.C2_1600))
            assertEquals("an empty talk is not kept", 0, box.size)
        } finally { dir.deleteRecursively() }
    }

    @Test fun aTalkFitsWhatTheServerTakes() {
        val packets = List(600) { frame(15) }                  // more than 64 kB
        val fitting = Outbox.fit(packets)
        assertTrue(TalkFile.write(fitting).size <= Outbox.MAX_BYTES)
        assertTrue(TalkFile.write(fitting + packets[0]).size > Outbox.MAX_BYTES)
        assertEquals(List(3) { frame(20) }.size, Outbox.fit(List(3) { frame(20) }).size)
    }

    @Test fun theTalkFile() {
        val packets = listOf(frame(1), frame(12), frame(25))
        val bytes = TalkFile.write(packets)
        assertEquals("FMPTT1", String(bytes, 0, 6, Charsets.US_ASCII))
        val back = TalkFile.read(bytes)!!
        assertEquals(packets.map { it.toList() }, back.map { it.toList() })
        assertNull(TalkFile.read("nonsense".toByteArray()))
        assertNull("cut short", TalkFile.read(bytes.copyOf(bytes.size - 1)))
    }

    @Test fun protocolAdditions() {
        val hello = JSONObject(VoiceJson.hello("test-phone-0001", "Alpha"))
        assertEquals(8, hello.getInt("silence"))
        assertEquals(8, hello.getInt("ahead"))
        assertEquals(8192L to false, VoiceJson.uploaded("""{"have": 8192, "done": false}"""))
        assertEquals(20000L to true, VoiceJson.uploaded("""{"have": 20000, "done": true, "clip": {}}"""))
        assertNull(VoiceJson.uploaded("""{"error": "no"}"""))
        val clip = VoiceJson.clip(JSONObject("""{"seq": 5, "id": "a", "from": "b", "name": "B", "to": "*", "time": "t", "ms": 1, "bytes": 2, "uploaded": true}"""))!!
        assertTrue(clip.uploaded)
        assertEquals(false, VoiceJson.clip(JSONObject("""{"id": "a"}"""))!!.uploaded)
    }
}
