package io.github.sentinel6systems.fieldmap.ballistics

import io.github.sentinel6systems.fieldmap.data.CardLink
import io.github.sentinel6systems.fieldmap.data.Marker
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * A point of a range card, placed once and kept: a target, with its number on the card.
 * A number is not given again after its target is deleted, as on paper: "3" stays the barn.
 */
data class CardTarget(
    val id: String = UUID.randomUUID().toString(),
    val number: Int,
    val name: String = "",
    val lat: Double,
    val lon: Double,
    /** The range a rangefinder gave, m: used for the correction instead of the map's; null: the map's. */
    val measured: Double? = null,
    /** The colour of its dot on the map and of its title, "#rrggbb": one of the markers' colours. */
    val color: String = DEFAULT_COLOR,
    /** On a shared card: when it was last changed (UTC, ISO 8601) and by which device; "" otherwise. */
    val updated: String = "",
    val by: String = "",
) {
    companion object {
        /** Red, as the markers' first colour. */
        const val DEFAULT_COLOR = "#d7263d"
    }

    val title get() = "$number · " + name.ifEmpty { "Target $number" }
}

/**
 * A range card: the targets of one observation position, and the wind for all of them.
 *
 * @property lockLat the observation position, when it is locked; null: where the phone is (GPS).
 * @property windSpeed m/s.
 * @property windFrom where the wind comes from, degrees clockwise from north.
 * @property weatherAt when the weather was last updated for this card (ms since 1970); 0: never.
 * @property lastNumber the highest number given so far.
 * @property left the sector's left limit, a true bearing from the observation position; null: no limits.
 * @property right the sector's right limit.
 * @property facing where the position looks, the middle of the sector: "up" on the card. Null: not set, north is up.
 * @property shared shared with the other devices of the server (and the mesh), as a shared marker is.
 * @property updated on a shared card: when its own values were last changed, and `by` which device; "" while not known.
 */
data class RangeCard(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Range Card",
    val targets: List<CardTarget> = emptyList(),
    val lockLat: Double? = null,
    val lockLon: Double? = null,
    val windSpeed: Double = 0.0,
    val windFrom: Double = 270.0,
    val weatherAt: Long = 0,
    val lastNumber: Int = 0,
    val left: Double? = null,
    val right: Double? = null,
    val facing: Double? = null,
    val shared: Boolean = false,
    val updated: String = "",
    val by: String = "",
) {
    val locked get() = lockLat != null && lockLon != null

    /** With limits: whether a bearing lies between them. Without: everything is in the sector. */
    fun inSector(bearing: Double): Boolean {
        val l = left ?: return true
        val r = right ?: return true
        return norm(bearing - l) <= norm(r - l)
    }

    /** Half of the sector's width in degrees; 90 without limits (the half circle of a paper card). */
    val halfWidth: Double get() = if (left != null && right != null) norm(right - left) / 2 else 90.0

    /**
     * The part of each ring that is drawn, as on a paper card: where it starts (a true bearing) and how
     * many degrees it runs clockwise. With limits: from a little outside the left one to a little outside
     * the right one. Looking one way without limits: the half circle ahead. Null: no sector, whole rings.
     */
    val arc: Pair<Double, Double>? get() {
        val l = left
        val r = right
        return when {
            l != null && r != null -> norm(r - l).let { width -> if (width + 2 * ARC_OVER >= 360) null else norm(l - ARC_OVER) to width + 2 * ARC_OVER }
            facing != null -> norm(facing - 90) to 180.0
            else -> null
        }
    }

    /** The card looking between two bearings: the limits and the middle between them. */
    fun withLimits(a: Double, b: Double): RangeCard = sector(a, b).let { (l, r, f) -> copy(left = l, right = r, facing = f) }

    /** The card looking one way, without limits. */
    fun withFacing(bearing: Double?): RangeCard = copy(left = null, right = null, facing = bearing?.let(::norm))

    /**
     * The card's wind as a shot along `bearing` (degrees from north) meets it, on the clock face:
     * 12 from the target, 3 from the right, 6 from behind, 9 from the left.
     */
    fun windClock(bearing: Double): Double = (((windFrom - bearing) / 30.0) % 12 + 12) % 12

    companion object {
        /** The eight directions the wind is chosen from. */
        val COMPASS = listOf("N" to 0.0, "NE" to 45.0, "E" to 90.0, "SE" to 135.0, "S" to 180.0, "SW" to 225.0, "W" to 270.0, "NW" to 315.0)

        /** The rings of the card: every 200 (yards or metres) out to 1,400. */
        const val RING_STEP = 200
        const val RINGS = 7
        /** The rings run this many degrees past each limit. */
        const val ARC_OVER = 10.0
        /** The limits are drawn out to here, a step past the last ring (where a 1,600 ring would be). */
        const val LIMIT_REACH = (RINGS + 1) * RING_STEP

        fun norm(degrees: Double) = (degrees % 360 + 360) % 360

        /**
         * Two limits tapped in either order: left, right and the middle. A sector is never wider than
         * half a circle, so the shorter way round between the two is the sector.
         */
        fun sector(a: Double, b: Double): Triple<Double, Double, Double> {
            val d = norm(b - a)
            return if (d <= 180) Triple(norm(a), norm(b), norm(a + d / 2)) else Triple(norm(b), norm(a), norm(b + (360 - d) / 2))
        }

        /** "W" for 270: the nearest of the eight. */
        fun compass(degrees: Double): String = COMPASS[(((degrees % 360 + 360) % 360 / 45.0) + 0.5).toInt() % 8].first
    }
}

/** The range cards, in one JSON file on the phone (filesDir/rangecards.json). Every change is written at once. */
class RangeCardStore(private val file: File?) {
    var cards: List<RangeCard> = emptyList(); private set
    private var active: String? = null

    init { file?.takeIf { it.isFile }?.let { runCatching { read(JSONObject(it.readText())) } } }

    /** The card in use; the first one is made when it is asked for. */
    val card: RangeCard get() = cards.firstOrNull { it.id == active } ?: cards.firstOrNull() ?: RangeCard().also { cards = listOf(it); active = it.id }

    /**
     * A card changed here (or deleted: `after` null), as it was before: for a shared card, the other
     * devices are to hear of it. Not called for what came from them (`takeShared`) or for `stamp`.
     */
    var onChange: ((before: RangeCard, after: RangeCard?) -> Unit)? = null

    fun put(c: RangeCard) {
        val before = cards.firstOrNull { it.id == c.id }
        cards = if (before != null) cards.map { if (it.id == c.id) c else it } else cards + c
        active = c.id
        save()
        if (before != null && before != c) onChange?.invoke(before, c)
    }

    /** A card as the sharing left it (its items' times and devices): the card in use stays, nobody is told. */
    fun stamp(c: RangeCard) {
        if (cards.none { it.id == c.id }) return
        cards = cards.map { if (it.id == c.id) c else it }
        save()
    }

    /**
     * The shared cards as the server and the mesh have them now: every shared card here is replaced
     * by these (one not among them was deleted elsewhere). What is this phone's own about a card stays:
     * when its weather was updated. The card in use stays when it is still here.
     */
    fun takeShared(shared: List<RangeCard>) {
        val byId = shared.associateBy { it.id }
        val out = ArrayList<RangeCard>()
        for (c in cards) {
            if (!c.shared) { out += c; continue }
            byId[c.id]?.let { out += it.copy(weatherAt = c.weatherAt) }
        }
        for (c in shared) if (out.none { it.id == c.id }) out += c
        if (out == cards) return
        cards = out
        save()
    }

    /** Another server: a shared card stays here as this phone's own. */
    fun unshareAll() {
        if (cards.none { it.shared }) return
        cards = cards.map { if (it.shared) CardShare.unshared(it) else it }
        save()
    }

    /** A new target at the place, with the next number. */
    fun addTarget(lat: Double, lon: Double): CardTarget {
        val c = card
        val t = CardTarget(number = c.lastNumber + 1, lat = lat, lon = lon)
        put(c.copy(targets = c.targets + t, lastNumber = t.number))
        return t
    }

    /** Another card becomes the one in use. */
    fun select(id: String) { if (cards.any { it.id == id }) { active = id; save() } }

    /** A new, empty card, in use at once. */
    fun add(name: String): RangeCard = RangeCard(name = name.ifBlank { "Range Card" }).also(::put)

    /** A card goes, with its targets; the first of the others is then in use, or a new empty card after the last one. */
    fun remove(id: String) {
        val before = cards.firstOrNull { it.id == id }
        cards = cards.filter { it.id != id }.ifEmpty { listOf(RangeCard()) }
        if (cards.none { it.id == active }) active = cards.first().id
        save()
        before?.let { onChange?.invoke(it, null) }
    }

    /** One card as a file: for another phone, or as a copy to keep. */
    fun export(c: RangeCard): String = JSONObject().put("type", FILE_TYPE).put("version", 1).put("card", cardJson(CardShare.unshared(c))).toString(1)

    /**
     * A card from a file, as a new card in use: it gets ids of its own, so the same file read twice gives
     * two cards and never changes one that is here. Null when the text is not a range card file.
     */
    fun fromFile(text: String): RangeCard? = runCatching {
        val o = JSONObject(text)
        if (o.optString("type") != FILE_TYPE) return null
        val c = cardFrom(o.getJSONObject("card"))
        CardShare.unshared(c).let { u -> u.copy(id = UUID.randomUUID().toString(), targets = u.targets.map { it.copy(id = UUID.randomUUID().toString()) }) }.also(::put)
    }.getOrNull()

    fun putTarget(t: CardTarget) { val c = card; put(c.copy(targets = c.targets.map { if (it.id == t.id) t else it })) }
    fun removeTarget(id: String) { val c = card; put(c.copy(targets = c.targets.filter { it.id != id })) }

    private fun save() { file?.let { f -> runCatching { f.writeText(toJson().toString(1)) } } }

    fun toJson(): JSONObject = JSONObject().put("version", 1).put("active", active ?: JSONObject.NULL)
        .put("cards", JSONArray().apply { cards.forEach { put(cardJson(it)) } })

    fun read(o: JSONObject) {
        cards = o.optJSONArray("cards")?.let { a -> (0 until a.length()).mapNotNull { runCatching { cardFrom(a.getJSONObject(it)) }.getOrNull() } }.orEmpty()
        active = o.optString("active").takeIf { it.isNotEmpty() && it != "null" }
    }

    private fun cardJson(c: RangeCard) = JSONObject().put("id", c.id).put("name", c.name)
        .put("lockLat", c.lockLat ?: JSONObject.NULL).put("lockLon", c.lockLon ?: JSONObject.NULL)
        .put("windSpeed", c.windSpeed).put("windFrom", c.windFrom).put("weatherAt", c.weatherAt).put("lastNumber", c.lastNumber)
        .put("left", c.left ?: JSONObject.NULL).put("right", c.right ?: JSONObject.NULL).put("facing", c.facing ?: JSONObject.NULL)
        .put("shared", c.shared).put("updated", c.updated).put("by", c.by)
        .put("targets", JSONArray().apply {
            c.targets.forEach {
                put(JSONObject().put("id", it.id).put("number", it.number).put("name", it.name).put("lat", it.lat).put("lon", it.lon)
                    .put("measured", it.measured ?: JSONObject.NULL).put("color", it.color).put("updated", it.updated).put("by", it.by))
            }
        })

    private fun cardFrom(o: JSONObject): RangeCard {
        val targets = o.optJSONArray("targets")?.let { a ->
            (0 until a.length()).mapNotNull { i -> runCatching { a.getJSONObject(i).let { CardTarget(it.getString("id"), it.getInt("number"), it.optString("name"), it.getDouble("lat"), it.getDouble("lon"), num(it, "measured"),
                    it.optString("color").takeIf { c -> COLOR.matches(c) } ?: CardTarget.DEFAULT_COLOR, it.optString("updated"), it.optString("by")) } }.getOrNull() }
        }.orEmpty()
        return RangeCard(
            o.getString("id"), o.optString("name", "Range Card"), targets,
            if (o.isNull("lockLat")) null else o.getDouble("lockLat"), if (o.isNull("lockLon")) null else o.getDouble("lockLon"),
            o.optDouble("windSpeed", 0.0), o.optDouble("windFrom", 270.0), o.optLong("weatherAt", 0),
            maxOf(o.optInt("lastNumber", 0), targets.maxOfOrNull { it.number } ?: 0),
            num(o, "left"), num(o, "right"), num(o, "facing"),
            o.optBoolean("shared"), o.optString("updated"), o.optString("by"),
        )
    }

    private fun num(o: JSONObject, key: String): Double? = if (o.isNull(key)) null else o.optDouble(key).takeIf { !it.isNaN() }

    companion object {
        const val FILE_TYPE = "fieldmap-rangecard"
        private val COLOR = Regex("#[0-9a-fA-F]{6}")
    }
}

/**
 * A shared range card as shared markers (Marker.card), so that it travels the markers' own way, through
 * the server and the mesh (ui/Sharing.kt, mesh/MeshShare.kt): one item for the card itself (its name,
 * observation position, sector and wind), with the card's id, and one for each target, with the target's.
 */
object CardShare {
    /**
     * A card's items. The card's own item only once its values are known here (`updated` set), or when
     * `head`: a card heard of only by its targets so far does not send a card item made up here.
     */
    fun items(c: RangeCard, head: Boolean = c.updated.isNotEmpty()): List<Marker> {
        val out = ArrayList<Marker>()
        if (head) {
            // Without a locked position the card item sits at a target, so that the map in the browser has it near the card.
            val at = if (c.locked) c.lockLat!! to c.lockLon!! else c.targets.minByOrNull { it.number }?.let { it.lat to it.lon } ?: (0.0 to 0.0)
            out += Marker(c.id, at.first, at.second, c.name, CardTarget.DEFAULT_COLOR, c.shared, c.updated, c.by,
                card = CardLink(c.id, 0, null, c.locked, c.left, c.right, c.facing, c.windSpeed, c.windFrom, c.lastNumber))
        }
        for (t in c.targets) out += Marker(t.id, t.lat, t.lon, t.name, t.color, c.shared, t.updated, t.by, card = CardLink(c.id, t.number, t.measured))
        return out
    }

    /** What an item says changed here, apart from when and by whom. */
    fun same(a: Marker, b: Marker) = a.copy(updated = "", by = "") == b.copy(updated = "", by = "")

    /** The card with an item as the sharing left it: when it was changed and by whom. */
    fun stamp(c: RangeCard, item: Marker): RangeCard =
        if (item.id == c.id) c.copy(updated = item.updated, by = item.by)
        else c.copy(targets = c.targets.map { if (it.id == item.id) it.copy(updated = item.updated, by = item.by) else it })

    /**
     * A target that moved keeps no range from a rangefinder: that was for the old place. This app clears it
     * on Move; an app from before range cards moves the item and leaves the card's values as they were.
     * Moved: more than MOVED metres (the mesh rounds a place to about 1 cm, the server not at all).
     */
    fun stale(before: CardTarget, now: CardTarget): CardTarget =
        if (now.measured != null && now.measured == before.measured && Geodesy.inverse(before.lat, before.lon, now.lat, now.lon).distance > MOVED) now.copy(measured = null) else now

    private const val MOVED = 2.0

    /** The card as this phone's own: not shared, no times. */
    fun unshared(c: RangeCard) = c.copy(shared = false, updated = "", by = "", targets = c.targets.map { it.copy(updated = "", by = "") })

    /**
     * The shared cards from the items the server and the mesh have now, with what `have` (the cards
     * here) knows of a card whose own item has not come yet. A card some of whose items were refused
     * (no longer shared) is this phone's own from then on.
     */
    fun cards(items: List<Marker>, have: List<RangeCard>): List<RangeCard> = items.filter { it.card != null }.groupBy { it.card!!.card }.map { (id, list) ->
        val head = list.firstOrNull { it.card!!.isCard }
        val link = head?.card
        val before = have.firstOrNull { it.id == id }
        val targets = list.filter { !it.card!!.isCard }.map { CardTarget(it.id, it.card!!.number, it.label, it.lat, it.lon, it.card.measured, it.color, it.updated, it.by) }
            .map { t -> before?.targets?.firstOrNull { it.id == t.id }?.let { b -> stale(b, t) } ?: t }
            .sortedBy { it.number }
        val base = before ?: RangeCard(id = id, name = "Shared Card")
        val c = if (head != null && link != null) base.copy(
            name = head.label.ifEmpty { "Shared Card" }, lockLat = head.lat.takeIf { link.located }, lockLon = head.lon.takeIf { link.located },
            left = link.left, right = link.right, facing = link.facing, windSpeed = link.windSpeed, windFrom = link.windFrom,
            updated = head.updated, by = head.by,
        ) else base
        val card = c.copy(targets = targets, lastNumber = maxOf(link?.lastNumber ?: 0, c.lastNumber, targets.maxOfOrNull { it.number } ?: 0), shared = true)
        if (list.all { it.shared }) card else unshared(card)
    }
}
