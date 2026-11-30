package io.github.sentinel6systems.fieldmap.server

import io.github.sentinel6systems.fieldmap.geo.Routes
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
        /** The server's route service answered that it has no way (or no routing data there). */
        object NoWay : Answer()
        /** No answer: try again when the server is in reach. */
        object NoAnswer : Answer()
    }

    /** The date of the server's routing data as last asked (each request carries it: see v below); null before. */
    @Volatile var version: String? = null
        private set

    /** The server is in reach again: its routing data may be new, so its date is asked again. */
    fun forget() { version = null }

    /**
     * The leg from a to b. Only the route service's own answer that there is no way (a 404 with
     * NO_WAY_HEADER: its nginx.conf) is NoWay. Anything else (the remote gateway, which has no route
     * service, a server whose route service is down or restarting, an older server, a cut-off
     * answer) is NoAnswer, asked again later.
     */
    fun leg(home: String, a: Pair<Double, Double>, b: Pair<Double, Double>, profile: String, params: Map<String, String>): Answer {
        for (base in RoutingFiles.bases(home)) {
            val v = version ?: madeAt(base)?.also { version = it } ?: continue
            try {
                Http.call(base + "route?" + query(a, b, profile, params, v), TIMEOUT_MS).use { r ->
                    return when {
                        r.code == 200 -> r.body?.string()?.let(::readLine)?.let { Answer.Line(it) } ?: Answer.NoAnswer
                        r.code == 404 && r.header(NO_WAY_HEADER) != null -> Answer.NoWay
                        else -> Answer.NoAnswer
                    }
                }
            } catch (e: Exception) { return Answer.NoAnswer }
        }
        return Answer.NoAnswer
    }

    /** The date of the server's routing data, asked anew; null when it does not answer. */
    fun askVersion(home: String): String? {
        forget()
        return RoutingFiles.bases(home).firstNotNullOfOrNull { madeAt(it) }?.also { version = it }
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
        /**
         * A leg the server takes longer for is given up for now (asked again later): the server's own
         * limit for the router (fieldmap-server's ROUTE_TIMEOUT, 300 s) and half a minute for the way there and back.
         */
        const val TIMEOUT_MS = 330_000
        /** What the route service's "no way" answer carries (fieldmap-server's nginx.conf, @no_way). */
        const val NO_WAY_HEADER = "X-Route-No-Way"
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

        /** Six decimals (about 10 cm): the server takes at most 12 characters a number. */
        fun r6(v: Double): String = Routes.decimals(v, 6)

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
