package io.github.sentinel6systems.fieldmap.voice

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlin.concurrent.thread

// Codec 2 (LGPL-2.1, https://github.com/drowe67/codec2): speech in a few hundred bits a second, for
// push-to-talk on the weakest links. The library is built from Codec 2's sources by the app's build
// (src/main/cpp); this is its door, and the microphone and the player that use it.

/** The native Codec 2: one encoder or decoder per handle. 8 kHz, 16-bit mono samples. */
object Codec2 {
    const val RATE = 8000

    private val loaded: Boolean by lazy { try { System.loadLibrary("fmcodec2"); true } catch (e: Throwable) { false } }

    /** This build has Codec 2 (an app without the native library talks Opus only). */
    val available: Boolean get() = loaded

    @JvmStatic external fun create(mode: Int): Long
    @JvmStatic external fun destroy(handle: Long)
    @JvmStatic external fun samplesPerFrame(handle: Long): Int
    @JvmStatic external fun bytesPerFrame(handle: Long): Int
    @JvmStatic external fun encode(handle: Long, pcm: ShortArray): ByteArray?
    @JvmStatic external fun decode(handle: Long, frame: ByteArray, offset: Int): ShortArray?
}

/**
 * A recording as the server keeps a Codec 2 talk (Codec 2's own .c2 file): the 7-byte header
 * (c0 de c2, version, mode, flags), then the frames back to back.
 */
object C2File {
    /** The codec its header names, and where its frames start; null when it is not one this app plays. */
    fun read(bytes: ByteArray): VoiceCodec? {
        if (bytes.size < 7 || (bytes[0].toInt() and 0xff) != 0xc0 || (bytes[1].toInt() and 0xff) != 0xde || (bytes[2].toInt() and 0xff) != 0xc2) return null
        return VoiceCodec.entries.firstOrNull { it != VoiceCodec.OPUS && it.c2Mode == bytes[5].toInt() }
    }

    const val HEADER = 7
}

/**
 * The microphone with Codec 2: 480 ms of frames to a message (`VoiceCodec.framesPerMessage`), each
 * message to `packet` on the microphone's thread. stop(): what is left goes out as a shorter message.
 */
class Codec2Mic(private val codec: VoiceCodec, private val packet: (ByteArray) -> Unit) : Microphone {
    @Volatile private var running = false
    private var worker: Thread? = null

    @SuppressLint("MissingPermission")
    override fun start(): Boolean {
        if (!Codec2.available) return false
        val handle = Codec2.create(codec.c2Mode)
        if (handle == 0L) return false
        val n = Codec2.samplesPerFrame(handle)
        val min = AudioRecord.getMinBufferSize(Codec2.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val record = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, Codec2.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, n * 2 * 8))
        } catch (e: Exception) { Codec2.destroy(handle); return false }
        if (record.state != AudioRecord.STATE_INITIALIZED) { record.release(); Codec2.destroy(handle); return false }
        try { record.startRecording() } catch (e: Exception) { record.release(); Codec2.destroy(handle); return false }
        running = true
        worker = thread(name = "ptt-mic-c2") {
            val pcm = ShortArray(n)
            val message = java.io.ByteArrayOutputStream()
            var frames = 0
            try {
                while (running) {
                    var got = 0
                    while (got < n && running) { val r = record.read(pcm, got, n - got); if (r <= 0) break; got += r }
                    if (got < n) break
                    message.write(Codec2.encode(handle, pcm) ?: break)
                    if (++frames == codec.framesPerMessage) { packet(message.toByteArray()); message.reset(); frames = 0 }
                }
                if (frames > 0) packet(message.toByteArray())
            } catch (e: Exception) {
                // The microphone failed: what was sent is what there is.
            } finally {
                try { record.stop() } catch (e: Exception) {}
                record.release()
                Codec2.destroy(handle)
            }
        }
        return true
    }

    override fun stop() {
        running = false
        worker?.join(1500)
        worker = null
    }
}

/** A Codec 2 recording played from its file, on a thread of its own; `done` on the end or a stop. */
class Codec2Player(private val bytes: ByteArray, private val done: () -> Unit) {
    @Volatile private var stopped = false

    fun start(): Boolean {
        val codec = C2File.read(bytes) ?: return false
        if (!Codec2.available) return false
        thread(name = "ptt-clip-c2") {
            val handle = Codec2.create(codec.c2Mode)
            val track = speakerTrack(Codec2.RATE)
            try {
                if (handle == 0L || track == null) return@thread
                track.play()
                var i = C2File.HEADER
                while (!stopped && i + codec.frameBytes <= bytes.size) {
                    val pcm = Codec2.decode(handle, bytes, i) ?: break
                    track.write(pcm, 0, pcm.size)
                    i += codec.frameBytes
                }
                if (!stopped) { track.stop(); Thread.sleep(250) }
            } catch (e: Exception) {
                // Not played further.
            } finally {
                try { track?.release() } catch (e: Exception) {}
                if (handle != 0L) Codec2.destroy(handle)
                done()
            }
        }
        return true
    }

    fun stop() { stopped = true }
}

/** The speaker for a voice: speech, at the media volume, `rate` samples a second, mono. */
fun speakerTrack(rate: Int): AudioTrack? = try {
    val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
    AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
        .setBufferSizeInBytes(maxOf(min, rate / 5 * 2))
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()
} catch (e: Exception) { null }
