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

/** Voice Quality and its codecs: Opus, and Codec 2 at 1600 and 700 bit/s, as the contract (section D) has them. */
class VoiceCodecTest {
    @Test fun qualitiesAndTheirCodecs() {
        assertEquals(VoiceCodec.OPUS, VoiceQuality.STANDARD.codec)
        assertEquals("codec2-1600", VoiceQuality.LOW.codec.wire)
        assertEquals("codec2-700c", VoiceQuality.MINIMUM.codec.wire)
        assertEquals(VoiceCodec.OPUS, VoiceCodec.of(null))
        assertEquals("an unknown codec is taken for Opus", VoiceCodec.OPUS, VoiceCodec.of("codec9"))
        assertEquals(2, VoiceCodec.C2_1600.c2Mode)
        assertEquals(8, VoiceCodec.C2_700C.c2Mode)
    }

    @Test fun lengthsOfCodec2Messages() {
        // 12 frames of 40 ms: 480 ms, 96 bytes at 1600 bit/s, 48 at 700 bit/s.
        assertEquals(480, VoiceCodec.C2_1600.ms(ByteArray(VoiceCodec.C2_FRAMES * 8)))
        assertEquals(480, VoiceCodec.C2_700C.ms(ByteArray(VoiceCodec.C2_FRAMES * 4)))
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
        val welcome = VoiceJson.event("""{"type": "welcome", "version": 1, "maxTalk": 60, "people": [], "codecs": ["opus", "codec2-1600", "codec2-700c", "x"]}""")
        assertEquals(VoiceCodec.entries.toSet(), (welcome as VoiceEvent.Welcome).codecs)
        val older = VoiceJson.event("""{"type": "welcome", "version": 1, "maxTalk": 60, "people": []}""")
        assertEquals("a server that does not say takes Opus only", setOf(VoiceCodec.OPUS), (older as VoiceEvent.Welcome).codecs)
        assertEquals(VoiceCodec.C2_1600, VoiceJson.clip(JSONObject("""{"id": "a", "codec": "codec2-1600"}"""))!!.codec)
    }

    @Test fun codec2RecordingsAreRecognised() {
        val header = byteArrayOf(0xc0.toByte(), 0xde.toByte(), 0xc2.toByte(), 1, 2)
        assertEquals(VoiceCodec.C2_1600, C2File.read(header + byteArrayOf(2, 0) + ByteArray(8)))
        assertEquals(VoiceCodec.C2_700C, C2File.read(header + byteArrayOf(8, 0)))
        assertNull("a mode this app does not play", C2File.read(header + byteArrayOf(0, 0)))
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
