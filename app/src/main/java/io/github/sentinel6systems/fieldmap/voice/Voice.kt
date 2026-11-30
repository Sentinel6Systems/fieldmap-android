package io.github.sentinel6systems.fieldmap.voice

import android.content.Context
import android.content.SharedPreferences
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import io.github.sentinel6systems.fieldmap.debug.DebugLog
import io.github.sentinel6systems.fieldmap.server.Http
import io.github.sentinel6systems.fieldmap.server.Route
import io.github.sentinel6systems.fieldmap.share.ShareClient
import io.github.sentinel6systems.fieldmap.share.ShareJson
import io.github.sentinel6systems.fieldmap.ui.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Push-to-talk through the server: one WebSocket to its /mapvoice/ service while push-to-talk is
 * on on this device and the app or its background service is running, so that voices are heard
 * like a radio's, also with the screen off. Talking is done with the button held, while the app
 * is in view. Everything here runs on the main thread, except the sound itself (Audio.kt).
 */
object Voice {
    enum class Status { OFF, NO_SERVER, NO_NAME, CHECKING, SERVER_OFF, CONNECTING, READY, OFFLINE, UPDATE }
    enum class Talk { IDLE, ASKING, TALKING }

    private lateinit var context: Context
    private lateinit var prefs: Prefs
    private lateinit var own: SharedPreferences
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val users = HashSet<String>()

    var status = Status.OFF
        private set
    var talk = Talk.IDLE
        private set
    /** Who is connected now, this device included. */
    var people: List<Talker> = emptyList()
        private set
    /** The voice being heard now, if any. */
    var hearing: VoiceEvent.Start? = null
        private set
    /** Words about the last thing that did not go as asked (busy, offline, cut off); null when there is nothing to say. */
    var note: String? = null
        private set
    /** The recordings that concern this device, the latest first. */
    var clips: List<Clip> = emptyList()
        private set
    /** The recording being played, by its id. */
    var playingClip: String? = null
        private set
    /** Since when this device's transmission goes (ms on the running clock), while it talks. */
    var talkingSince = 0L
        private set
    var maxTalk = 60
        private set

    /** Called on the main thread when anything above changed. */
    var onChange: (() -> Unit)? = null

    private var socket: WebSocket? = null
    private var base: String? = null
    private var attempt = 0
    private var mic: Mic? = null
    private var letGo = false
    private val streams = Streams()
    private val speakers = HashMap<Int, Speaker>()
    private var player: MediaPlayer? = null
    private var tones: ToneGenerator? = null

    fun init(c: Context) {
        if (::context.isInitialized) return
        context = c.applicationContext
        prefs = Prefs(context)
        own = context.getSharedPreferences("fieldmap-voice", Context.MODE_PRIVATE)
        // Recordings played before: the server keeps them a week, so does the device.
        val old = System.currentTimeMillis() - 8 * 86_400_000L
        File(context.cacheDir, "ptt").listFiles()?.filter { it.lastModified() < old }?.forEach { it.delete() }
        if (on && !own.contains("since")) own.edit { putLong("since", System.currentTimeMillis()) }
        heard.addAll(own.getStringSet("heard", emptySet()).orEmpty())
    }

    /** Push-to-talk on this device: off until the person switches it on in Comms › Push-to-Talk. */
    var on: Boolean
        get() = own.getBoolean("on", false)
        set(v) {
            own.edit { putBoolean("on", v); if (v && !own.contains("since")) putLong("since", System.currentTimeMillis()) }
            if (v) { note = null; connect() } else close(Status.OFF)
        }

    /** Who the button talks to: TEAM, or a person's uid. */
    var target: String
        get() = own.getString("target", TEAM) ?: TEAM
        set(v) { own.edit { putString("target", v) }; changed() }

    /** Whom the button would talk to, in words: the Team, or the person's name (as last seen). */
    fun targetName(): String = target.let { t -> if (t == TEAM) "Team" else people.firstOrNull { it.uid == t }?.name ?: own.getString("name.$t", null) ?: "Unknown" }

    /** Is the person chosen still there? The Team always is. */
    fun targetHere(): Boolean = target == TEAM || people.any { it.uid == target }

    fun choose(t: Talker?) {
        if (t != null) own.edit { putString("name.${t.uid}", t.name) }
        target = t?.uid ?: TEAM
    }

    /* ---------- heard and not heard ---------- */

    /** The recordings heard here: live as they were said, or played. */
    private val heard = HashSet<String>()

    /** A recording of somebody else, said since push-to-talk was switched on here, that was neither heard live nor played. */
    fun unheard(c: Clip): Boolean = c.from != prefs.uid && c.id !in heard && ShareJson.millis(c.time) >= own.getLong("since", 0L)

    /** How many there are: the Comms item in the bar shows it. */
    val unheardCount: Int get() = if (!::context.isInitialized || !on) 0 else clips.count { unheard(it) }

    private fun markHeard(id: String) {
        if (heard.add(id)) own.edit { putStringSet("heard", heard.toSet()) }
    }

    /** `who` (the screen, the background service) wants voices heard. */
    fun use(who: String) {
        if (!::context.isInitialized) return
        users += who
        if (socket == null) connect()
    }

    fun release(who: String) {
        users -= who
        // Out of view, the button is out of reach: talking stops.
        if (who == SCREEN) letGoNow()
        if (users.isEmpty()) close(if (on) Status.OFFLINE else Status.OFF)
    }

    /** Now and then while the app is in view: the way to the server changed, or it may be back. */
    fun kick() {
        if (!::context.isInitialized || !on || users.isEmpty()) return
        when {
            status == Status.READY && Http.route != route -> { log { "kick: the way changed ($route -> ${Http.route}), connecting again" }; close(Status.CONNECTING); connect() }
            status == Status.OFFLINE && socket == null -> { log { "kick: offline, no socket, connecting" }; connect() }
            else -> log { "kick: nothing to do (status $status, socket ${socket != null}, route $route, now ${Http.route})" }
        }
    }

    /** Another server: what was heard on the last one goes, and push-to-talk connects to this one. */
    fun serverChanged() {
        if (!::context.isInitialized) return
        close(if (on) Status.CHECKING else Status.OFF)
        clips = emptyList()
        attempt = 0
        connect()
    }

    private var route = Route.LAN

    /* ---------- the connection ---------- */

    private fun connect() {
        main.removeCallbacks(retry)
        val name = ShareJson.name(prefs.shareName)
        log { "connect: on $on, users $users, socket ${socket != null}, server ${prefs.server}, name length ${name.length}, route ${Http.route}" }
        if (!on) { log { "connect: return, push-to-talk is off" }; return close(Status.OFF) }
        if (users.isEmpty() || socket != null) { log { "connect: return, ${if (users.isEmpty()) "nobody uses it" else "a socket is there"}" }; return }
        val home = prefs.server ?: run { log { "connect: return, no server" }; return set(Status.NO_SERVER) }
        if (name.isEmpty()) { log { "connect: return, no name" }; return set(Status.NO_NAME) }
        set(if (status == Status.READY) Status.CONNECTING else Status.CHECKING)
        scope.launch {
            val all = ShareClient.bases(home, "mapvoice/")
            val places = all.let { if (Http.route == Route.REMOTE) it.take(1) else it }
            log { "connect: bases $all, tried ${places.size} (route ${Http.route})" }
            var info: VoiceInfo? = null
            var at: String? = null
            for (place in places) {
                val answer = ShareClient.get(place + "info")
                info = if (answer.code == 200) VoiceJson.info(answer.body) else null
                val got = info
                log { "info: GET ${place}info -> ${answer.code ?: answer.error}, body \"${answer.body.take(200)}\", parsed ${got?.let { "version ${it.version}, enabled ${it.enabled}" } ?: "null"}" }
                if (info != null) { at = place; break }
            }
            if (!on || users.isEmpty() || socket != null || home != prefs.server) {
                log { "connect: dropped after info (on $on, users $users, socket ${socket != null}, server changed ${home != prefs.server})" }
                return@launch
            }
            when {
                info == null || at == null -> again(Status.OFFLINE)
                info.version != VoiceJson.VERSION -> set(Status.UPDATE)
                !info.enabled -> { set(Status.SERVER_OFF); later(OFF_CHECK_MS) }
                else -> { base = at; maxTalk = info.maxTalk; open(at, name) }
            }
        }
    }

    private fun open(at: String, name: String) {
        log { "open: ${at}talk, route ${Http.route}" }
        val (client, request) = request(at + "talk") ?: run { log { "open: request() returned null" }; return again(Status.OFFLINE) }
        log { "open: WebSocket to ${request.url}" }
        set(Status.CONNECTING)
        route = Http.route
        socket = client.newWebSocket(request, Listener(name))
    }

    /**
     * The WebSocket goes the way the app's other requests go (server/Http.kt): at home straight
     * to the server; from outside to its gateway, with this device's certificate.
     */
    private fun request(url: String): Pair<OkHttpClient, Request>? {
        val u = url.toHttpUrlOrNull() ?: return null
        val home = Http.home
        val remote = Http.remote
        if (Http.route != Route.REMOTE || home == null || remote == null || u.host != home.host || u.port != home.port) {
            log { "request: plain client (route ${Http.route}, home ${home != null}, remote ${remote != null})" }
            return Http.plain.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).build() to Request.Builder().url(u).build()
        }
        val to = remote.endpoint ?: run { log { "request: remote, but the gateway has no address" }; return null }
        log { "request: the remote gateway${if (remote.netbird != null) " through NetBird" else ""}" }
        val authority = if (home.port == HttpUrl.defaultPort(home.scheme)) home.host else "${home.host}:${home.port}"
        return remote.client.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).build() to Request.Builder()
            .url(u.newBuilder().scheme("https").host(to.host.trim('[', ']')).port(to.port).build())
            .header("X-Fieldmap-Host", authority)
            .header("X-Fieldmap-Proto", home.scheme)
            .build()
    }

    private class Listener(private val name: String) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            log { "onOpen: ${response.code}" }
            webSocket.send(VoiceJson.hello(prefs.uid, name))
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val event = VoiceJson.event(text)
            // A voice's start and end are kept here, on the network's thread, in order with its sound:
            // the first packets come right behind the start and must find their speaker.
            if (event is VoiceEvent.Start || event is VoiceEvent.End) streamChanged(event)
            main.post { if (socket === webSocket) heard(event) }
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            // Straight to the speaker, from the network's thread: no wait for the main thread.
            val (stream, packet) = VoiceJson.frame(bytes.toByteArray()) ?: return
            synchronized(speakers) { if (streams.plays(stream)) speakers[stream]?.play(packet) }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            log { "onClosing: $code \"$reason\"" }
            webSocket.close(1000, null)
            main.post { if (socket === webSocket) closed(Closed.of(code)) }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            DebugLog.w(TAG) {
                "onFailure: ${t.javaClass.simpleName}: ${t.message}, response ${response?.code}" +
                    (response?.let { r -> try { r.peekBody(2048).string().takeIf { it.isNotEmpty() }?.let { ", body \"$it\"" } } catch (e: Exception) { null } } ?: "")
            }
            main.post {
                if (socket !== webSocket) return@post
                // Refused before it was a WebSocket: switched off (503) or not let in.
                if (response?.code == 503) closed(Closed.OFF) else closed(null)
            }
        }
    }

    private fun closed(how: Closed?) {
        socket = null
        endAll()
        when (how) {
            Closed.REPLACED -> set(Status.OFFLINE)
            Closed.NOW -> { set(Status.CONNECTING); connect() }
            Closed.OFF -> { set(Status.SERVER_OFF); later(OFF_CHECK_MS) }
            Closed.VERSION -> set(Status.UPDATE)
            Closed.LATER -> { set(Status.OFFLINE); later(60_000) }
            Closed.AGAIN, null -> again(Status.OFFLINE)
        }
    }

    /** Not there now: tried again after a while, longer each time, at most a minute apart. */
    private fun again(s: Status) {
        set(s)
        log { "again: attempt $attempt, next in ${minOf(MAX_WAIT_MS, 5_000L shl attempt.coerceAtMost(4))} ms" }
        later(minOf(MAX_WAIT_MS, 5_000L shl attempt.coerceAtMost(4)))
        attempt++
    }

    private val retry = Runnable { connect() }

    private fun later(ms: Long) {
        main.removeCallbacks(retry)
        if (on && users.isNotEmpty()) main.postDelayed(retry, ms)
    }

    private fun close(s: Status) {
        main.removeCallbacks(retry)
        letGoNow()
        socket?.close(1000, null)
        socket = null
        endAll()
        people = emptyList()
        set(s)
    }

    private fun set(s: Status) { log { "status: $status -> $s" }; status = s; changed() }

    /** Menu › Settings › Debug Log: what push-to-talk does, under one tag (adb logcat -s FieldmapVoice). */
    private fun log(message: () -> String) = DebugLog.i(TAG, message)

    private fun changed() { onChange?.invoke() }

    /* ---------- what the server says ---------- */

    private fun heard(e: VoiceEvent) {
        when (e) {
            is VoiceEvent.Welcome -> {
                if (e.version != VoiceJson.VERSION) return closeFor(Status.UPDATE)
                attempt = 0
                maxTalk = e.maxTalk
                people = e.people
                set(Status.READY)
                fetchClips()
            }
            is VoiceEvent.People -> { people = e.people; changed() }
            is VoiceEvent.Granted -> granted(e)
            is VoiceEvent.Denied -> {
                log { "denied: ${e.reason}" }
                talk = Talk.IDLE
                note = e.text.ifEmpty { "Not possible now." }
                tone(ToneGenerator.TONE_PROP_NACK, 300)
                changed()
            }
            is VoiceEvent.Ended -> {
                log { "ended: ${e.reason}, ${e.ms} ms, kept ${e.kept}" }
                stopMic()
                talk = Talk.IDLE
                note = VoiceJson.endedText(e.reason, maxTalk)
                changed()
            }
            is VoiceEvent.Start, is VoiceEvent.End -> {
                hearing = synchronized(speakers) { streams.playing }
                // Heard as it is said: its recording is not new.
                hearing?.let { markHeard(it.id) }
                changed()
            }
            is VoiceEvent.Kept -> { clips = (listOf(e.clip) + clips.filter { it.id != e.clip.id }).take(MAX_CLIPS); changed() }
            VoiceEvent.Other -> {}
        }
    }

    /** A voice started or ended: its speaker, and the one that plays (a voice to this device mutes one to everybody). */
    private fun streamChanged(e: VoiceEvent) = synchronized(speakers) {
        when (e) {
            is VoiceEvent.Start -> {
                streams.start(e)
                for ((n, s) in speakers.toMap()) if (!streams.plays(n)) { s.stop(); speakers.remove(n) }
                if (streams.plays(e.stream) && e.stream !in speakers) speakers[e.stream] = Speaker()
            }
            is VoiceEvent.End -> {
                streams.end(e.stream)
                speakers.remove(e.stream)?.finish()
                // The one to everybody, muted until now, is heard from here on.
                streams.playing?.let { p -> if (p.stream !in speakers) speakers[p.stream] = Speaker() }
            }
            else -> {}
        }
    }

    private fun closeFor(s: Status) {
        socket?.close(1000, null)
        socket = null
        endAll()
        set(s)
    }

    private fun endAll() {
        stopMic()
        talk = Talk.IDLE
        synchronized(speakers) {
            speakers.values.forEach { it.stop() }
            speakers.clear()
            streams.clear()
        }
        hearing = null
    }

    /* ---------- talking ---------- */

    /** The button is pressed. False, with `note` saying why, when talking is not possible now. */
    fun press(): Boolean {
        letGo = false
        when {
            status != Status.READY -> note = "Push-to-Talk is not connected."
            !Codec.canTalk -> note = "This device can only listen: talking needs Android 10 or newer."
            !targetHere() -> note = "${targetName()} is not connected."
            talk != Talk.IDLE -> return true
            else -> {
                log { "press: asking to talk to ${if (target == TEAM) "the team" else "one person"}" }
                note = null
                talk = Talk.ASKING
                socket?.send(VoiceJson.talk(target))
                changed()
                return true
            }
        }
        log { "press: refused here (${note})" }
        changed()
        return false
    }

    /** The button is let go. */
    fun letGo() {
        log { "letGo: while $talk" }
        when (talk) {
            Talk.ASKING -> letGo = true
            Talk.TALKING -> { stopMic(); socket?.send(VoiceJson.release()) }
            Talk.IDLE -> {}
        }
    }

    private fun letGoNow() { if (talk != Talk.IDLE) letGo() }

    private fun granted(e: VoiceEvent.Granted) {
        log { "granted${if (talk != Talk.ASKING || letGo) ", but already let go: released" else ""}" }
        if (talk != Talk.ASKING || letGo) { socket?.send(VoiceJson.release()); return }
        val ws = socket ?: return
        val m = Mic { packet -> ws.send(packet.toByteString()) }
        if (!m.start()) {
            ws.send(VoiceJson.release())
            talk = Talk.IDLE
            note = "The microphone could not be used."
            return changed()
        }
        mic = m
        talk = Talk.TALKING
        talkingSince = android.os.SystemClock.elapsedRealtime()
        maxTalk = e.maxTalk
        // The talk permit: speak after the beep.
        tone(ToneGenerator.TONE_PROP_BEEP, 120)
        main.removeCallbacks(timeUp)
        main.postDelayed(timeUp, e.maxTalk * 1000L)
        changed()
    }

    private val timeUp = Runnable { if (talk == Talk.TALKING) letGo() }

    private fun stopMic() {
        main.removeCallbacks(timeUp)
        mic?.stop()
        mic = null
    }

    private fun tone(kind: Int, ms: Int) {
        try {
            val t = tones ?: ToneGenerator(AudioManager.STREAM_MUSIC, 70).also { tones = it }
            t.startTone(kind, ms)
        } catch (e: Exception) { /* no tone, no harm */ }
    }

    /* ---------- recordings ---------- */

    /** The recordings again from the server (all that concern this device and are still kept). */
    fun fetchClips() {
        val at = base ?: return
        scope.launch {
            val answer = ShareClient.get(at + "clips?for=" + prefs.uid)
            val got = if (answer.code == 200) VoiceJson.clips(answer.body) else null
            if (got != null) {
                clips = got.clips.sortedByDescending { it.seq }.take(MAX_CLIPS)
                // Only those the server still keeps are remembered as heard.
                if (heard.retainAll(got.clips.map { it.id }.toSet())) own.edit { putStringSet("heard", heard.toSet()) }
                changed()
            }
        }
    }

    /** Plays a recording, or stops the one playing. */
    fun play(clip: Clip) {
        val was = playingClip
        stopClip()
        if (was == clip.id) return
        val at = base ?: return
        markHeard(clip.id)
        playingClip = clip.id
        changed()
        scope.launch {
            val file = File(context.cacheDir, "ptt/${clip.id}.ogg")
            val ok = file.isFile || withContext(Dispatchers.IO) {
                try {
                    Http.call(at + "clips/" + clip.id, 15_000).use { r ->
                        if (!r.isSuccessful) return@use false
                        file.parentFile?.mkdirs()
                        val part = File(file.path + ".part")
                        part.outputStream().use { out -> r.body?.byteStream()?.copyTo(out) }
                        part.renameTo(file)
                    }
                } catch (e: Exception) { false }
            }
            if (playingClip != clip.id) return@launch
            if (!ok) { playingClip = null; note = "The recording could not be loaded. It may be gone from the server."; return@launch changed() }
            try {
                player = MediaPlayer().apply {
                    setDataSource(file.path)
                    setOnCompletionListener { stopClip() }
                    prepare()
                    start()
                }
            } catch (e: Exception) { stopClip() }
        }
    }

    fun stopClip() {
        player?.let { try { it.stop() } catch (e: Exception) {}; it.release() }
        player = null
        if (playingClip != null) { playingClip = null; changed() }
    }

    private const val TAG = "FieldmapVoice"
    const val SCREEN = "screen"
    const val SERVICE = "service"
    private const val MAX_WAIT_MS = 60_000L
    /** While the server has push-to-talk switched off: asked again this often. */
    private const val OFF_CHECK_MS = 300_000L
    private const val MAX_CLIPS = 100
}
