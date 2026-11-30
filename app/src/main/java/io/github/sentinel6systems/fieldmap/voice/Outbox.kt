package io.github.sentinel6systems.fieldmap.voice

import org.json.JSONObject
import java.io.File

/**
 * A talk as it is recorded on this phone: who it is for, when it started, and its Opus packets.
 * `id`: the server's id for a live talk (an upload then replaces the server's broken recording),
 * or one made here for a talk recorded without a connection. `live`: the packets go to the server
 * as they come; until then they are only kept.
 */
class Recording(var id: String, val to: String, val time: String, val codec: VoiceCodec = VoiceCodec.OPUS) {
    private val packets = ArrayList<ByteArray>()
    var live = false
        private set

    @Synchronized fun add(p: ByteArray, send: (ByteArray) -> Unit) {
        packets += p
        if (live) send(p)
    }

    /** From now on to the server: what was said while waiting for the floor goes first. */
    @Synchronized fun goLive(send: (ByteArray) -> Unit) {
        packets.forEach(send)
        live = true
    }

    @Synchronized fun stopLive() { live = false }

    @Synchronized fun packets(): List<ByteArray> = packets.toList()

    val ms: Int get() = codec.ms(packets())
}

/**
 * Talks waiting to go to the server whole, kept on the phone until they did: `<id>.fmptt` (the talk
 * file) and `<id>.json` (to whom, when, and how much of it the server has). They are kept a week at
 * most, as the server keeps its recordings.
 */
class Outbox(private val dir: File) {
    class Item(val id: String, val to: String, val time: String, val bytes: ByteArray, val ms: Int, val saved: Long, val codec: VoiceCodec = VoiceCodec.OPUS)

    fun save(r: Recording) {
        dir.mkdirs()
        val packets = fit(r.packets())
        if (packets.isEmpty()) return
        File(dir, "${r.id}.fmptt").writeBytes(TalkFile.write(packets))
        File(dir, "${r.id}.json").writeText(JSONObject().put("to", r.to).put("time", r.time).put("ms", r.codec.ms(packets)).put("codec", r.codec.wire)
            .put("saved", System.currentTimeMillis()).toString())
    }

    fun items(): List<Item> = (dir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray()).mapNotNull { meta ->
        val id = meta.name.removeSuffix(".json")
        val talk = File(dir, "$id.fmptt")
        try {
            val o = JSONObject(meta.readText())
            Item(id, o.getString("to"), o.getString("time"), talk.readBytes(), o.optInt("ms"), o.optLong("saved"), VoiceCodec.of(o.optString("codec").ifEmpty { null }))
        } catch (e: Exception) { remove(id); null }
    }.sortedBy { it.saved }

    fun remove(id: String) {
        File(dir, "$id.fmptt").delete()
        File(dir, "$id.json").delete()
    }

    /** Talks older than a week: the server would no longer keep them. */
    fun prune(now: Long = System.currentTimeMillis()) = items().filter { now - it.saved > KEEP_MS }.forEach { remove(it.id) }

    val size: Int get() = dir.listFiles { f -> f.name.endsWith(".json") }?.size ?: 0

    companion object {
        private const val KEEP_MS = 7 * 86_400_000L
        /** The most the server takes as one talk file. */
        const val MAX_BYTES = 65536

        /** As many packets from the start as fit `MAX_BYTES` (a full 60 s at a high moment of the encoder can be a little more). */
        fun fit(packets: List<ByteArray>): List<ByteArray> {
            var size = 6
            return packets.takeWhile { size += 2 + it.size; size <= MAX_BYTES }
        }
    }
}
