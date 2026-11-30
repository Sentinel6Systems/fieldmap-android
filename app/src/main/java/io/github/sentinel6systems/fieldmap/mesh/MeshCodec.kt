package io.github.sentinel6systems.fieldmap.mesh

import io.github.sentinel6systems.fieldmap.data.CardLink
import io.github.sentinel6systems.fieldmap.data.Drawings
import io.github.sentinel6systems.fieldmap.data.Marker
import io.github.sentinel6systems.fieldmap.data.Message
import io.github.sentinel6systems.fieldmap.data.MessageStatus
import io.github.sentinel6systems.fieldmap.mesh.proto.MeshCardItem
import io.github.sentinel6systems.fieldmap.mesh.proto.MeshDelivered
import io.github.sentinel6systems.fieldmap.mesh.proto.MeshMarker
import io.github.sentinel6systems.fieldmap.mesh.proto.MeshMessage
import io.github.sentinel6systems.fieldmap.mesh.proto.MeshPosition
import io.github.sentinel6systems.fieldmap.mesh.proto.MeshRoute
import io.github.sentinel6systems.fieldmap.data.PlannedRoute
import io.github.sentinel6systems.fieldmap.data.RouteType
import io.github.sentinel6systems.fieldmap.geo.Routes
import io.github.sentinel6systems.fieldmap.geo.norm360
import io.github.sentinel6systems.fieldmap.mesh.proto.MeshText
import io.github.sentinel6systems.fieldmap.share.Fix
import io.github.sentinel6systems.fieldmap.share.Peer
import io.github.sentinel6systems.fieldmap.share.ShareJson
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/** A shared marker heard over the mesh: as it is now, or deleted (`marker` null) at `at` (UTC, ISO 8601). */
data class MeshMarkerChange(val id: String, val marker: Marker?, val at: String)

/**
 * Fieldmap's messages over the mesh (app/src/main/proto/fieldmap/mesh.proto) to and from what
 * the app works with. What does not make sense is dropped, as from the server (ShareJson).
 */
object MeshCodec {
    /** The app's id in 16 bytes when it is a UUID (as the app makes it), otherwise as text. */
    fun uidBytes(uid: String): ByteString = try {
        val u = UUID.fromString(uid)
        if (u.toString() != uid.lowercase()) throw IllegalArgumentException(uid)
        ByteBuffer.allocate(16).putLong(u.mostSignificantBits).putLong(u.leastSignificantBits).array().toByteString()
    } catch (e: IllegalArgumentException) { uid.toByteArray().toByteString() }

    fun uidText(bytes: ByteString): String? {
        val text = if (bytes.size == 16) bytes.asByteBuffer().let { UUID(it.long, it.long).toString() } else bytes.utf8()
        return text.takeIf { ShareJson.ID.matches(it) }
    }

    private fun degrees(v: Double) = (v * 1e7).roundToInt()

    /** This device's position. `moving` false: sent with speed 0, so the others know it stays where it is. */
    fun position(uid: String, name: String, fix: Fix, moving: Boolean): ByteArray = MeshMessage.ADAPTER.encode(MeshMessage(position = MeshPosition(
        uid = uidBytes(uid), name = ShareJson.name(name), lat = degrees(fix.lat), lon = degrees(fix.lon),
        alt = fix.alt?.roundToInt(), acc = fix.acc?.roundToInt()?.coerceAtLeast(0), course = fix.course?.roundToInt()?.mod(360),
        speed = if (moving) fix.speed?.let { (it * 100).roundToInt().coerceAtLeast(0) } else 0, time = (fix.time / 1000).toInt(),
    )))

    /**
     * A shared marker, arrow or route as it is now. An arrow goes as `arrow`, a route as `route`,
     * which apps from before them leave alone. Null: a route that does not fit one packet.
     */
    fun marker(m: Marker): ByteArray? {
        if (m.route != null) return route(m, m.route)
        if (m.card != null) return cardItem(m, m.card)
        val body = MeshMarker(
            id = m.id, lat = degrees(m.lat), lon = degrees(m.lon), label = m.label, color = rgb(m.color),
            updated = (ShareJson.millis(m.updated) / 1000).toInt(), by_ = if (m.by.isEmpty()) ByteString.EMPTY else uidBytes(m.by),
            end_lat = m.endLat?.let(::degrees), end_lon = m.endLon?.let(::degrees),
        )
        return MeshMessage.ADAPTER.encode(if (m.isArrow) MeshMessage(arrow = body) else MeshMessage(marker = body))
    }

    /**
     * A route: without its avoided group when it would not fit, then also without its name; null
     * when even that does not fit (points far apart). The group goes first: a device on the mesh
     * alone does not know which items are in a group (the mesh does not carry groups), so it could
     * seldom avoid them anyway, while the name is what everybody sees.
     */
    private fun route(m: Marker, r: PlannedRoute): ByteArray? {
        val steps = ArrayList<Int>()
        var (lat, lon) = fine(r.points[0].first) to fine(r.points[0].second)
        for ((pLat, pLon) in r.points.drop(1)) {
            val (qLat, qLon) = fine(pLat) to fine(pLon)
            steps += qLat - lat
            steps += qLon - lon
            lat = qLat
            lon = qLon
        }
        val options = Routes.cleanOptions(r.type, r.options).sumOf { 1 shl OPTIONS.indexOf(it) }
        fun encode(label: String, avoid: String) = MeshMessage.ADAPTER.encode(MeshMessage(route = MeshRoute(
            id = m.id, label = label, color = rgb(m.color), updated = (ShareJson.millis(m.updated) / 1000).toInt(),
            by_ = if (m.by.isEmpty()) ByteString.EMPTY else uidBytes(m.by),
            lat = degrees(r.points[0].first), lon = degrees(r.points[0].second), steps = steps, mph = r.mph, type = TYPES.indexOf(r.type),
            options = options, alternative = r.alternative.takeIf { it in 1..3 } ?: 0, avoid = avoid,
        )))
        return listOf(m.label to r.avoid, m.label to "", "" to "").firstNotNullOfOrNull { (label, avoid) -> encode(label, avoid).takeIf { it.size <= MAX_PAYLOAD } }
    }

    /**
     * A range card's item (Marker.card) as `card_item`, which apps from before it skip. Never more than one
     * packet: its name is cut, letter by letter, until it fits (a name of many emoji); null when even no name does not fit.
     */
    private fun cardItem(m: Marker, c: CardLink): ByteArray? {
        fun tenths(v: Double?) = v?.let { Math.round(norm360(it) * 10).toInt() % 3600 }
        fun encode(label: String) = MeshMessage.ADAPTER.encode(MeshMessage(card_item = MeshCardItem(
            id = uidBytes(m.id), card = uidBytes(c.card), lat = degrees(m.lat), lon = degrees(m.lon), label = label, color = rgb(m.color),
            updated = (ShareJson.millis(m.updated) / 1000).toInt(), by_ = if (m.by.isEmpty()) ByteString.EMPTY else uidBytes(m.by),
            number = c.number, measured = c.measured?.let { Math.round(it * 10).toInt().coerceAtLeast(1) }, located = c.located,
            left = tenths(c.left), right = tenths(c.right), facing = tenths(c.facing),
            wind_speed = Math.round(c.windSpeed * 100).toInt().coerceAtLeast(0), wind_from = Math.round(norm360(c.windFrom)).toInt() % 360,
            last_number = c.lastNumber,
        )))
        var label = m.label
        while (true) {
            encode(label).takeIf { it.size <= MAX_PAYLOAD }?.let { return it }
            if (label.isEmpty()) return null
            // One letter less, never half of an emoji.
            label = label.dropLast(if (label.length >= 2 && label[label.length - 1].isLowSurrogate()) 2 else 1)
        }
    }

    /** A range card's item heard over the mesh. */
    fun change(i: MeshCardItem): MeshMarkerChange? {
        val id = uidText(i.id) ?: return null
        val card = uidText(i.card) ?: return null
        val lat = i.lat / 1e7
        val lon = i.lon / 1e7
        if (abs(lat) > 90 || abs(lon) > 180) return null
        val at = ShareJson.time((i.updated.toLong() and 0xffffffffL) * 1000)
        fun bearing(v: Int?) = v?.takeIf { it in 0 until 3600 }?.div(10.0)
        val link = CardLink(card, i.number.coerceIn(0, 9999), i.measured?.takeIf { it > 0 }?.div(10.0), i.located,
            bearing(i.left), bearing(i.right), bearing(i.facing), (i.wind_speed / 100.0).coerceIn(0.0, 100.0), Math.floorMod(i.wind_from, 360).toDouble(),
            i.last_number.coerceIn(0, 9999))
        return MeshMarkerChange(id, Marker(id, lat, lon, i.label.filterNot { it.isISOControl() }.trim().take(Drawings.MAX_LABEL),
            "#%06x".format(i.color and 0xffffff), shared = true, updated = at, by = uidText(i.by_).orEmpty(), card = link), at)
    }

    /** A route's type as a number on the mesh: its place here (a number not known here: straight). */
    private val TYPES = listOf(RouteType.STRAIGHT, RouteType.DRIVING, RouteType.WALKING, RouteType.BICYCLE)

    /** A route's options on the mesh: bit n is the option at place n here. */
    private val OPTIONS = listOf("avoid-highways", "dirt-tracks", "avoid-towns", "fuel-saver", "avoid-steps", "avoid-wet", "easy", "hard", "any-road")

    /** Degrees * 1e5, as a route's steps count them. */
    private fun fine(v: Double) = Math.round(v * 1e5).toInt()

    /** A shared marker deleted (or taken back) at `atMs`. */
    fun deleted(id: String, atMs: Long, by: String): ByteArray = MeshMessage.ADAPTER.encode(MeshMessage(marker = MeshMarker(
        id = id, updated = (atMs / 1000).toInt(), by_ = uidBytes(by), deleted = true,
    )))

    fun decode(bytes: ByteArray): MeshMessage? = try { MeshMessage.ADAPTER.decode(bytes) } catch (e: Exception) { null }

    /** Another device's position, `age` seconds old when it was heard. */
    fun peer(p: MeshPosition, nowMs: Long): Peer? {
        val uid = uidText(p.uid) ?: return null
        val lat = p.lat / 1e7
        val lon = p.lon / 1e7
        if (abs(lat) > 90 || abs(lon) > 180 || (p.lat == 0 && p.lon == 0)) return null
        // The sender's clock against this one: a little apart is normal, a lot is a wrong clock.
        val age = (nowMs / 1000 - (p.time.toLong() and 0xffffffffL)).takeIf { it in 0..3600 }?.toInt() ?: 0
        return Peer(uid, ShareJson.name(p.name).ifEmpty { "?" }, lat, lon, p.alt?.toDouble(), p.acc?.toDouble(), p.course?.toDouble(),
            p.speed?.let { it / 100.0 }, age, mesh = true)
    }

    fun change(m: MeshMarker): MeshMarkerChange? {
        if (!ShareJson.ID.matches(m.id)) return null
        val at = ShareJson.time((m.updated.toLong() and 0xffffffffL) * 1000)
        if (m.deleted) return MeshMarkerChange(m.id, null, at)
        val lat = m.lat / 1e7
        val lon = m.lon / 1e7
        if (abs(lat) > 90 || abs(lon) > 180) return null
        val by = uidText(m.by_).orEmpty()
        val endLat = m.end_lat?.div(1e7)
        val endLon = m.end_lon?.div(1e7)
        val arrow = endLat != null && endLon != null && abs(endLat) <= 90 && abs(endLon) <= 180
        return MeshMarkerChange(m.id, Marker(m.id, lat, lon, m.label.filterNot { it.isISOControl() }.trim().take(Drawings.MAX_LABEL),
            "#%06x".format(m.color and 0xffffff), shared = true, updated = at, by = by,
            endLat = endLat.takeIf { arrow }, endLon = endLon.takeIf { arrow }), at)
    }

    /** A shared route heard over the mesh; its points as the sender had them (to about 1 m). */
    fun change(r: MeshRoute): MeshMarkerChange? {
        if (!ShareJson.ID.matches(r.id) || r.steps.size % 2 != 0) return null
        val points = ArrayList<Pair<Double, Double>>()
        points += r.lat / 1e7 to r.lon / 1e7
        var lat = Math.round(r.lat / 100.0)
        var lon = Math.round(r.lon / 100.0)
        for (i in r.steps.indices step 2) {
            lat += r.steps[i]
            lon += r.steps[i + 1]
            points += lat / 1e5 to lon / 1e5
        }
        if (points.size !in 2..Drawings.MAX_ROUTE_POINTS || points.any { abs(it.first) > 90 || abs(it.second) > 180 }) return null
        val at = ShareJson.time((r.updated.toLong() and 0xffffffffL) * 1000)
        val mph = r.mph.takeIf { it in Routes.SPEEDS } ?: Routes.DEFAULT_MPH
        val type = TYPES.getOrNull(r.type) ?: RouteType.STRAIGHT
        // Options are dropped as from a file: only those of its type, Easy when both difficulties are set.
        val options = Routes.cleanOptions(type, OPTIONS.filterIndexed { i, _ -> r.options and (1 shl i) != 0 })
        val m = Marker(r.id, 0.0, 0.0, r.label.filterNot { it.isISOControl() }.trim().take(Drawings.MAX_LABEL),
            "#%06x".format(r.color and 0xffffff), shared = true, updated = at, by = uidText(r.by_).orEmpty(),
            route = PlannedRoute(listOf(0.0 to 0.0), mph, type, options, Drawings.groupName(r.avoid), r.alternative.takeIf { it in 1..3 } ?: 0)).withPoints(points)
        return MeshMarkerChange(r.id, m, at)
    }

    /** What fits one Meshtastic packet. */
    const val MAX_PAYLOAD = 233

    /** A text message; without the sender's name when it would not fit, null when even that does not fit (many emoji). */
    fun text(m: Message): ByteArray? {
        fun encode(name: String) = MeshMessage.ADAPTER.encode(MeshMessage(text = MeshText(
            id = m.id, from = uidBytes(m.from), name = name, to = if (m.to == Message.EVERYONE) ByteString.EMPTY else uidBytes(m.to),
            text = m.text, time = (ShareJson.millis(m.time) / 1000).toInt(),
        )))
        return encode(m.name).takeIf { it.size <= MAX_PAYLOAD } ?: encode("").takeIf { it.size <= MAX_PAYLOAD }
    }

    /** These messages of `to` reached device `by` ("" when that is the one they were for). As many ids as fit one packet. */
    fun delivered(to: String, ids: List<String>, by: String = ""): ByteArray {
        var take = ids.size
        while (true) {
            val bytes = MeshMessage.ADAPTER.encode(MeshMessage(delivered = MeshDelivered(to = uidBytes(to), ids = ids.take(take),
                by_ = if (by.isEmpty()) ByteString.EMPTY else uidBytes(by))))
            if (bytes.size <= MAX_PAYLOAD || take <= 1) return bytes
            take--
        }
    }

    /** A text message heard over the mesh; `name`: the sender's name when the message left it out. */
    fun message(t: MeshText, name: () -> String?): Message? {
        val from = uidText(t.from) ?: return null
        val to = if (t.to.size == 0) Message.EVERYONE else uidText(t.to) ?: return null
        val text = Message.clean(t.text)
        if (!ShareJson.ID.matches(t.id) || text.isEmpty()) return null
        val time = ShareJson.time((t.time.toLong() and 0xffffffffL) * 1000)
        return Message(t.id, from, ShareJson.name(t.name).ifEmpty { name() ?: "?" }, to, text, time, mine = false,
            status = MessageStatus.DELIVERED, via = "mesh")
    }

    fun rgb(hex: String): Int = hex.removePrefix("#").toIntOrNull(16)?.and(0xffffff) ?: 0
}
