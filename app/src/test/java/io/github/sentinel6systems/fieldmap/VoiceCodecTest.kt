package io.github.sentinel6systems.fieldmap

import io.github.sentinel6systems.fieldmap.voice.C2File
import io.github.sentinel6systems.fieldmap.voice.Outbox
import io.github.sentinel6systems.fieldmap.voice.Recording
import io.github.sentinel6systems.fieldmap.voice.VoiceCodec
import io.github.sentinel6systems.fieldmap.voice.VoiceEvent
import io.github.sentinel6systems.fieldmap.voice.VoiceJson
import io.github.sentinel6systems.fieldmap.voice.VoiceQuality
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

/** Voice Quality and its codecs: Codec 2 at 3200, 1600 and 700 bit/s (and Opus for an older server), as the contract has them. */
class VoiceCodecTest {
    @Test fun qualitiesAndTheirCodecs() {
        assertEquals("codec2-3200", VoiceQuality.HIGH.codec.wire)
        assertEquals("codec2-1600", VoiceQuality.MEDIUM.codec.wire)
        assertEquals("codec2-700c", VoiceQuality.LOW.codec.wire)
        assertEquals(VoiceQuality.MEDIUM, VoiceQuality.DEFAULT)
        assertEquals("all are Codec 2", false, VoiceQuality.entries.any { it.codec == VoiceCodec.OPUS })
        assertEquals(0, VoiceCodec.C2_3200.c2Mode)
        assertEquals(VoiceCodec.OPUS, VoiceCodec.of(null))
        assertEquals("an unknown codec is taken for Opus", VoiceCodec.OPUS, VoiceCodec.of("codec9"))
        assertEquals(2, VoiceCodec.C2_1600.c2Mode)
        assertEquals(8, VoiceCodec.C2_700C.c2Mode)
    }

    @Test fun theTeamDefaultForVoiceQuality() {
        assertEquals(VoiceQuality.HIGH, VoiceQuality.of("high"))
        assertEquals(VoiceQuality.MEDIUM, VoiceQuality.of(" Medium "))
        assertEquals(VoiceQuality.LOW, VoiceQuality.of("LOW"))
        assertNull("another value changes nothing", VoiceQuality.of("standard"))
        assertNull(VoiceQuality.of(null))
    }

    @Test fun lengthsOfCodec2Messages() {
        // 480 ms to a message: 24 frames of 20 ms (192 bytes) at 3200 bit/s, 12 of 40 ms at 1600 (96) and 700 (48).
        assertEquals(24, VoiceCodec.C2_3200.framesPerMessage)
        assertEquals(12, VoiceCodec.C2_1600.framesPerMessage)
        assertEquals(12, VoiceCodec.C2_700C.framesPerMessage)
        assertEquals(480, VoiceCodec.C2_3200.ms(ByteArray(24 * 8)))
        assertEquals(480, VoiceCodec.C2_1600.ms(ByteArray(12 * 8)))
        assertEquals(480, VoiceCodec.C2_700C.ms(ByteArray(12 * 4)))
        assertEquals(200, VoiceCodec.C2_1600.ms(ByteArray(5 * 8)))
        assertEquals(960, VoiceCodec.C2_700C.ms(listOf(ByteArray(48), ByteArray(48))))
        assertEquals(20, VoiceCodec.OPUS.ms(byteArrayOf((9 shl 3).toByte(), 1, 2)))
    }

    @Test fun theProtocolCarriesTheCodec() {
        assertEquals("codec2-1600", JSONObject(VoiceJson.talk("*", VoiceCodec.C2_1600)).getString("codec"))
        val start = VoiceJson.event("""{"type": "start", "stream": 3, "id": "x", "from": "p2", "name": "B", "to": "*", "codec": "codec2-700c"}""")
        assertEquals(VoiceCodec.C2_700C, (start as VoiceEvent.Start).codec)
        val old = VoiceJson.event("""{"type": "start", "stream": 3, "id": "x", "from": "p2", "name": "B", "to": "*"}""")
        assertEquals("no codec: Opus", VoiceCodec.OPUS, (old as VoiceEvent.Start).codec)
        val welcome = VoiceJson.event("""{"type": "welcome", "version": 1, "maxTalk": 60, "people": [], "codecs": ["opus", "codec2-3200", "codec2-1600", "codec2-700c", "x"]}""")
        assertEquals(VoiceCodec.entries.toSet(), (welcome as VoiceEvent.Welcome).codecs)
        val older = VoiceJson.event("""{"type": "welcome", "version": 1, "maxTalk": 60, "people": []}""")
        assertEquals("a server that does not say takes Opus only", setOf(VoiceCodec.OPUS), (older as VoiceEvent.Welcome).codecs)
        assertEquals(VoiceCodec.C2_1600, VoiceJson.clip(JSONObject("""{"id": "a", "codec": "codec2-1600"}"""))!!.codec)
    }

    @Test fun codec2RecordingsAreRecognised() {
        val header = byteArrayOf(0xc0.toByte(), 0xde.toByte(), 0xc2.toByte(), 1, 2)
        assertEquals(VoiceCodec.C2_1600, C2File.read(header + byteArrayOf(2, 0) + ByteArray(8)))
        assertEquals(VoiceCodec.C2_700C, C2File.read(header + byteArrayOf(8, 0)))
        assertEquals(VoiceCodec.C2_3200, C2File.read(header + byteArrayOf(0, 0)))
        assertNull("a mode this app does not play", C2File.read(header + byteArrayOf(5, 0)))
        assertNull("an Ogg file", C2File.read("OggS\u0000\u0002\u0000".toByteArray()))
    }

    @Test fun waitingTalksKeepTheirCodec() {
        val dir = Files.createTempDirectory("ptt-c2").toFile()
        try {
            val box = Outbox(dir)
            val r = Recording("c".repeat(32), "*", "2026-11-30T12:00:00Z", VoiceCodec.C2_700C)
            repeat(3) { r.add(ByteArray(48)) {} }
            assertEquals(1440, r.ms)
            box.save(r)
            val item = box.items().single()
            assertEquals(VoiceCodec.C2_700C, item.codec)
            assertEquals(1440, item.ms)
        } finally { dir.deleteRecursively() }
    }
}
