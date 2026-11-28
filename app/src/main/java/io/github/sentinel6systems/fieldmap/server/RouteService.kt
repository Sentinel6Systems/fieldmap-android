package io.github.sentinel6systems.fieldmap.server

import io.github.sentinel6systems.fieldmap.offline.RoutingFiles
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.floor

/**
 * Legs from the server's route service (/routing/route: the server's BRouter and routing data, as
 * the map in the browser asks it), for a leg whose routing files are not on the device. Asked the
 * same as the device's own router (geo/Router.kt): the profile, then the Route Options, Way and
 * avoid areas as BRouter takes them (Routes.Ask). Slow: never on the main thread.
 */
class RouteService {
    /** What the server said about a leg. */
    sealed class Answer {
        class Line(val line: List<Pair<Double, Double>>) : Answer()
        /** The server answered, but has no way (or no routing data there). */
        object NoWay : Answer()
        /** No answer: try again when the server is in reach. */
        object NoAnswer : Answer()
    }

    // The date of the server's routing data, asked once (each request carries it: see v below).
    @Volatile private var version: String? = null

    /** The server is in reach again: its routing data may be new, so its date is asked again. */
    fun forget() { version = null }

    fun leg(home: String, a: Pair<Double, Double>, b: Pair<Double, Double>, profile: String, params: Map<String, String>): Answer {
        var answered = false
        for (base in RoutingFiles.bases(home)) {
            val v = version ?: madeAt(base)?.also { version = it } ?: continue
            try {
                Http.call(base + "route?" + query(a, b, profile, params, v), TIMEOUT_MS).use { r ->
                    answered = true
                    val line = if (r.code == 200) r.body?.string()?.let(::readLine) else null
                    return if (line != null) Answer.Line(line) else Answer.NoWay
                }
            } catch (e: Exception) { if (answered) return Answer.NoWay }
        }
        return Answer.NoAnswer
    }

    /** The routing data's date from /routing/index.json ("made", digits only), "0" without one; null: no answer. */
    private fun madeAt(base: String): String? = try {
        Http.call(base + "index.json", INDEX_TIMEOUT_MS).use { r ->
            when (r.code) {
                200 -> made(r.body?.string().orEmpty())
                404 -> "0"
                else -> null
            }
        }
    } catch (e: Exception) { null }

    companion object {
        /** A leg the server takes longer for is given up for now (asked again later). */
        const val TIMEOUT_MS = 120_000
        private const val INDEX_TIMEOUT_MS = 10_000

        /**
         * The request for a leg from a to b (lat to lon), as the map in the browser makes it: points to
         * six decimals as lon,lat, the profile and the rest of the request, and v, the routing data's
         * date, so that the server's route cache starts afresh with new routing data. The server only
         * takes these settings (its nginx.conf); "|" is sent as %7C.
         */
        fun query(a: Pair<Double, Double>, b: Pair<Double, Double>, profile: String, params: Map<String, String>, v: String): String {
            fun at(p: Pair<Double, Double>) = "${r6(p.second)},${r6(p.first)}"
            val extra = params.entries.joinToString("") { (k, value) -> "&$k=${value.replace("|", "%7C")}" }
            return "lonlats=${at(a)}%7C${at(b)}&profile=$profile$extra&v=$v&format=geojson"
        }

        /** Six decimals (about 10 cm), no trailing zeros, no exponent: the server takes at most 12 characters a number. */
        fun r6(v: Double): String {
            val n = Math.round(v * 1e6)
            val whole = abs(n) / 1_000_000
            val part = (abs(n) % 1_000_000).toString().padStart(6, '0').trimEnd('0')
            return (if (n < 0) "-" else "") + whole + if (part.isEmpty()) "" else ".$part"
        }

        /** The line (lat to lon) of the route service's GeoJSON answer; null when it has none. */
        fun readLine(text: String): List<Pair<Double, Double>>? = try {
            val c = JSONObject(text).getJSONArray("features").getJSONObject(0).getJSONObject("geometry")
                .takeIf { it.optString("type") == "LineString" }?.getJSONArray("coordinates")
            c?.let { (0 until it.length()).map { i -> it.getJSONArray(i).let { p -> p.getDouble(1) to p.getDouble(0) } } }
                ?.takeIf { l -> l.size >= 2 && l.all { (lat, lon) -> lat.isFinite() && lon.isFinite() } }
        } catch (e: Exception) { null }

        /** index.json's "made", digits only, at most 20; "0" without one. */
        fun made(text: String): String =
            (try { JSONObject(text).optString("made") } catch (e: Exception) { "" }).filter { it.isDigit() }.take(20).ifEmpty { "0" }

        /** The name of the routing file (BRouter's .rd5, one per 5° square) a point (lat to lon) is in. */
        fun fileFor(p: Pair<Double, Double>): String {
            val lon = (floor(p.second / 5) * 5).toInt().coerceIn(-180, 175)
            val lat = (floor(p.first / 5) * 5).toInt().coerceIn(-90, 85)
            return "${if (lon < 0) "W" else "E"}${abs(lon)}_${if (lat < 0) "S" else "N"}${abs(lat)}.rd5"
        }
    }
}
