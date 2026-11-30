package io.github.sentinel6systems.fieldmap.voice

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

// The sound of push-to-talk: the microphone's interface, and the voice heard out of the speaker
// (Codec 2, Codec2.kt). Nothing here talks to the network.

/** A microphone that codes what is said (Codec2Mic). */
interface Microphone {
    /** False when the microphone or the encoder could not be had (the permission is the caller's). */
    fun start(): Boolean
    /** Stops; what was said up to then goes out first. */
    fun stop()
}

/**
 * One voice being heard: its messages in, sound out of the speaker. Some sound is held back
 * before it starts, so that packets late on the network do not make gaps. How much adapts: from
 * 0.3 s, up to 1.5 s after the queue ran dry, and back down after voices that played without a gap
 * (push-to-talk can wait a little; a word cut in two is worse). finish(): what is queued still plays.
 */
class Speaker(private val codec: VoiceCodec) {
    private val queue = LinkedBlockingQueue<ByteArray>()
    /** The sound queued and not yet decoded, in tenths of a millisecond. */
    private val queued = java.util.concurrent.atomic.AtomicInteger()
    @Volatile private var done = false
    @Volatile private var stopped = false
    private val worker: Thread = thread(name = "ptt-speaker") { run() }

    fun play(packet: ByteArray) {
        if (done) return
        queued.addAndGet(codec.ms(packet) * 10)
        queue.offer(packet)
    }

    /** The voice ended: the rest plays out. */
    fun finish() { done = true; queue.offer(END) }

    /** At once, without the rest. */
    fun stop() { stopped = true; finish() }

    /** Waits until `hold` ms of sound are queued, the voice ended, or long enough. */
    private fun fill() {
        val start = System.currentTimeMillis()
        while (!stopped && !done && queued.get() < hold * 10 && System.currentTimeMillis() - start < hold + LAST_MS) Thread.sleep(10)
    }

    /** Turns one message into sound through the native Codec 2. */
    private class C2Decoder(private val c: VoiceCodec) {
        private val handle = Codec2.create(c.c2Mode).also { require(it != 0L) }

        fun decode(p: ByteArray, write: (ShortArray) -> Unit) {
            var i = 0
            while (i + c.frameBytes <= p.size) { Codec2.decode(handle, p, i)?.let(write); i += c.frameBytes }
        }

        fun release() = Codec2.destroy(handle)
    }

    private fun run() {
        val decoder = try { C2Decoder(codec) } catch (e: Throwable) { return }
        val track = speakerTrack(Codec2.RATE) ?: run { decoder.release(); return }
        var playing = false
        var dry = 0
        try {
            fill()
            while (!stopped) {
                // Ran dry while the voice goes on: the network is slower than it was. Hold back more from here on.
                if (queue.isEmpty() && !done && playing) {
                    dry++
                    hold = minOf(MAX_HOLD_MS, hold * 3 / 2)
                    fill()
                }
                val p = queue.poll(LAST_MS, TimeUnit.MILLISECONDS) ?: break
                if (p === END) break
                queued.addAndGet(-codec.ms(p) * 10)
                decoder.decode(p) { pcm ->
                    track.write(pcm, 0, pcm.size)
                    if (!playing) { track.play(); playing = true }
                }
            }
            if (playing && !stopped) {
                // What is in the track's buffer plays out.
                track.stop()
                Thread.sleep(250)
            }
            // A voice that played without running dry: a little less held back next time.
            if (dry == 0 && playing) hold = maxOf(MIN_HOLD_MS, hold * 85 / 100)
        } catch (e: Exception) {
            // The decoder or the speaker failed: this voice is not heard further.
        } finally {
            try { track.release() } catch (e: Exception) {}
            decoder.release()
        }
    }

    companion object {
        private val END = ByteArray(0)
        const val MIN_HOLD_MS = 300
        const val MAX_HOLD_MS = 1500
        /** How much sound is held back before a voice starts, in ms: learnt from the voices before. */
        @Volatile var hold = MIN_HOLD_MS
            private set
        /** A voice that sends nothing for this long has ended (its end was lost with the connection). */
        const val LAST_MS = 10_000L
    }
}
