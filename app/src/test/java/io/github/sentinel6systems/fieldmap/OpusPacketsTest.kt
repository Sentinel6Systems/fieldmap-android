package io.github.sentinel6systems.fieldmap

import io.github.sentinel6systems.fieldmap.voice.Opus
import io.github.sentinel6systems.fieldmap.voice.Repacker
import io.github.sentinel6systems.fieldmap.voice.TalkFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Opus packets as RFC 6716 section 3 has them: lengths, and frames put together into one packet. */
class OpusPacketsTest {
    /** A single 20 ms frame (code 0) of SILK wideband (config 9) with `n` bytes after the TOC. */
    private fun frame(n: Int, fill: Int = n): ByteArray = byteArrayOf((9 shl 3).toByte()) + ByteArray(n) { (fill + it).toByte() }

    /** A code 3 packet's frames, read as a decoder would (RFC 6716 section 3.2.5), without padding. */
    private fun split(p: ByteArray): List<ByteArray> {
        val toc = p[0].toInt() and 0xfc
        if (p[0].toInt() and 3 == 0) return listOf(p)
        val m = p[1].toInt() and 0x3f
        val vbr = p[1].toInt() and 0x80 != 0
        var i = 2
        val lengths = ArrayList<Int>()
        if (vbr) repeat(m - 1) {
            val a = p[i++].toInt() and 0xff
            lengths += if (a < 252) a else a + 4 * (p[i++].toInt() and 0xff)
        }
        val rest = p.size - i - lengths.sum()
        if (vbr) lengths += rest else repeat(m) { lengths += rest / m }
        return lengths.map { n -> byteArrayOf(toc.toByte()) + p.copyOfRange(i, i + n).also { i += n } }
    }

    @Test fun lengthsByConfiguration() {
        assertEquals(20, Opus.ms(frame(30)))
        assertEquals(60, Opus.ms(byteArrayOf((3 shl 3).toByte(), 1)))           // SILK NB 60 ms
        assertEquals(25, Opus.tenthsMs(byteArrayOf((16 shl 3).toByte(), 1)))    // CELT NB 2.5 ms
        assertEquals(40, Opus.ms(byteArrayOf(((9 shl 3) or 1).toByte(), 1, 1))) // code 1: two frames
        assertEquals(120, Opus.ms(byteArrayOf(((9 shl 3) or 3).toByte(), 6)))   // code 3: six frames
        assertEquals(0, Opus.ms(ByteArray(0)))
    }

    @Test fun sixFramesBecomeOne120msPacket() {
        val frames = (0 until 6).map { frame(30 + it * 3, it * 10) }
        val r = Repacker()
        val out = frames.flatMap { r.add(it) }
        assertEquals(1, out.size)
        assertEquals(120, Opus.ms(out[0]))
        assertEquals(9, Opus.config(out[0]))
        val back = split(out[0])
        assertEquals(6, back.size)
        frames.zip(back).forEach { (a, b) -> assertArrayEquals(a, b) }
        assertTrue("headers are saved", out[0].size < frames.sumOf { it.size } + 6)
        assertTrue(r.flush().isEmpty())
    }

    @Test fun equalFramesGoAsCbrAndLongFramesTakeTwoLengthBytes() {
        val cbr = Opus.join(List(3) { frame(40) })
        assertEquals(0, cbr[1].toInt() and 0x80)
        assertEquals(2 + 3 * 40, cbr.size)
        val long = listOf(frame(300), frame(10))
        val vbr = Opus.join(long)
        assertEquals(0x80 or 2, vbr[1].toInt() and 0xff)
        split(vbr).zip(long).forEach { (a, b) -> assertArrayEquals(b, a) }
    }

    @Test fun anotherConfigurationOrLettingGoEndsThePacket() {
        val r = Repacker()
        assertTrue(r.add(frame(20)).isEmpty())
        assertTrue(r.add(frame(21)).isEmpty())
        val nb = byteArrayOf((1 shl 3).toByte(), 5, 6)                          // SILK NB 20 ms
        val out = r.add(nb)
        assertEquals("the WB frames go out together", 1, out.size)
        assertEquals(40, Opus.ms(out[0]))
        val last = r.flush()
        assertEquals(1, last.size)
        assertArrayEquals(nb, last[0])
        val two = byteArrayOf(((9 shl 3) or 1).toByte(), 1, 1)
        assertArrayEquals("a packet of two frames goes on as it is", two, Repacker().add(two).single())
    }

    @Test fun talkFilesRoundTrip() {
        val packets = listOf(frame(30), Opus.join(List(6) { frame(25) }), frame(300))
        val bytes = TalkFile.write(packets)
        assertEquals("FMPTT1", String(bytes, 0, 6, Charsets.US_ASCII))
        val back = TalkFile.read(bytes)!!
        assertEquals(3, back.size)
        packets.zip(back).forEach { (a, b) -> assertArrayEquals(a, b) }
        assertEquals(20 + 120 + 20, TalkFile.ms(back))
        assertNull(TalkFile.read("nonsense".toByteArray()))
        assertNull("cut short", TalkFile.read(bytes.copyOf(bytes.size - 1)))
    }
}
