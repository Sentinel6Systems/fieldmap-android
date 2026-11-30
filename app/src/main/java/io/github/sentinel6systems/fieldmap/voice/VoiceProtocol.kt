package io.github.sentinel6systems.fieldmap.voice

import org.json.JSONArray
import org.json.JSONObject

// Push-to-talk through a fieldmap-server (its /mapvoice/ service, contract version 1: the
// server's docs/push-to-talk.md). This file is what travels and what is done with it; nothing
// here talks to the network or to Android, so all of it is covered by unit tests.

/** Everybody on the server: the Team Channel, as for messages. */
const val TEAM = "*"

/**
 * How a talk's sound is coded (the contract's "codec"). Opus: one packet per message, as long as its
 * TOC byte says. Codec 2: whole frames of a fixed size per message (`frameBytes` per `frameMs`).
 */
enum class VoiceCodec(val wire: String, val c2Mode: Int, val frameBytes: Int, val frameMs: Int) {
    OPUS("opus", -1, 0, 0),
    C2_3200("codec2-3200", 0, 8, 20),
    C2_1600("codec2-1600", 2, 8, 40),
    C2_700C("codec2-700c", 8, 4, 40);

    /** The sound in one message, in ms. */
    fun ms(packet: ByteArray): Int = if (this == OPUS) Opus.ms(packet) else packet.size / frameBytes * frameMs

    /** Codec 2 frames to one message: 480 ms of sound, one TCP segment. */
    val framesPerMessage: Int get() = if (this == OPUS) 0 else MESSAGE_MS / frameMs

    /** The sound in several messages (a talk), in ms. */
    fun ms(packets: List<ByteArray>): Int = if (this == OPUS) TalkFile.ms(packets) else packets.sumOf { ms(it) }

    companion object {
        /** A codec by its name; Opus when there is none, or one this app does not know. */
        fun of(name: String?): VoiceCodec = entries.firstOrNull { it.wire == name } ?: OPUS

        /** The sound in one Codec 2 message, in ms. */
        const val MESSAGE_MS = 480
    }
}

/**
 * The setting Comms › Push-to-Talk › Voice Quality: what this device talks with, all Codec 2 (the user's
 * choice after hearing Opus beside it). Every device plays all of them, and Opus too.
 */
enum class VoiceQuality(val title: String, val codec: VoiceCodec, val detail: String) {
    HIGH("High", VoiceCodec.C2_3200, "Codec 2, 3200 bit/s. The clearest."),
    MEDIUM("Medium", VoiceCodec.C2_1600, "Codec 2, 1600 bit/s. Half the data of High; a robotic edge."),
    LOW("Low", VoiceCodec.C2_700C, "Codec 2, 700 bit/s. The least data, for the weakest links; takes getting used to.");

    companion object {
        /** Until one is chosen. */
        val DEFAULT = MEDIUM

        /** A quality by the server's team default ("high", "medium", "low"); null for another or none. */
        fun of(key: String?): VoiceQuality? = entries.firstOrNull { it.name.equals(key?.trim(), ignoreCase = true) }
    }
}

/** Someone connected to push-to-talk now. */
data class Talker(val uid: String, val name: String)

/** What the server says about push-to-talk: on or off, the longest talk (s), and how long recordings are kept (days). */
data class VoiceInfo(val version: Int, val enabled: Boolean, val maxTalk: Int, val keepDays: Int)

/**
 * A kept transmission, as the server lists it. `to`: TEAM or the uid it was for; `time`: UTC, ISO 8601; `ms`: its length.
 * `uploaded`: sent whole by its talker after the live stream broke, or recorded without a connection.
 */
data class Clip(val seq: Long, val id: String, val from: String, val name: String, val to: String, val time: String, val ms: Int, val bytes: Int,
                val uploaded: Boolean = false, val codec: VoiceCodec = VoiceCodec.OPUS)

/** The recordings after `since`, and the `seq` to ask from next time. */
class Clips(val seq: Long, val clips: List<Clip>)

/** One message from the server, read. Unknown types and fields are ignored (Other), so either side can be newer. */
sealed class VoiceEvent {
    /** `codecs`: those the server takes (only Opus from a server that does not say). */
    data class Welcome(val version: Int, val maxTalk: Int, val people: List<Talker>, val codecs: Set<VoiceCodec> = setOf(VoiceCodec.OPUS)) : VoiceEvent()
    data class People(val people: List<Talker>) : VoiceEvent()
    data class Granted(val id: String, val to: String, val maxTalk: Int) : VoiceEvent()
    /** `reason`: busy, offline, talking, often, bad; `text`: plain words to show as they are. */
    data class Denied(val to: String, val reason: String, val by: Talker?, val text: String) : VoiceEvent()
    /** This device's transmission is over. `reason`: released, time, silence, gone. */
    data class Ended(val id: String, val ms: Int, val reason: String, val kept: Boolean) : VoiceEvent()
    /** Somebody started talking to this device or to everybody. */
    data class Start(val stream: Int, val id: String, val from: String, val name: String, val to: String, val codec: VoiceCodec = VoiceCodec.OPUS) : VoiceEvent()
    data class End(val stream: Int, val id: String) : VoiceEvent()
    data class Kept(val clip: Clip) : VoiceEvent()
    object Other : VoiceEvent()
}

/** What to do when the server closed the connection, by its close code. */
enum class Closed {
    /** Connect again in a few seconds. */
    AGAIN,
    /** Connect again at once (the device check from outside). */
    NOW,
    /** Wait a minute: the server is full. */
    LATER,
    /** Replaced by a newer connection of this device: nothing to do. */
    REPLACED,
    /** Push-to-talk was switched off on the server: ask /info now and then. */
    OFF,
    /** Another protocol version: the app or the server needs an update. */
    VERSION;

    companion object {
        fun of(code: Int): Closed = when (code) {
            4001 -> REPLACED
            4002 -> NOW
            4003 -> OFF
            4004 -> VERSION
            1013 -> LATER
            else -> AGAIN
        }
    }
}

object VoiceJson {
    const val VERSION = 1

    /**
     * `silence` and `ahead` (seconds): how long this device's talk may go without a packet, and how far
     * its sound may run ahead of the clock after a stall. Longer than the server's 2 s, for weak links;
     * the server caps them, and an older one ignores them.
     */
    fun hello(uid: String, name: String, silence: Int = SILENCE, ahead: Int = AHEAD): String =
        JSONObject().put("type", "hello").put("version", VERSION).put("uid", uid).put("name", name)
            .put("silence", silence).put("ahead", ahead).toString()

    const val SILENCE = 8
    const val AHEAD = 8

    /** The server's answer to an upload, or to the question how much of one it has: bytes it has, and whether it is complete. */
    fun uploaded(text: String): Pair<Long, Boolean>? = try {
        val o = JSONObject(text)
        if (!o.has("have")) null else o.getLong("have") to o.optBoolean("done")
    } catch (e: Exception) { null }

    fun talk(to: String, codec: VoiceCodec = VoiceCodec.OPUS): String = JSONObject().put("type", "talk").put("to", to).put("codec", codec.wire).toString()

    fun release(): String = JSONObject().put("type", "release").toString()

    fun info(text: String): VoiceInfo? = try {
        val o = JSONObject(text)
        VoiceInfo(o.optInt("version", 0), o.optBoolean("enabled", false), o.optInt("maxTalk", 60), o.optInt("keepDays", 7))
    } catch (e: Exception) { null }

    private fun talker(o: JSONObject?): Talker? = o?.let { Talker(it.optString("uid"), it.optString("name")) }?.takeIf { it.uid.isNotEmpty() }

    /** The codecs a server takes: those named that this app knows, and always Opus. */
    private fun codecs(a: JSONArray?): Set<VoiceCodec> = setOf(VoiceCodec.OPUS) +
        (if (a == null) emptyList() else (0 until a.length()).mapNotNull { i -> VoiceCodec.entries.firstOrNull { it.wire == a.optString(i) } })

    private fun people(a: JSONArray?): List<Talker> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { talker(a.optJSONObject(it)) }

    fun clip(o: JSONObject): Clip? = Clip(o.optLong("seq"), o.optString("id"), o.optString("from"), o.optString("name"), o.optString("to"),
        o.optString("time"), o.optInt("ms"), o.optInt("bytes"), o.optBoolean("uploaded"),
        VoiceCodec.of(o.optString("codec").ifEmpty { null })).takeIf { it.id.isNotEmpty() }

    fun clips(text: String): Clips? = try {
        val o = JSONObject(text)
        val a = o.optJSONArray("clips") ?: JSONArray()
        Clips(o.optLong("seq"), (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::clip) })
    } catch (e: Exception) { null }

    /** A text message from the server; Other for one this app does not know or cannot read. */
    fun event(text: String): VoiceEvent = try {
        val o = JSONObject(text)
        when (o.optString("type")) {
            "welcome" -> VoiceEvent.Welcome(o.optInt("version"), o.optInt("maxTalk", 60), people(o.optJSONArray("people")), codecs(o.optJSONArray("codecs")))
            "people" -> VoiceEvent.People(people(o.optJSONArray("people")))
            "granted" -> VoiceEvent.Granted(o.optString("id"), o.optString("to"), o.optInt("maxTalk", 60))
            "denied" -> VoiceEvent.Denied(o.optString("to"), o.optString("reason"), talker(o.optJSONObject("by")), o.optString("text"))
            "ended" -> VoiceEvent.Ended(o.optString("id"), o.optInt("ms"), o.optString("reason"), o.optBoolean("kept"))
            "start" -> VoiceEvent.Start(o.optInt("stream"), o.optString("id"), o.optString("from"), o.optString("name"), o.optString("to"),
                VoiceCodec.of(o.optString("codec").ifEmpty { null }))
            "end" -> VoiceEvent.End(o.optInt("stream"), o.optString("id"))
            "clip" -> o.optJSONObject("clip")?.let(::clip)?.let { VoiceEvent.Kept(it) } ?: VoiceEvent.Other
            else -> VoiceEvent.Other
        }
    } catch (e: Exception) { VoiceEvent.Other }

    /** Sound from the server: the stream number (1 to 255) and one Opus packet; null when it is not one. */
    fun frame(bytes: ByteArray): Pair<Int, ByteArray>? =
        if (bytes.size < 2) null else (bytes[0].toInt() and 0xff).takeIf { it in 1..255 }?.let { it to bytes.copyOfRange(1, bytes.size) }

    /** Words for a transmission of this device that the server ended, other than by letting go; null when there is nothing to say. */
    fun endedText(reason: String, maxTalk: Int): String? = when (reason) {
        "time" -> "Transmission stopped: $maxTalk seconds is the limit."
        "silence" -> "Transmission stopped: the connection stalled."
        "gone" -> "Transmission stopped: the other device left."
        else -> null
    }
}

/**
 * The streams being heard. Two at once happen: one to everybody, and one to this device alone.
 * The one to this device plays, the other is muted (it stays in the recordings).
 */
class Streams {
    private val open = LinkedHashMap<Int, VoiceEvent.Start>()

    fun start(s: VoiceEvent.Start) { open[s.stream] = s }

    fun end(stream: Int) { open.remove(stream) }

    fun clear() = open.clear()

    /** The stream to play now: one to this device first, otherwise the one to everybody. */
    val playing: VoiceEvent.Start? get() = open.values.firstOrNull { it.to != TEAM } ?: open.values.firstOrNull()

    fun plays(stream: Int) = playing?.stream == stream

    val all: Collection<VoiceEvent.Start> get() = open.values
}

/**
 * Opus in Android's decoder: the codec setup data it wants, as Ogg Opus has it (RFC 7845):
 * the identification header, and the encoder delay and seek preroll in nanoseconds.
 */
object OpusSetup {
    /** What libopus adds at the start, at 48 kHz (the server's recordings assume it too). */
    const val PRE_SKIP = 312

    fun head(channels: Int = 1, inputRate: Int = 16000): ByteArray {
        val b = java.nio.ByteBuffer.allocate(19).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put("OpusHead".toByteArray(Charsets.US_ASCII))
        b.put(1)                                // version
        b.put(channels.toByte())
        b.putShort(PRE_SKIP.toShort())
        b.putInt(inputRate)
        b.putShort(0)                           // output gain
        b.put(0)                                // channel mapping family: mono or stereo
        return b.array()
    }

    fun nanos(n: Long): ByteArray = java.nio.ByteBuffer.allocate(8).order(java.nio.ByteOrder.LITTLE_ENDIAN).putLong(n).array()

    val preSkipNanos: Long get() = PRE_SKIP * 1_000_000_000L / 48000
    const val SEEK_PREROLL_NANOS = 80_000_000L
}
