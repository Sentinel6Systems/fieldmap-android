package io.github.sentinel6systems.fieldmap.voice

import java.io.ByteArrayOutputStream

// Opus packets as RFC 6716 has them (section 3.1 and 3.2): how long one is, and several of the
// encoder's 20 ms packets put into one of up to 120 ms. Fewer, larger packets cost far less in
// headers on a weak link: one WebSocket, TLS, TCP and IP header per 120 ms instead of per 20 ms.
// Nothing here talks to Android or the network: all of it is covered by unit tests.

object Opus {
    /** One frame's length for each configuration (TOC bits 3 to 7), in tenths of a millisecond. */
    private val FRAME = IntArray(32) { c ->
        when {
            c < 12 -> intArrayOf(100, 200, 400, 600)[c % 4]       // SILK: NB, MB, WB
            c < 16 -> intArrayOf(100, 200)[c % 2]                 // Hybrid: SWB, FB
            else -> intArrayOf(25, 50, 100, 200)[c % 4]           // CELT: NB, WB, SWB, FB
        }
    }

    fun config(packet: ByteArray): Int = (packet[0].toInt() and 0xff) shr 3

    fun stereo(packet: ByteArray): Boolean = packet[0].toInt() and 0x04 != 0

    /** How many frames: 1 (code 0), 2 (codes 1 and 2), or what code 3 says; 0 for a packet that is not one. */
    fun frames(packet: ByteArray): Int {
        if (packet.isEmpty()) return 0
        return when (packet[0].toInt() and 3) {
            0 -> 1
            1, 2 -> 2
            else -> if (packet.size < 2) 0 else packet[1].toInt() and 0x3f
        }
    }

    /** Its sound, in tenths of a millisecond (0 for a packet that is not one). */
    fun tenthsMs(packet: ByteArray): Int = if (packet.isEmpty()) 0 else FRAME[config(packet)] * frames(packet)

    /** Its sound in milliseconds, rounded down (2.5 ms frames add up). */
    fun ms(packet: ByteArray): Int = tenthsMs(packet) / 10

    /**
     * Single frames (code 0 packets) of one configuration as one code 3 packet: equal sizes as CBR
     * (no lengths), otherwise VBR with each frame's length but the last.
     */
    fun join(frames: List<ByteArray>): ByteArray {
        require(frames.isNotEmpty() && frames.size <= 48)
        if (frames.size == 1) return frames[0]
        val toc = frames[0][0].toInt() and 0xfc
        val bodies = frames.map { it.copyOfRange(1, it.size) }
        val out = ByteArrayOutputStream()
        out.write(toc or 3)
        val cbr = bodies.all { it.size == bodies[0].size }
        out.write((if (cbr) 0 else 0x80) or frames.size)
        if (!cbr) for (b in bodies.dropLast(1)) {
            val n = b.size
            if (n < 252) out.write(n) else { val first = 252 + (n and 3); out.write(first); out.write((n - first) / 4) }
        }
        for (b in bodies) out.write(b)
        return out.toByteArray()
    }
}

/**
 * The encoder's packets in, larger packets out: frames of one configuration are put together until
 * `maxMs` of sound. A packet that is not a single frame, or of another configuration, ends the one
 * being made and goes on as it is.
 */
class Repacker(private val maxMs: Int = 120) {
    private val held = ArrayList<ByteArray>()
    private var heldTenths = 0

    /** One packet from the encoder; the packets ready to send now. */
    fun add(packet: ByteArray): List<ByteArray> {
        if (packet.isEmpty()) return emptyList()
        val out = ArrayList<ByteArray>()
        val single = packet[0].toInt() and 3 == 0
        if (!single || (held.isNotEmpty() && (packet[0].toInt() and 0xfc) != (held[0][0].toInt() and 0xfc)) ||
            heldTenths + Opus.tenthsMs(packet) > maxMs * 10) out += flush()
        if (!single) { out += packet; return out }
        held += packet
        heldTenths += Opus.tenthsMs(packet)
        if (heldTenths >= maxMs * 10 || held.size == 48) out += flush()
        return out
    }

    /** What is held, as one packet (the button was let go); empty when nothing is. */
    fun flush(): List<ByteArray> {
        if (held.isEmpty()) return emptyList()
        val p = Opus.join(held)
        held.clear()
        heldTenths = 0
        return listOf(p)
    }
}

/**
 * A talk as the phone keeps it and uploads it (the server's contract, upload): "FMPTT1", then each
 * Opus packet as a two-byte length (big-endian) and its bytes.
 */
object TalkFile {
    private val MAGIC = "FMPTT1".toByteArray(Charsets.US_ASCII)

    fun write(packets: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(MAGIC)
        for (p in packets) { out.write(p.size shr 8); out.write(p.size and 0xff); out.write(p) }
        return out.toByteArray()
    }

    /** The packets of a talk file; null when it is not one. */
    fun read(bytes: ByteArray): List<ByteArray>? {
        if (bytes.size < MAGIC.size || !bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) return null
        val out = ArrayList<ByteArray>()
        var i = MAGIC.size
        while (i < bytes.size) {
            if (i + 2 > bytes.size) return null
            val n = ((bytes[i].toInt() and 0xff) shl 8) or (bytes[i + 1].toInt() and 0xff)
            i += 2
            if (n == 0 || i + n > bytes.size) return null
            out += bytes.copyOfRange(i, i + n)
            i += n
        }
        return out
    }

    /** Its sound in milliseconds. */
    fun ms(packets: List<ByteArray>): Int = packets.sumOf { Opus.tenthsMs(it) } / 10
}
