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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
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
    /** ASKING: for the floor; TALKING: on the air; RECORDING: without a connection, to send whole later. */
    enum class Talk { IDLE, ASKING, TALKING, RECORDING }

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
    private var mic: Microphone? = null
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

    /** Comms › Push-to-Talk › Voice Quality: what this device talks with. */
    var quality: VoiceQuality
        get() = VoiceQuality.entries.firstOrNull { it.name == own.getString("quality.c2", null) } ?: VoiceQuality.DEFAULT
        set(v) { own.edit { putString("quality.c2", v.name) }; changed() }

    /** The codecs the server takes (from its welcome): Opus only from a server that does not say. */
    var serverCodecs: Set<VoiceCodec> = setOf(VoiceCodec.OPUS)
        private set

    /** What a talk goes with now: the Voice Quality chosen, when this app and the server have it; otherwise Opus. */
    val codec: VoiceCodec get() = quality.codec.takeIf { it == VoiceCodec.OPUS || (Codec2.available && it in serverCodecs) } ?: VoiceCodec.OPUS

    /** This device can talk with `codec`: Codec 2 everywhere, Opus from Android 10 (Android's encoder). */
    fun canTalk(codec: VoiceCodec = this.codec): Boolean = if (codec == VoiceCodec.OPUS) Codec.canTalk else Codec2.available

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
            status == Status.READY && waiting > 0 -> send()
            else -> log { "kick: nothing to do (status $status, socket ${socket != null}, route $route, now ${Http.route})" }
        }
    }

    /** The Display Name changed: connected again, so that the server and the others have the new one. */
    fun nameChanged() {
        if (!::context.isInitialized || !on || users.isEmpty()) return
        if (talk != Talk.IDLE) return                 // after this talk: the next connection says it
        close(Status.CHECKING)
        attempt = 0
        connect()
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
        // Switched off, or out of view: a talk let go just now is the server's to end; nothing goes on recording.
        if (talk != Talk.RECORDING) { rec = null; talk = Talk.IDLE }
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
                serverCodecs = e.codecs
                set(Status.READY)
                fetchClips()
                // Talks recorded while there was no connection go now.
                send()
            }
            is VoiceEvent.People -> { people = e.people; changed() }
            is VoiceEvent.Granted -> granted(e)
            is VoiceEvent.Denied -> {
                log { "denied: ${e.reason}" }
                // The floor is taken: what was said while asking is not sent.
                stopMic()
                rec = null
                talk = Talk.IDLE
                note = e.text.ifEmpty { "Not possible now." }
                tone(ToneGenerator.TONE_PROP_NACK, 300)
                changed()
            }
            is VoiceEvent.Ended -> ended(e)
            is VoiceEvent.Start, is VoiceEvent.End -> {
                hearing = synchronized(speakers) { streams.playing }
                // Heard as it is said: its recording is not new.
                hearing?.let { markHeard(it.id) }
                changed()
            }
            is VoiceEvent.Kept -> {
                // Sent whole after its live stream broke: what was heard of it live was not all of it.
                if (e.clip.uploaded && heard.remove(e.clip.id)) own.edit { putStringSet("heard", heard.toSet()) }
                clips = (listOf(e.clip) + clips.filter { it.id != e.clip.id }).take(MAX_CLIPS)
                changed()
            }
            VoiceEvent.Other -> {}
        }
    }

    /** A voice started or ended: its speaker, and the one that plays (a voice to this device mutes one to everybody). */
    private fun streamChanged(e: VoiceEvent) = synchronized(speakers) {
        when (e) {
            is VoiceEvent.Start -> {
                streams.start(e)
                for ((n, s) in speakers.toMap()) if (!streams.plays(n)) { s.stop(); speakers.remove(n) }
                if (streams.plays(e.stream) && e.stream !in speakers) speakers[e.stream] = Speaker(e.codec)
            }
            is VoiceEvent.End -> {
                streams.end(e.stream)
                speakers.remove(e.stream)?.finish()
                // The one to everybody, muted until now, is heard from here on.
                streams.playing?.let { p -> if (p.stream !in speakers) speakers[p.stream] = Speaker(p.codec) }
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

    /** The connection is gone: voices being heard end; a talk of this device goes on being recorded. */
    private fun endAll() {
        if (talk == Talk.TALKING || talk == Talk.ASKING) brokeWhileTalking()
        synchronized(speakers) {
            speakers.values.forEach { it.stop() }
            speakers.clear()
            streams.clear()
        }
        hearing = null
    }

    /* ---------- talking ---------- */

    /** The talk being recorded now (live, or kept to send later), if any. */
    private var rec: Recording? = null
    private var repack = Repacker()

    /**
     * The button is pressed. The microphone starts at once and keeps what is said:
     * - connected: the floor is asked for; what was said while waiting goes out with the beep;
     * - not connected: the talk is recorded and goes to the server, whole, when it is back.
     * False, with `note` saying why, when neither is possible.
     */
    fun press(): Boolean {
        letGo = false
        if (talk != Talk.IDLE) return true
        val offline = status != Status.READY
        when {
            !canTalk() -> note = "This device can talk once the server takes Codec 2: Opus needs Android 10 or newer."
            // Recorded to send later only while the server is merely out of reach, not switched off or unknown.
            offline && (status !in listOf(Status.OFFLINE, Status.CHECKING, Status.CONNECTING) || ShareJson.name(prefs.shareName).isEmpty()) ->
                note = "Push-to-Talk is not connected."
            !offline && !targetHere() -> note = "${targetName()} is not connected."
            else -> {
                note = null
                val r = Recording(if (offline) newId() else "", target, ShareJson.time(System.currentTimeMillis()), codec)
                if (!startMic(r)) { note = "The microphone could not be used."; changed(); return false }
                if (offline) {
                    log { "press: no connection, recording to send later" }
                    talk = Talk.RECORDING
                    talkingSince = android.os.SystemClock.elapsedRealtime()
                    main.removeCallbacks(timeUp)
                    main.postDelayed(timeUp, maxTalk * 1000L)
                    tone(ToneGenerator.TONE_PROP_ACK, 150)
                } else {
                    log { "press: asking to talk to ${if (target == TEAM) "the team" else "one person"}" }
                    talk = Talk.ASKING
                    socket?.send(VoiceJson.talk(target, r.codec))
                }
                changed()
                return true
            }
        }
        log { "press: refused here ($note)" }
        changed()
        return false
    }

    /** The button is let go. */
    fun letGo() {
        log { "letGo: while $talk" }
        when (talk) {
            Talk.ASKING -> letGo = true
            Talk.TALKING -> { stopMic(); socket?.send(VoiceJson.release()) }
            Talk.RECORDING -> { stopMic(); keep(rec); rec = null; talk = Talk.IDLE; changed() }
            Talk.IDLE -> {}
        }
    }

    private fun letGoNow() { if (talk != Talk.IDLE) letGo() }

    private fun granted(e: VoiceEvent.Granted) {
        log { "granted${if (talk != Talk.ASKING || letGo) ", but already let go: released" else ""}" }
        val r = rec
        if (talk != Talk.ASKING || letGo || r == null) {
            socket?.send(VoiceJson.release())
            // Let go before the floor came: what was said is not sent.
            if (talk == Talk.ASKING) { stopMic(); rec = null; talk = Talk.IDLE; changed() }
            return
        }
        val ws = socket ?: return
        r.id = e.id
        r.goLive { ws.send(it.toByteString()) }
        talk = Talk.TALKING
        talkingSince = android.os.SystemClock.elapsedRealtime()
        maxTalk = e.maxTalk
        // The talk permit: speak after the beep.
        tone(ToneGenerator.TONE_PROP_BEEP, 120)
        main.removeCallbacks(timeUp)
        main.postDelayed(timeUp, e.maxTalk * 1000L)
        changed()
    }

    /**
     * The server ended this device's talk. Did it get all of it? If not (the stream stalled, or it has
     * less sound than was recorded here), the talk goes to it whole, to replace its recording.
     */
    private fun ended(e: VoiceEvent.Ended) {
        log { "ended: ${e.reason}, ${e.ms} ms, kept ${e.kept}" }
        val r = rec
        stopMic()
        rec = null
        talk = Talk.IDLE
        note = VoiceJson.endedText(e.reason, maxTalk)
        if (r != null && r.id == e.id) {
            val mine = r.ms
            if (e.reason == "silence" || e.reason == "gone" || e.ms + MISSING_MS < mine) {
                log { "ended: the server has ${e.ms} of $mine ms: sending it whole" }
                keep(r)
            }
        }
        changed()
    }

    /** The connection broke while this device talked: it goes on recording, and the talk is sent whole later. */
    private fun brokeWhileTalking() {
        val r = rec ?: return
        if (talk == Talk.TALKING && mic == null) {
            // Already let go, waiting for the server's end: the talk is complete here, and goes whole.
            keep(r)
            rec = null
            talk = Talk.IDLE
            changed()
        } else if (talk == Talk.TALKING) {
            log { "the connection broke while talking: recording on, to send later" }
            r.stopLive()
            talk = Talk.RECORDING
            changed()
        } else if (talk == Talk.ASKING) {
            // Not on the air yet: it becomes a talk recorded without a connection.
            r.id = newId()
            talk = Talk.RECORDING
            changed()
        }
    }

    private val timeUp = Runnable { if (talk == Talk.TALKING || talk == Talk.RECORDING) letGo() }

    private fun startMic(r: Recording): Boolean {
        repack = Repacker()
        val pack = repack
        val send: (ByteArray) -> Unit = { socket?.send(it.toByteString()) }
        // Opus: the encoder's 20 ms packets put together into 120 ms ones. Codec 2: 480 ms messages as they come.
        val m: Microphone = if (r.codec == VoiceCodec.OPUS) Mic { frame -> for (p in pack.add(frame)) r.add(p, send) }
            else Codec2Mic(r.codec) { p -> r.add(p, send) }
        if (!m.start()) return false
        rec = r
        mic = m
        return true
    }

    /** The microphone stops; what the encoder still had goes out too. */
    private fun stopMic() {
        main.removeCallbacks(timeUp)
        val m = mic ?: return
        m.stop()
        mic = null
        val r = rec ?: return
        for (p in repack.flush()) r.add(p) { socket?.send(it.toByteString()) }
    }

    private fun tone(kind: Int, ms: Int) {
        try {
            val t = tones ?: ToneGenerator(AudioManager.STREAM_MUSIC, 70).also { tones = it }
            t.startTone(kind, ms)
        } catch (e: Exception) { /* no tone, no harm */ }
    }

    private fun newId(): String = java.util.UUID.randomUUID().toString().replace("-", "")

    /* ---------- talks sent whole (store and forward) ---------- */

    private val outbox by lazy { Outbox(File(context.filesDir, "ptt-out")) }
    private var sending = false

    /** Talks waiting to go to the server whole. */
    val waiting: Int get() = if (!::context.isInitialized) 0 else outbox.size

    private fun keep(r: Recording?) {
        if (r == null || r.ms < MIN_KEEP_MS) return
        if (r.id.isEmpty()) r.id = newId()
        outbox.save(r)
        changed()
        send()
    }

    /**
     * Sends the waiting talks, oldest first, in pieces: a piece that did not get through is sent
     * again from where the server's copy ends. Stops at the first that cannot go now; tried again
     * on the next connection.
     */
    private fun send() {
        val at = base ?: return
        if (sending || status != Status.READY) return
        sending = true
        scope.launch {
            try {
                outbox.prune()
                for (item in outbox.items()) {
                    val result = withContext(Dispatchers.IO) { upload(at, item) }
                    log { "upload: ${item.ms} ms -> $result" }
                    when (result) {
                        Upload.DONE -> { outbox.remove(item.id); changed() }
                        Upload.REFUSED -> { outbox.remove(item.id); note = "A recording was refused by the server and is not sent."; changed() }
                        Upload.OLD_SERVER -> { note = "Recordings wait: the server needs an update to take them."; changed(); break }
                        Upload.LATER -> break
                    }
                }
            } finally { sending = false }
        }
    }

    private enum class Upload { DONE, LATER, REFUSED, OLD_SERVER }

    private fun upload(at: String, item: Outbox.Item): Upload {
        val name = ShareJson.name(prefs.shareName)
        fun url(offset: Long) = at + "upload/" + item.id + "?uid=" + enc(prefs.uid) + "&name=" + enc(name) + "&to=" + enc(item.to) +
            "&time=" + enc(item.time) + "&total=" + item.bytes.size + "&offset=" + offset + "&codec=" + item.codec.wire
        try {
            var have = Http.call(at + "upload/" + item.id + "?uid=" + enc(prefs.uid), 15_000).use { r ->
                when (r.code) {
                    200 -> VoiceJson.uploaded(r.body?.string().orEmpty())?.first ?: 0L
                    404 -> 0L                   // unknown to the server (or forgotten): from the start
                    405 -> return Upload.OLD_SERVER
                    403 -> return Upload.REFUSED    // another device's id
                    // 429, 503 (too many uploads), 507 (disk full) and the rest: later.
                    else -> return Upload.LATER
                }
            }
            while (have < item.bytes.size) {
                val end = minOf(item.bytes.size.toLong(), have + CHUNK)
                val piece = item.bytes.copyOfRange(have.toInt(), end.toInt()).toRequestBody(OCTETS)
                val answer = Http.call(url(have), 20_000) { put(piece) }.use { r -> r.code to r.body?.string().orEmpty() }
                when (answer.first) {
                    200, 409 -> {
                        val (got, done) = VoiceJson.uploaded(answer.second) ?: return Upload.LATER
                        if (done) return Upload.DONE
                        if (got <= have && answer.first == 200) return Upload.LATER
                        have = got
                    }
                    404, 405 -> return Upload.OLD_SERVER
                    400, 403, 413 -> return Upload.REFUSED
                    // 429 (the gateway's limits), 503 (busy), 507 (the server's disk is full), no answer: later.
                    else -> return Upload.LATER
                }
            }
            return Upload.LATER
        } catch (e: Exception) { return Upload.LATER }
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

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
            // A recording replaced by its talker's whole copy has a new seq: the old one here is not it.
            val file = File(context.cacheDir, "ptt/${clip.id}-${clip.seq}.ogg")
            val ok = file.isFile || withContext(Dispatchers.IO) { download(at + "clips/" + clip.id, file) }
            if (playingClip != clip.id) return@launch
            if (!ok) { playingClip = null; note = "The recording could not be loaded. It may be gone from the server."; return@launch changed() }
            try {
                // Codec 2 recordings are played here: Android's player has no Codec 2.
                if (clip.codec != VoiceCodec.OPUS) {
                    val p = Codec2Player(file.readBytes()) { main.post { if (playingClip == clip.id) stopClip() } }
                    if (!p.start()) return@launch stopClip()
                    c2player = p
                    return@launch
                }
                player = MediaPlayer().apply {
                    setDataSource(file.path)
                    setOnCompletionListener { stopClip() }
                    prepare()
                    start()
                }
            } catch (e: Exception) { stopClip() }
        }
    }

    /**
     * A recording to `file`. What a broken download already got is kept (`.part`), and the next try
     * asks only for the rest (Range): on a weak link each try gets further.
     */
    private fun download(url: String, file: File): Boolean = try {
        file.parentFile?.mkdirs()
        val part = File(file.path + ".part")
        val have = if (part.isFile) part.length() else 0L
        Http.call(url, 15_000) { if (have > 0) header("Range", "bytes=$have-") }.use { r ->
            when (r.code) {
                // The rest; or all of it, from a server without Range.
                206, 200 -> {
                    java.io.FileOutputStream(part, r.code == 206).use { out -> r.body?.byteStream()?.copyTo(out) }
                    part.renameTo(file)
                }
                416 -> part.renameTo(file)          // nothing left to get
                else -> false
            }
        }
    } catch (e: Exception) { false }

    private var c2player: Codec2Player? = null

    fun stopClip() {
        player?.let { try { it.stop() } catch (e: Exception) {}; it.release() }
        player = null
        c2player?.stop()
        c2player = null
        if (playingClip != null) { playingClip = null; changed() }
    }

    private const val TAG = "FieldmapVoice"
    const val SCREEN = "screen"
    const val SERVICE = "service"
    private const val MAX_WAIT_MS = 60_000L
    /** While the server has push-to-talk switched off: asked again this often. */
    private const val OFF_CHECK_MS = 300_000L
    private const val MAX_CLIPS = 100
    /** A talk shorter than this is not kept (as the server: a button touched by mistake). */
    private const val MIN_KEEP_MS = 300
    /** The server has this much less sound than was recorded here: the talk is sent whole. */
    private const val MISSING_MS = 500
    /** Bytes of a talk sent at a time: a piece that does not get through costs little. */
    private const val CHUNK = 8192L
    private val OCTETS = "application/octet-stream".toMediaType()
}
