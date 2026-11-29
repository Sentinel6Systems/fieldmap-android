package io.github.sentinel6systems.fieldmap.ballistics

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

    fun put(c: RangeCard) {
        cards = if (cards.any { it.id == c.id }) cards.map { if (it.id == c.id) c else it } else cards + c
        active = c.id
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
        cards = cards.filter { it.id != id }.ifEmpty { listOf(RangeCard()) }
        if (cards.none { it.id == active }) active = cards.first().id
        save()
    }

    /** One card as a file: for another phone, or as a copy to keep. */
    fun export(c: RangeCard): String = JSONObject().put("type", FILE_TYPE).put("version", 1).put("card", cardJson(c)).toString(1)

    /**
     * A card from a file, as a new card in use: it gets ids of its own, so the same file read twice gives
     * two cards and never changes one that is here. Null when the text is not a range card file.
     */
    fun fromFile(text: String): RangeCard? = runCatching {
        val o = JSONObject(text)
        if (o.optString("type") != FILE_TYPE) return null
        val c = cardFrom(o.getJSONObject("card"))
        c.copy(id = UUID.randomUUID().toString(), targets = c.targets.map { it.copy(id = UUID.randomUUID().toString()) }).also(::put)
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
        .put("targets", JSONArray().apply {
            c.targets.forEach {
                put(JSONObject().put("id", it.id).put("number", it.number).put("name", it.name).put("lat", it.lat).put("lon", it.lon)
                    .put("measured", it.measured ?: JSONObject.NULL).put("color", it.color))
            }
        })

    private fun cardFrom(o: JSONObject): RangeCard {
        val targets = o.optJSONArray("targets")?.let { a ->
            (0 until a.length()).mapNotNull { i -> runCatching { a.getJSONObject(i).let { CardTarget(it.getString("id"), it.getInt("number"), it.optString("name"), it.getDouble("lat"), it.getDouble("lon"), num(it, "measured"),
                    it.optString("color").takeIf { c -> COLOR.matches(c) } ?: CardTarget.DEFAULT_COLOR) } }.getOrNull() }
        }.orEmpty()
        return RangeCard(
            o.getString("id"), o.optString("name", "Range Card"), targets,
            if (o.isNull("lockLat")) null else o.getDouble("lockLat"), if (o.isNull("lockLon")) null else o.getDouble("lockLon"),
            o.optDouble("windSpeed", 0.0), o.optDouble("windFrom", 270.0), o.optLong("weatherAt", 0),
            maxOf(o.optInt("lastNumber", 0), targets.maxOfOrNull { it.number } ?: 0),
            num(o, "left"), num(o, "right"), num(o, "facing"),
        )
    }

    private fun num(o: JSONObject, key: String): Double? = if (o.isNull(key)) null else o.optDouble(key).takeIf { !it.isNaN() }

    companion object {
        const val FILE_TYPE = "fieldmap-rangecard"
        private val COLOR = Regex("#[0-9a-fA-F]{6}")
    }
}
