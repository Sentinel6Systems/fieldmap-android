package io.github.sentinel6systems.fieldmap.geo

import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

/** The ways the app writes a position. The person chooses one in Menu › Settings. */
enum class CoordFormat(val title: String) {
    MGRS("MGRS"),
    UTM("UTM"),
    DECIMAL("Decimal Degrees (DD)"),
    DMS("Degrees Minutes Seconds (DMS)"),
}

object Coords {
    /**
     * A position in the chosen format. `brief` is for lists: MGRS to 10 m and whole seconds.
     * Where MGRS and UTM have no grid (near the poles), decimal degrees.
     */
    fun text(lat: Double, lon: Double, format: CoordFormat, brief: Boolean = false): String = when (format) {
        CoordFormat.MGRS -> Utm.toMgrs(lat, lon, if (brief) 4 else 5) ?: decimal(lat, lon)
        CoordFormat.UTM -> utm(lat, lon) ?: decimal(lat, lon)
        CoordFormat.DECIMAL -> decimal(lat, lon)
        CoordFormat.DMS -> "${dms(lat, 'N', 'S', brief)} ${dms(lon, 'E', 'W', brief)}"
    }

    /** 14T 421184E 4983436N: zone and band, then whole metres cut down, as MGRS cuts its digits. */
    private fun utm(lat: Double, lon: Double): String? {
        if (lat < -80 || lat >= 84 || abs(lon) > 180) return null
        val u = Utm.toUtm(lat, lon)
        return "${u.zone}${Utm.bandFor(lat)} ${floor(u.easting).toLong()}E ${floor(u.northing).toLong()}N"
    }

    private fun decimal(lat: Double, lon: Double) = String.format(Locale.US, "%.5f, %.5f", lat, lon)

    /** 39°14'14.1"N: rounded once, so that 59.95" becomes the next minute and not 60.0". */
    private fun dms(value: Double, plus: Char, minus: Char, brief: Boolean): String {
        val steps = if (brief) 3600 else 36000
        val total = (abs(value) * steps).roundToLong()
        val degrees = total / steps
        val minutes = total % steps / (steps / 60)
        val rest = total % (steps / 60)
        val seconds = if (brief) String.format(Locale.US, "%02d", rest) else String.format(Locale.US, "%04.1f", rest / 10.0)
        return String.format(Locale.US, "%d°%02d'%s\"%c", degrees, minutes, seconds, if (value < 0) minus else plus)
    }

    /* ---------- typed positions ---------- */

    private const val BANDS = "CDEFGHJKLMNPQRSTUVWX"
    private fun ok(lat: Double, lon: Double) = lat.isFinite() && lon.isFinite() && abs(lat) <= 90 && abs(lon) <= 180

    /**
     * A position typed by hand, in any format the app writes: MGRS, UTM, decimal degrees or degrees, minutes and
     * seconds (with signs or N/S/E/W). Latitude to longitude, or null when the text is not a position. As on the
     * server's map (print/src/coords.js parsePosition).
     */
    fun parse(text: String?): Pair<Double, Double>? {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return null
        return parseMgrs(t) ?: parseUtm(t) ?: parseLatLon(t)
    }

    /** MGRS, 1 to 5 digits each: the middle of the square the digits name, so it reads back as the same reference. */
    private fun parseMgrs(text: String): Pair<Double, Double>? {
        val m = Regex("^(\\d{1,2})([C-HJ-NP-X])([A-HJ-NP-Z])([A-HJ-NP-V])(\\d*)$").find(text.replace(Regex("\\s+"), "").uppercase()) ?: return null
        val (zs, band, c, r, digitsText) = m.destructured
        if (digitsText.length % 2 != 0 || digitsText.length > 10) return null
        val zone = zs.toInt()
        if (zone !in 1..60) return null
        val col = arrayOf("ABCDEFGH", "JKLMNPQR", "STUVWXYZ")[(zone - 1) % 3].indexOf(c[0])
        val row = (if (zone % 2 == 1) "ABCDEFGHJKLMNPQRSTUV" else "FGHJKLMNPQRSTUVABCDE").indexOf(r[0])
        if (col < 0 || row < 0) return null
        val digits = digitsText.length / 2
        val scale = Math.pow(10.0, (5 - digits).toDouble())
        val e = (col + 1) * 100000.0 + (if (digits > 0) digitsText.substring(0, digits).toDouble() * scale else 0.0) + scale / 2
        val n100 = row * 100000.0 + (if (digits > 0) digitsText.substring(digits).toDouble() * scale else 0.0) + scale / 2
        val south = -80.0 + BANDS.indexOf(band[0]) * 8
        val north = if (band == "X") 84.0 else south + 8
        val southern = band[0] < 'N'
        // The letters repeat every 2000 km of northing: take the cycle that lands in the latitude band.
        for (k in 0 until 5) {
            val northing = n100 + k * 2000000.0
            val (lat, lon) = Utm.fromUtm(zone, e, if (southern) northing - 10000000.0 else northing)
            if (lat >= south - 0.5 && lat < north + 0.5) return if (ok(lat, lon)) lat to lon else null
        }
        return null
    }

    /** UTM: "6V 366069E 6801089N", "6V 366069 6801089". */
    private fun parseUtm(text: String): Pair<Double, Double>? {
        val m = Regex("^(\\d{1,2})\\s*([C-HJ-NP-X])\\s+(\\d{5,6}(?:\\.\\d+)?)\\s*M?\\s*E?[\\s,]+(\\d{1,7}(?:\\.\\d+)?)\\s*M?\\s*N?$").find(text.uppercase()) ?: return null
        val zone = m.groupValues[1].toInt()
        if (zone !in 1..60) return null
        val southern = m.groupValues[2][0] < 'N'
        val northing = m.groupValues[4].toDouble()
        val (lat, lon) = Utm.fromUtm(zone, m.groupValues[3].toDouble(), if (southern) northing - 10000000.0 else northing)
        return if (ok(lat, lon)) lat to lon else null
    }

    /** Latitude and longitude: two plain numbers, or one to three numbers each with N/S/E/W before or after. */
    private fun parseLatLon(text: String): Pair<Double, Double>? {
        val t = text.uppercase().replace(Regex("[°º′’'\"″”,]|DEG|MIN|SEC"), " ").trim()
        val tokens = Regex("-?\\d+(?:\\.\\d+)?|[NSEW]|\\S+").findAll(t).map { it.value }.toList()
        if (tokens.any { !it.matches(Regex("-?\\d+(?:\\.\\d+)?|[NSEW]")) }) return null
        val letters = tokens.count { it.length == 1 && it[0] in "NSEW" }
        // Split into two angles: each a run of 1 to 3 numbers with at most one letter on one side.
        val angles = mutableListOf<Pair<List<String>, Char?>>()
        if (letters == 0) {
            val n = tokens.size
            if (n !in listOf(2, 4, 6)) return null
            angles += tokens.subList(0, n / 2) to null
            angles += tokens.subList(n / 2, n) to null
        } else {
            if (letters != 2) return null
            val before = tokens[0].length == 1 && tokens[0][0] in "NSEW"
            var cur = mutableListOf<String>()
            var letter: Char? = null
            for (tok in tokens) {
                val isLetter = tok.length == 1 && tok[0] in "NSEW"
                if (before) {
                    if (isLetter) { if (letter != null) { angles += cur to letter; cur = mutableListOf() }; letter = tok[0] } else cur += tok
                } else {
                    if (isLetter) { angles += cur to tok[0]; cur = mutableListOf() } else cur += tok
                }
            }
            if (before && letter != null) angles += cur to letter
            if (cur.isNotEmpty() && !before) return null
        }
        if (angles.size != 2) return null
        val values = angles.map { (nums, letter) ->
            if (nums.size !in 1..3) return null
            if (nums.dropLast(1).any { it.contains('.') }) return null       // only the last number may have a fraction
            if (nums.drop(1).any { it.startsWith("-") }) return null
            if (letter != null && nums[0].startsWith("-")) return null
            if (nums.drop(1).any { it.toDouble() >= 60 }) return null
            val v = abs(nums[0].toDouble()) + nums.getOrNull(1).orEmpty().ifEmpty { "0" }.toDouble() / 60 + nums.getOrNull(2).orEmpty().ifEmpty { "0" }.toDouble() / 3600
            val neg = nums[0].startsWith("-") || letter == 'S' || letter == 'W'
            (if (neg) -v else v) to letter
        }
        var (a, b) = values
        val isLat = { p: Pair<Double, Char?> -> p.second == 'N' || p.second == 'S' }
        val isLon = { p: Pair<Double, Char?> -> p.second == 'E' || p.second == 'W' }
        if ((isLat(a) && isLat(b)) || (isLon(a) && isLon(b))) return null
        if (isLon(a) || isLat(b)) { val x = a; a = b; b = x }
        return if (ok(a.first, b.first)) a.first to b.first else null
    }
}
