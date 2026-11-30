package io.github.sentinel6systems.fieldmap.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaRecorder
import android.os.Build
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

// The sound of push-to-talk: the microphone into Opus packets, and Opus packets out of the
// speaker. Android's own codecs do it: the Opus encoder is there from Android 10, the decoder
// from Android 5. Nothing here talks to the network.

private const val OPUS = MediaFormat.MIMETYPE_AUDIO_OPUS

/** 16 kHz mono in, about 8 kbit/s out: clear, radio-like speech in few bytes, for weak links. */
private const val MIC_RATE = 16000
private const val BITRATE = 8000

/** Opus decodes at its own rate. */
private const val PLAY_RATE = 48000

object Codec {
    /** This device can talk: it has an Opus encoder (Android 10 and newer). Listening works on every device. */
    val canTalk: Boolean by lazy {
        Build.VERSION.SDK_INT >= 29 && try {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).findEncoderForFormat(MediaFormat.createAudioFormat(OPUS, MIC_RATE, 1).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
            }) != null
        } catch (e: Exception) { false }
    }
}

/**
 * The microphone while the button is held: each Opus packet as it comes from the encoder goes
 * to `packet`, on the microphone's own thread. Stopped with stop(); what was said up to then is
 * sent first.
 */
/** A microphone that codes what is said: Opus (Mic) or Codec 2 (Codec2Mic). */
interface Microphone {
    /** False when the microphone or the encoder could not be had (the permission is the caller's). */
    fun start(): Boolean
    /** Stops; what was said up to then goes out first. */
    fun stop()
}

class Mic(private val packet: (ByteArray) -> Unit) : Microphone {
    @Volatile private var running = false
    private var worker: Thread? = null

    @SuppressLint("MissingPermission")
    override fun start(): Boolean {
        val min = AudioRecord.getMinBufferSize(MIC_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return false
        val record = try {
            // Voice communication: the device's echo cancelling and noise suppression, where it has them.
            AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, MIC_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, FRAME_BYTES * 4))
        } catch (e: Exception) { return false }
        if (record.state != AudioRecord.STATE_INITIALIZED) { record.release(); return false }
        val encoder = try {
            MediaCodec.createEncoderByType(OPUS).apply {
                configure(MediaFormat.createAudioFormat(OPUS, MIC_RATE, 1).apply { setInteger(MediaFormat.KEY_BIT_RATE, BITRATE) }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
        } catch (e: Exception) { record.release(); return false }
        try { record.startRecording() } catch (e: Exception) { record.release(); encoder.release(); return false }
        running = true
        worker = thread(name = "ptt-mic") {
            val info = MediaCodec.BufferInfo()
            var samples = 0L
            try {
                while (running) {
                    val i = encoder.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buffer = encoder.getInputBuffer(i)!!
                        buffer.clear()
                        val n = record.read(buffer, minOf(buffer.capacity(), FRAME_BYTES))
                        encoder.queueInputBuffer(i, 0, n.coerceAtLeast(0), samples * 1_000_000 / MIC_RATE, 0)
                        samples += n.coerceAtLeast(0) / 2
                    }
                    drain(encoder, info)
                }
                // Let go: the last words through the encoder too.
                val i = encoder.dequeueInputBuffer(10_000)
                if (i >= 0) encoder.queueInputBuffer(i, 0, 0, samples * 1_000_000 / MIC_RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                drain(encoder, info, untilEnd = true)
            } catch (e: Exception) {
                // The microphone or the encoder failed: what was sent is what there is.
            } finally {
                try { record.stop() } catch (e: Exception) {}
                record.release()
                try { encoder.stop() } catch (e: Exception) {}
                encoder.release()
            }
        }
        return true
    }

    /** The packets the encoder has ready; `untilEnd`: waits for the last one (at most a second). */
    private fun drain(encoder: MediaCodec, info: MediaCodec.BufferInfo, untilEnd: Boolean = false) {
        var waits = 0
        while (true) {
            val o = encoder.dequeueOutputBuffer(info, if (untilEnd) 20_000 else 0)
            if (o == MediaCodec.INFO_TRY_AGAIN_LATER) { if (untilEnd && waits++ < 50) continue else return }
            if (o < 0) continue                 // the output format: nothing to send
            val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
            if (!config && info.size > 0) {
                val out = encoder.getOutputBuffer(o)!!
                val bytes = ByteArray(info.size)
                out.position(info.offset)
                out.get(bytes)
                // The codec's setup data (its OpusHead), on encoders that do not flag it as such.
                if (!header(bytes)) packet(bytes)
            }
            encoder.releaseOutputBuffer(o, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
        }
    }

    private fun header(b: ByteArray) = b.size >= 8 && (String(b, 0, 8, Charsets.US_ASCII).let { it == "OpusHead" || it == "AOPUSHDR" })

    override fun stop() {
        running = false
        worker?.join(1500)
        worker = null
    }

    private companion object {
        /** 40 ms of sound at 16 kHz, 16 bits: what is read from the microphone at a time. */
        const val FRAME_BYTES = MIC_RATE / 25 * 2
    }
}

/**
 * One voice being heard: its Opus packets in, sound out of the speaker. Some sound is held back
 * before it starts, so that packets late on the network do not make gaps. How much adapts: from
 * 0.3 s, up to 1.5 s after the queue ran dry, and back down after voices that played without a gap
 * (push-to-talk can wait a little; a word cut in two is worse). finish(): what is queued still plays.
 */
class Speaker(private val codec: VoiceCodec = VoiceCodec.OPUS) {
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

    /** Turns one message into sound: Opus through Android's decoder, Codec 2 through the native one. */
    private interface Decoder {
        val rate: Int
        fun decode(p: ByteArray, write: (ShortArray) -> Unit)
        fun release()
    }

    private class OpusDecoder : Decoder {
        override val rate = PLAY_RATE
        private val info = MediaCodec.BufferInfo()
        private var pts = 0L
        private val codec = MediaCodec.createDecoderByType(OPUS).apply {
            configure(MediaFormat.createAudioFormat(OPUS, PLAY_RATE, 1).apply {
                setByteBuffer("csd-0", ByteBuffer.wrap(OpusSetup.head()))
                setByteBuffer("csd-1", ByteBuffer.wrap(OpusSetup.nanos(OpusSetup.preSkipNanos)))
                setByteBuffer("csd-2", ByteBuffer.wrap(OpusSetup.nanos(OpusSetup.SEEK_PREROLL_NANOS)))
            }, null, null, 0)
            start()
        }

        override fun decode(p: ByteArray, write: (ShortArray) -> Unit) {
            val i = codec.dequeueInputBuffer(20_000)
            if (i >= 0) {
                codec.getInputBuffer(i)!!.apply { clear(); put(p) }
                codec.queueInputBuffer(i, 0, p.size, pts, 0)
                pts += Opus.tenthsMs(p) * 100L
            }
            while (true) {
                val o = codec.dequeueOutputBuffer(info, 0)
                if (o < 0) break
                if (info.size > 0) {
                    val out = codec.getOutputBuffer(o)!!
                    out.position(info.offset)
                    val pcm = ShortArray(info.size / 2)
                    out.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer().get(pcm)
                    write(pcm)
                }
                codec.releaseOutputBuffer(o, false)
            }
        }

        override fun release() { try { codec.stop() } catch (e: Exception) {}; codec.release() }
    }

    private class C2Decoder(private val c: VoiceCodec) : Decoder {
        override val rate = Codec2.RATE
        private val handle = Codec2.create(c.c2Mode).also { require(it != 0L) }

        override fun decode(p: ByteArray, write: (ShortArray) -> Unit) {
            var i = 0
            while (i + c.frameBytes <= p.size) { Codec2.decode(handle, p, i)?.let(write); i += c.frameBytes }
        }

        override fun release() = Codec2.destroy(handle)
    }

    private fun run() {
        val decoder: Decoder = try { if (codec == VoiceCodec.OPUS) OpusDecoder() else C2Decoder(codec) } catch (e: Throwable) { return }
        val track = speakerTrack(decoder.rate) ?: run { decoder.release(); return }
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
