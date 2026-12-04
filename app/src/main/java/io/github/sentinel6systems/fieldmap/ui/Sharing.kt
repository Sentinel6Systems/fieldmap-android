package io.github.sentinel6systems.fieldmap.ui

import android.os.SystemClock
import io.github.sentinel6systems.fieldmap.data.Marker
import io.github.sentinel6systems.fieldmap.mesh.MeshMarkerChange
import io.github.sentinel6systems.fieldmap.mesh.MeshRadio
import io.github.sentinel6systems.fieldmap.mesh.MeshShare
import io.github.sentinel6systems.fieldmap.server.Http
import io.github.sentinel6systems.fieldmap.server.Route
import io.github.sentinel6systems.fieldmap.share.Ageing
import io.github.sentinel6systems.fieldmap.share.Answer
import io.github.sentinel6systems.fieldmap.share.Peer
import io.github.sentinel6systems.fieldmap.share.Pending
import io.github.sentinel6systems.fieldmap.share.ShareClient
import io.github.sentinel6systems.fieldmap.share.ShareInfo
import io.github.sentinel6systems.fieldmap.share.ShareJson
import io.github.sentinel6systems.fieldmap.share.ShareLine
import io.github.sentinel6systems.fieldmap.share.ShareMerge
import io.github.sentinel6systems.fieldmap.share.Messaging
import io.github.sentinel6systems.fieldmap.share.ShareService
import io.github.sentinel6systems.fieldmap.share.ShareState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONException
import org.json.JSONObject

/**
 * Live sharing while the app is open: one round at the box's pace. A round sends this phone's
 * position (only while the person has that switched on), asks who else is there and which
 * shared markers changed, and sends the marker changes made here. Out of reach it does
 * nothing; what is waiting goes out when the box answers again.
 *
 * With the app in the background its rounds stop. The position is then kept shared by
 * share/ShareService.kt, which only sends; the two go by the same ShareLine.
 */
class Sharing(private val a: MainActivity) {
    /** What the server said about sharing. */
    enum class Box { UNKNOWN, NONE, OFF, ON }

    var box = Box.UNKNOWN
        private set
    // Where the box answers, its pace, and when the position last got through: the background service goes by them too.
    var info: ShareInfo
        get() = ShareLine.info
        private set(v) { ShareLine.info = v }
    private var base: String?
        get() = ShareLine.base
        set(v) { ShareLine.base = v }
    private var sentAt: Long
        get() = ShareLine.sentAt
        set(v) { ShareLine.sentAt = v }

    private var asked = 0L                      // when the box was last asked what it offers
    private var rev: Long? = null               // the marker changes this phone has seen
    private var peers: List<Peer> = emptyList()
    private var peersAt = 0L
    private var busy = false
    private var nextAt = 0L
    private var editedInRound = false
    private var leaveAfter = false
    private var saidOff = false
    private var drawn = ""
    private var said = ""

    private fun now() = SystemClock.elapsedRealtime()

    /** The person has switched sharing their position on. */
    val on get() = a.prefs.shareOn

    /** This phone's position is reaching the box now. */
    val live get() = on && a.reachable && sentAt != 0L && now() - sentAt < 3000L * info.interval + 5000

    /**
     * The other phones, each with its age as of now; the ones that are too old are left out.
     * Heard through the server and over the mesh radio: one entry for each, the latest.
     */
    fun others(): List<Peer> {
        val waited = ((now() - peersAt) / 1000).toInt()
        val all = peers.map { it.copy(age = it.age + waited) } + MeshShare.others()
        return all.filter { it.uid != a.prefs.uid && look(it) != Ageing.Look.GONE }
            .groupBy { it.uid }.map { (_, same) -> same.minBy { it.age } }
    }

    /** How a position ages: by the server's pace, or by the slower mesh pace when it came over the radio. */
    fun pace(p: Peer): Pair<Int, Int> = if (p.mesh) MeshShare.pace() else info.interval to info.stale

    fun look(p: Peer): Ageing.Look = pace(p).let { (interval, stale) -> Ageing.look(p.age, interval, stale, p.still) }

    fun opacity(p: Peer): Float = pace(p).let { (interval, stale) -> Ageing.opacity(p.age, interval, stale, p.still) }

    fun other(uid: String): Peer? = others().firstOrNull { it.uid == uid }

    /* ---------- what the person does ---------- */

    fun switchOn(name: String) {
        a.prefs.shareName = ShareJson.name(name)
        a.prefs.shareOn = true
        leaveAfter = false
        nextAt = 0
        a.shareChanged()
    }

    /** Stops sending, and takes this phone's position off the box at once. */
    fun switchOff() {
        a.prefs.shareOn = false
        MeshShare.reset()
        // The background service goes on (messages, the mesh radio), without the location.
        ShareService.start(a)
        if (busy) leaveAfter = true else leave()
        a.shareChanged()
    }

    /** The app is being closed for good. */
    fun closing() {
        if (!ShareService.close() && on) leave()
    }

    private fun leave() {
        leaveAfter = false
        val to = base
        if (to != null && sentAt != 0L) ShareClient.send(to + "leave", ShareJson.leave(a.prefs.uid))
        sentAt = 0
    }

    /** Another server from now on: what was shared with the old one stays here, as this phone's own. */
    fun serverChanged() {
        if (on) leave()
        a.markers.replaceAll(a.markers.markers.map { if (it.shared) it.copy(shared = false, updated = "", by = "") else it })
        // The same for the range cards: a shared card stays here as this phone's own.
        a.rangeCard.serverChanged()
        // The old server's shapes go with it; those this phone made stay, as its own.
        a.shapes.serverChanged(a.prefs.uid)
        a.prefs.pending = Pending()
        box = Box.UNKNOWN
        base = null
        rev = null
        peers = emptyList()
        saidOff = false
        nextAt = 0
        a.peersChanged()
    }

    /** A shared marker was changed here: when, by whom, and the box is to hear of it. */
    fun edited(m: Marker): Marker {
        val p = a.prefs.pending
        a.prefs.pending = p.copy(put = p.put + m.id, deleted = p.deleted - m.id)
        soon()
        return m.copy(shared = true, updated = ShareJson.time(System.currentTimeMillis()), by = a.prefs.uid).also(MeshShare::markerChanged)
    }

    /** A shared shape was changed or shared here: the box is to hear of it. */
    fun shapeEdited(id: String) {
        val p = a.prefs.pending
        a.prefs.pending = p.copy(put = p.put + id, deleted = p.deleted - id)
        soon()
    }

    /** A shared marker was deleted here, or taken back to this phone alone: it goes from the box. */
    fun removed(id: String) {
        val p = a.prefs.pending
        a.prefs.pending = p.copy(put = p.put - id, deleted = p.deleted + (id to ShareJson.time(System.currentTimeMillis())))
        soon()
        MeshShare.markerDeleted(id)
    }

    /**
     * A shared marker changed over the mesh. The last change wins, as with the server; when it
     * wins here, the server is told too (so that the devices on the server have it as well).
     */
    fun fromMesh(heard: MeshMarkerChange) {
        val before = a.markers.item(heard.id)
        // The mesh does not carry groups: a marker keeps the one it has here. A range card's item changed by an
        // app from before range cards comes without its card: it keeps the one it has here too.
        val change = if (before != null && heard.marker != null) heard.copy(marker = heard.marker.copy(group = before.group, card = heard.marker.card ?: before.card)) else heard
        val state = ShareState(0, false, emptyList(), listOfNotNull(change.marker), if (change.marker == null) listOf(change.id) else emptyList())
        // Over the mesh a change can come late, or again: one that is not newer than what is here changes nothing.
        if (before != null && before.shared && ShareJson.millis(before.updated) >= ShareJson.millis(change.at)) return
        // A plain marker for an arrow (an arrow for a route) comes from an app that does not know them: ours stays.
        if (before != null && change.marker != null && before.rank > change.marker.rank) return
        val merged = ShareMerge.merge(a.markers.all, state, a.prefs.pending)
        val after = merged.markers.firstOrNull { it.id == change.id }
        var pending = merged.pending
        if (change.marker != null && after == change.marker) pending = pending.copy(put = pending.put + change.id, deleted = pending.deleted - change.id)
        if (change.marker == null && before?.shared == true && after == null) pending = pending.copy(deleted = pending.deleted + (change.id to change.at))
        a.prefs.pending = withShapes(pending)
        a.sharedMarkers(merged.markers)
        if (pending.put.isNotEmpty() || pending.deleted.isNotEmpty()) soon()
    }

    /** The merge of markers knows no shapes: a shape still to be sent stays so. */
    private fun withShapes(p: Pending) = p.copy(put = p.put + a.prefs.pending.put.filter { a.markers.item(it) == null && a.shapes.get(it) != null })

    /** Still to be sent to the box. */
    fun waiting(id: String) = id in a.prefs.pending.put

    // A name is typed letter by letter: the box hears of it when the typing has stopped.
    private fun soon() {
        if (busy) editedInRound = true else nextAt = now() + EDIT_WAIT_MS
    }

    /* ---------- the rounds ---------- */

    /** Once a second while the app is on the screen. */
    fun tick() {
        // Positions grow older between answers, and with no answers at all.
        val look = others().joinToString { "${it.uid}:${(opacity(it) * 10).toInt()}" }
        if (look != drawn) { drawn = look; a.peersChanged() }
        val words = summary() + live
        if (words != said) { said = words; a.shareChanged() }
        if (!a.reachable || box != Box.ON || !info.messages) Messaging.serverBase = null
        if (a.prefs.server == null || !a.reachable || busy || now() < nextAt) return
        busy = true
        editedInRound = false
        a.scope.launch {
            val wait = try { round() } catch (e: CancellationException) { throw e } catch (e: Exception) { info.interval * 1000L }
            busy = false
            if (leaveAfter) leave()
            nextAt = now() + if (editedInRound) minOf(wait, EDIT_WAIT_MS) else wait
        }
    }

    /** One round. Returns how long to wait before the next, in ms. */
    private suspend fun round(): Long {
        val home = a.prefs.server ?: return IDLE_MS
        if (box != Box.ON || now() - asked > ASK_AGAIN_MS) {
            ask(home)
            if (box != Box.ON) return when (box) { Box.NONE -> NONE_MS; Box.OFF -> OFF_MS; else -> IDLE_MS }
        }
        val to = base ?: return IDLE_MS
        val every = info.interval * 1000L

        if (on) a.fix()?.takeIf { System.currentTimeMillis() - it.time < info.stale * 1000L }?.let { fix ->
            val r = ShareClient.post(to + "position", ShareJson.position(a.prefs.uid, a.prefs.shareName, fix))
            if (r.code == 204 || r.code == 200) sentAt = now() else trouble(r)?.let { return it }
        }

        val r = ShareClient.get(to + "state" + (rev?.let { "?since=$it" } ?: ""))
        if (r.code != 200) return trouble(r) ?: every
        val state = ShareJson.state(r.body) ?: return every
        if (home != a.prefs.server || box != Box.ON) return 0      // another server was set meanwhile
        take(state)
        // Messages ride on the same round: what came (asked only when the server's message seq moved), and what waits to go.
        Messaging.serverPeers = peers.map { it.uid }.toSet()
        Messaging.serverBase = to.takeIf { info.messages }
        if (info.messages) {
            if (Messaging.moved(to, state.messageSeq)) Messaging.fetch(to)
            Messaging.push()
        }
        return push(to) ?: every
    }

    /** Asks the server what it offers. */
    private suspend fun ask(home: String) {
        asked = now()
        // From outside only the home address itself is carried to the box.
        val places = ShareClient.bases(home).let { if (Http.route == Route.REMOTE) it.take(1) else it }
        var answered = false
        for (place in places) {
            val r = ShareClient.get(place + "info")
            if (home != a.prefs.server) return
            val said = if (r.code == 200 || r.code == 503) ShareJson.info(r.body) else null
            when {
                r.code == 200 && said != null && said.enabled -> {
                    info = said; base = place; saidOff = false; box = Box.ON
                    MeshRadio.setEnabled(ShareJson.meshEnabled(true, said))
                    takeMesh(home, place, said.mesh)
                    return
                }
                (r.code == 200 && said != null) || r.code == 503 -> { base = place; switchedOff(); MeshRadio.setEnabled(ShareJson.meshEnabled(false, said)); return }
                r.code == 401 || r.code == 403 -> { a.probe(); box = Box.UNKNOWN; return }
                r.code != null -> answered = true
            }
        }
        // A server that answers but knows nothing of sharing has none; no answer at all says nothing.
        box = if (answered) Box.NONE else Box.UNKNOWN
        if (box == Box.NONE) peers = emptyList()
        // A server without sharing has no mesh radio either; one that could not be asked changes nothing.
        MeshRadio.setEnabled(ShareJson.meshEnabled(if (answered) false else null, null))
    }

    /**
     * Takes the server's mesh radio channel when it is new to this device (another rev). A
     * channel that cannot be had now is asked for again at the next look; the one kept stays
     * until then, for use off the grid.
     */
    private suspend fun takeMesh(home: String, place: String, rev: String) {
        if (rev.isEmpty() || a.prefs.meshChannel?.rev == rev) return
        val r = ShareClient.get(place + "mesh")
        val channel = if (r.code == 200) ShareJson.mesh(r.body) else null
        if (channel != null && home == a.prefs.server) {
            a.prefs.meshChannel = channel
            MeshRadio.channelChanged()
        }
    }

    private fun switchedOff() {
        box = Box.OFF
        peers = emptyList()
        sentAt = 0
        rev = null
        if (!saidOff && (on || !a.prefs.pending.empty)) a.toast("Location sharing and messages are disabled on the server. To enable them, open Admin > Devices on the server (step 2).")
        saidOff = true
    }

    /** An answer that was not the hoped-for one. Returns how long to wait, or null to carry on with the round. */
    private fun trouble(r: Answer): Long? = when (r.code) {
        null -> info.interval * 1000L                                   // out of reach: quietly, until it answers again
        503 -> { switchedOff(); OFF_MS }                                // switched off on the box: no faster than once a minute
        401, 403 -> { a.probe(); IDLE_MS }                              // the gateway: the probe says what it means
        404 -> { box = Box.UNKNOWN; OFF_MS }
        429 -> maxOf(2000L * info.interval, 10_000L)
        else -> null
    }

    private fun take(state: ShareState) {
        val since = rev
        // A count that went backwards: the box started over. Ask for everything the next time.
        rev = if (!state.full && since != null && state.rev < since) null else state.rev
        peers = state.positions.filter { it.uid != a.prefs.uid }
        peersAt = now()
        a.peersChanged()
        if (state.full || state.markers.isNotEmpty() || state.removed.isNotEmpty() || state.shapes.isNotEmpty()) {
            // The shapes first: they and the routes that avoid them are drawn again with the markers.
            a.shapes.take(state, a.prefs.pending)
            val merged = ShareMerge.merge(a.markers.all, state, a.prefs.pending)
            a.prefs.pending = withShapes(merged.pending)
            a.sharedMarkers(merged.markers)
        }
    }

    /** Sends what was changed here. Returns how long to wait when the box stopped answering, else null. */
    private suspend fun push(to: String): Long? {
        if (a.prefs.pending.empty) return null
        try { return send(to) } finally { a.shareChanged() }
    }

    private suspend fun send(to: String): Long? {
        for (id in a.prefs.pending.put) {
            // A shared shape changed or shared here: its feature as the server keeps it.
            val shape = if (a.markers.item(id) == null) a.shapes.get(id)?.takeIf { it.shared && it.feature.isNotEmpty() } else null
            if (shape != null) {
                val r = ShareClient.put(to + "markers/" + id, shape.feature)
                val p = a.prefs.pending
                when (r.code) {
                    200 -> if (a.shapes.get(id)?.feature == shape.feature) a.prefs.pending = p.copy(put = p.put - id)
                    // Refused as it is, or the box is full: it stays on this phone only.
                    400, 413, 507 -> {
                        a.prefs.pending = p.copy(put = p.put - id)
                        a.shapes.get(id)?.let { a.shapes.update(id, it.copy(shared = false, feature = "", updated = "", by = "")) }
                        a.toast("The server did not take ${shape.label.ifEmpty { "the shape" }}. It stays on this device only.")
                    }
                    else -> return trouble(r) ?: info.interval * 1000L
                }
                continue
            }
            val m = a.markers.item(id)?.takeIf { it.shared }
            val r = if (m != null) ShareClient.put(to + "markers/" + id, ShareJson.marker(m)) else null
            val p = a.prefs.pending
            when {
                m == null || r == null -> a.prefs.pending = p.copy(put = p.put - id)
                // Changed again while it travelled: the newer one goes the next time.
                r.code == 200 -> if (a.markers.item(id)?.updated == m.updated) a.prefs.pending = p.copy(put = p.put - id)
                // Refused as it is, or the box is full: asking again would change nothing.
                r.code == 400 || r.code == 413 || r.code == 507 -> {
                    a.prefs.pending = p.copy(put = p.put - id)
                    a.sharedMarkers(a.markers.all.map { if (it.id == id) it.copy(shared = false, updated = "", by = "") else it })
                    val why = try { JSONObject(r.body).optString("error") } catch (e: JSONException) { "" }
                    a.toast(if (m.isRoute && r.code == 400 && (why.contains("Point") || why.contains("arrow", ignoreCase = true)))
                        "This server cannot share routes yet: update the server (git pull, then its installer). ${m.label.ifEmpty { "The route" }} stays on this device only."
                    else if (m.isArrow && r.code == 400 && why.contains("Point"))
                        "This server cannot share arrows yet: update the server (git pull, then its installer). ${m.label.ifEmpty { "The arrow" }} stays on this device only."
                    else "The server rejected the marker ${m.label.ifEmpty { "Unnamed" }}. It stays on this device only." + if (why.isEmpty()) "" else " Server: $why")
                }
                else -> return trouble(r) ?: info.interval * 1000L
            }
        }
        for (id in a.prefs.pending.deleted.keys) {
            val r = ShareClient.delete(to + "markers/" + id)
            val p = a.prefs.pending
            when (r.code) {
                200, 204, 400, 404 -> a.prefs.pending = p.copy(deleted = p.deleted - id)     // gone, or never there
                else -> return trouble(r) ?: info.interval * 1000L
            }
        }
        return null
    }

    /* ---------- in words ---------- */

    /** One line for the Menu. */
    fun summary(): String {
        val mine = "My location: " + if (on) "On" else "Off"
        return when {
            a.prefs.server == null -> "No Server"
            box == Box.NONE -> "Not supported by the server"
            box == Box.OFF -> "Disabled on the server"
            !a.reachable -> "$mine · " + MeshShare.others().size.let { n -> if (n == 0) "Offline" else "Offline · $n on the mesh" }
            box == Box.UNKNOWN -> mine
            else -> "$mine · " + others().size.let { n -> if (n == 0) "No other devices" else if (n == 1) "1 other device" else "$n other devices" }
        }
    }

    /** What sharing is and how it stands with this box. */
    fun about(): String = when {
        a.prefs.server == null -> "Location sharing works through a Fieldmap server. First, connect to a server in Menu › Server."
        box == Box.NONE -> "This server does not support location sharing."
        box == Box.OFF -> "Location sharing and messages are disabled on the server. To enable them, open Admin > Devices on the server in a browser (step 2)."
        !a.reachable -> "No connection to the server. Shared markers are still available, and your changes sync when the connection returns."
        else -> "Devices on this server can see each other's locations and share markers."
    }

    /** How it stands with this phone's own position, while sharing it is on. */
    fun mine(): String = when {
        box == Box.NONE || box == Box.OFF -> "On. The server isn't accepting locations right now."
        !a.reachable && MeshShare.sending -> "On. No connection to the server. Sending over the mesh radio as ${a.prefs.shareName}."
        !a.reachable -> "On. No connection to the server."
        live -> "On. Others see you as ${a.prefs.shareName}."
        a.fix() == null -> "On. Acquiring GPS…"
        else -> "On. Sending your first location to the server…"
    }

    private companion object {
        const val IDLE_MS = 15_000L
        /** Sharing switched off on the box: ask again no faster than this. */
        const val OFF_MS = 60_000L
        /** A server without sharing is asked again seldom. */
        const val NONE_MS = 600_000L
        /** How often a box that has sharing is asked again for its pace. */
        const val ASK_AGAIN_MS = 300_000L
        /** How long after the last change to a marker it is sent. */
        const val EDIT_WAIT_MS = 2000L
    }
}
