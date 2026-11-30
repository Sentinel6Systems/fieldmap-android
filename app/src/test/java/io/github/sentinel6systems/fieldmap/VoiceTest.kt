package io.github.sentinel6systems.fieldmap

import io.github.sentinel6systems.fieldmap.voice.Closed
import io.github.sentinel6systems.fieldmap.voice.OpusSetup
import io.github.sentinel6systems.fieldmap.voice.Streams
import io.github.sentinel6systems.fieldmap.voice.TEAM
import io.github.sentinel6systems.fieldmap.voice.Talker
import io.github.sentinel6systems.fieldmap.voice.VoiceEvent
import io.github.sentinel6systems.fieldmap.voice.VoiceJson
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Push-to-talk as the server's contract (docs/push-to-talk.md, version 1) has it, with its examples. */
class VoiceTest {
    @Test fun whatTheAppSends() {
        val hello = JSONObject(VoiceJson.hello("test-phone-0001", "Alpha"))
        assertEquals("hello", hello.getString("type"))
        assertEquals(1, hello.getInt("version"))
        assertEquals("test-phone-0001", hello.getString("uid"))
        assertEquals("Alpha", hello.getString("name"))
        assertEquals("*", JSONObject(VoiceJson.talk(TEAM)).getString("to"))
        assertEquals("talk", JSONObject(VoiceJson.talk("test-phone-0002")).getString("type"))
        assertEquals("release", JSONObject(VoiceJson.release()).getString("type"))
    }

    @Test fun theServersAnswersAreRead() {
        val welcome = VoiceJson.event("""{"type": "welcome", "version": 1, "maxTalk": 60, "keepDays": 7,
            "codec": {"name": "opus", "channels": 1, "sampleRate": 16000, "bitrate": 16000, "frameMs": 40},
            "people": [{"uid": "test-phone-0001", "name": "Alpha"}, {"uid": "test-phone-0002", "name": "Bravo"}]}""")
        assertEquals(VoiceEvent.Welcome(1, 60, listOf(Talker("test-phone-0001", "Alpha"), Talker("test-phone-0002", "Bravo"))), welcome)
        assertEquals(VoiceEvent.Granted("a".repeat(32), "*", 60), VoiceJson.event("""{"type": "granted", "id": "${"a".repeat(32)}", "to": "*", "maxTalk": 60}"""))
        val denied = VoiceJson.event("""{"type": "denied", "to": "*", "reason": "busy", "by": {"uid": "test-phone-0002", "name": "Bravo"}, "text": "Bravo is talking."}""")
        assertEquals(VoiceEvent.Denied("*", "busy", Talker("test-phone-0002", "Bravo"), "Bravo is talking."), denied)
        assertEquals(VoiceEvent.Ended("x", 4200, "released", true), VoiceJson.event("""{"type": "ended", "id": "x", "ms": 4200, "reason": "released", "kept": true}"""))
        assertEquals(VoiceEvent.Start(7, "x", "test-phone-0002", "Bravo", "*"),
            VoiceJson.event("""{"type": "start", "stream": 7, "id": "x", "from": "test-phone-0002", "name": "Bravo", "to": "*", "time": "2026-11-28T17:40:35Z"}"""))
        assertEquals(VoiceEvent.End(7, "x"), VoiceJson.event("""{"type": "end", "stream": 7, "id": "x", "ms": 4200, "reason": "released"}"""))
        val kept = VoiceJson.event("""{"type": "clip", "clip": {"seq": 1764300041, "id": "x", "from": "test-phone-0002", "name": "Bravo", "to": "*", "time": "2026-11-28T17:40:35Z", "ms": 4200, "bytes": 9120}}""")
        assertEquals(1764300041L, (kept as VoiceEvent.Kept).clip.seq)
        assertEquals("unknown types are ignored", VoiceEvent.Other, VoiceJson.event("""{"type": "pong"}"""))
        assertEquals("so is what is not JSON", VoiceEvent.Other, VoiceJson.event("nonsense"))
    }

    @Test fun infoAndRecordings() {
        val info = VoiceJson.info("""{"version": 1, "enabled": false, "maxTalk": 60, "codec": {}, "keepDays": 7}""")!!
        assertEquals(false, info.enabled)
        assertEquals(7, info.keepDays)
        val clips = VoiceJson.clips("""{"seq": 1764300042, "keepDays": 7, "clips": [
            {"seq": 1764300041, "id": "${"b".repeat(32)}", "from": "test-phone-0002", "name": "Bravo", "to": "*", "time": "2026-11-28T17:40:35Z", "ms": 4200, "bytes": 9120}]}""")!!
        assertEquals(1764300042L, clips.seq)
        assertEquals("Bravo", clips.clips.single().name)
        assertEquals(4200, clips.clips.single().ms)
        assertNull(VoiceJson.clips("<html>"))
    }

    @Test fun soundFramesCarryTheirStream() {
        val (stream, packet) = VoiceJson.frame(byteArrayOf(7, 0x08, 0x01))!!
        assertEquals(7, stream)
        assertArrayEquals(byteArrayOf(0x08, 0x01), packet)
        assertNull("stream 0 is none", VoiceJson.frame(byteArrayOf(0, 0x08)))
        assertNull("no packet", VoiceJson.frame(byteArrayOf(7)))
        assertEquals(255, VoiceJson.frame(byteArrayOf(-1, 0x08))!!.first)
    }

    @Test fun theOneToThisDevicePlaysOverTheOneToEverybody() {
        val s = Streams()
        s.start(VoiceEvent.Start(1, "a", "p2", "Bravo", TEAM))
        assertTrue(s.plays(1))
        s.start(VoiceEvent.Start(2, "b", "p3", "Charlie", "p1"))
        assertEquals(2, s.playing?.stream)
        s.end(2)
        assertEquals("back to the one to everybody", 1, s.playing?.stream)
        s.end(1)
        assertNull(s.playing)
    }

    @Test fun closeCodes() {
        assertEquals(Closed.AGAIN, Closed.of(1000))
        assertEquals(Closed.AGAIN, Closed.of(1008))
        assertEquals(Closed.LATER, Closed.of(1013))
        assertEquals(Closed.REPLACED, Closed.of(4001))
        assertEquals(Closed.NOW, Closed.of(4002))
        assertEquals(Closed.OFF, Closed.of(4003))
        assertEquals(Closed.VERSION, Closed.of(4004))
    }

    @Test fun theDecodersOpusHead() {
        val head = OpusSetup.head()
        assertEquals(19, head.size)
        assertEquals("OpusHead", String(head, 0, 8, Charsets.US_ASCII))
        assertEquals(1, head[8].toInt())
        assertEquals(1, head[9].toInt())
        assertEquals(312, (head[10].toInt() and 0xff) or ((head[11].toInt() and 0xff) shl 8))
        assertEquals(16000, java.nio.ByteBuffer.wrap(head, 12, 4).order(java.nio.ByteOrder.LITTLE_ENDIAN).int)
        assertEquals(6_500_000L, OpusSetup.preSkipNanos)
    }

    @Test fun wordsForAnEndThatWasNotALetGo() {
        assertNull(VoiceJson.endedText("released", 60))
        assertEquals("Transmission stopped: 60 seconds is the limit.", VoiceJson.endedText("time", 60))
    }
}
