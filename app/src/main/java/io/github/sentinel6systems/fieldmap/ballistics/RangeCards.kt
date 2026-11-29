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
) {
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
) {
    val locked get() = lockLat != null && lockLon != null

    /**
     * The card's wind as a shot along `bearing` (degrees from north) meets it, on the clock face:
     * 12 from the target, 3 from the right, 6 from behind, 9 from the left.
     */
    fun windClock(bearing: Double): Double = (((windFrom - bearing) / 30.0) % 12 + 12) % 12

    companion object {
        /** The eight directions the wind is chosen from. */
        val COMPASS = listOf("N" to 0.0, "NE" to 45.0, "E" to 90.0, "SE" to 135.0, "S" to 180.0, "SW" to 225.0, "W" to 270.0, "NW" to 315.0)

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
        .put("targets", JSONArray().apply {
            c.targets.forEach { put(JSONObject().put("id", it.id).put("number", it.number).put("name", it.name).put("lat", it.lat).put("lon", it.lon)) }
        })

    private fun cardFrom(o: JSONObject): RangeCard {
        val targets = o.optJSONArray("targets")?.let { a ->
            (0 until a.length()).mapNotNull { i -> runCatching { a.getJSONObject(i).let { CardTarget(it.getString("id"), it.getInt("number"), it.optString("name"), it.getDouble("lat"), it.getDouble("lon")) } }.getOrNull() }
        }.orEmpty()
        return RangeCard(
            o.getString("id"), o.optString("name", "Range Card"), targets,
            if (o.isNull("lockLat")) null else o.getDouble("lockLat"), if (o.isNull("lockLon")) null else o.getDouble("lockLon"),
            o.optDouble("windSpeed", 0.0), o.optDouble("windFrom", 270.0), o.optLong("weatherAt", 0),
            maxOf(o.optInt("lastNumber", 0), targets.maxOfOrNull { it.number } ?: 0),
        )
    }
}
