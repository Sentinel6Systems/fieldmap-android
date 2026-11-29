package io.github.sentinel6systems.fieldmap.ballistics

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The World Magnetic Model (NOAA NCEI and BGS; public domain): magnetic declination for a place and date.
 * A Kotlin port of fieldmap-server's tools/wmm-update.py (parse_cof, declination). The app carries
 * WMM-2025 (assets/ballistics/WMM2025.COF) and uses the server's newer model (/map/wmm/wmm.json, the
 * layout of the geomagnetism package) when it has one, as the print tool does.
 */
class Magnetic private constructor(
    val name: String,
    private val epoch: Double,
    val start: LocalDate,
    val end: LocalDate,
    private val nMax: Int,
    private val g: DoubleArray, private val h: DoubleArray,
    private val gDot: DoubleArray, private val hDot: DoubleArray,
) {
    /** Declination in degrees, east positive, at a latitude, longitude, height above the ellipsoid (km) and decimal year. */
    fun declination(lat: Double, lon: Double, heightKm: Double, year: Double): Double {
        val a = 6378.137; val f = 1 / 298.257223563; val re = 6371.2
        val e2 = f * (2 - f)
        val phi = Math.toRadians(lat); val lam = Math.toRadians(lon)
        val rc = a / sqrt(1 - e2 * sin(phi).pow(2))
        val p = (rc + heightKm) * cos(phi)
        val z = (rc * (1 - e2) + heightKm) * sin(phi)
        val r = hypot(p, z)
        val phic = asin(z / r)
        val dyr = year - epoch
        fun idx(n: Int, k: Int) = n * (n + 1) / 2 + k
        fun gg(n: Int, k: Int) = g[idx(n, k)] + dyr * gDot[idx(n, k)]
        fun hh(n: Int, k: Int) = h[idx(n, k)] + dyr * hDot[idx(n, k)]
        val ct = sin(phic); val st = cos(phic)            // cos and sin of the colatitude
        val pp = Array(nMax + 2) { DoubleArray(nMax + 2) }
        val dp = Array(nMax + 2) { DoubleArray(nMax + 2) }
        pp[0][0] = 1.0
        for (n in 1..nMax) for (k in 0..n) {             // Gauss-normalised, then Schmidt below
            if (n == k) {
                pp[n][k] = st * pp[n - 1][k - 1]
                dp[n][k] = st * dp[n - 1][k - 1] + ct * pp[n - 1][k - 1]
            } else if (n == 1) {
                pp[n][k] = ct * pp[0][k]
                dp[n][k] = ct * dp[0][k] - st * pp[0][k]
            } else {
                val kk = ((n - 1.0).pow(2) - k * k) / ((2 * n - 1.0) * (2 * n - 3))
                pp[n][k] = ct * pp[n - 1][k] - kk * pp[n - 2][k]
                dp[n][k] = ct * dp[n - 1][k] - st * pp[n - 1][k] - kk * dp[n - 2][k]
            }
        }
        val s = Array(nMax + 2) { DoubleArray(nMax + 2) }
        s[0][0] = 1.0
        for (n in 1..nMax) {
            s[n][0] = s[n - 1][0] * (2 * n - 1) / n
            for (k in 1..n) s[n][k] = s[n][k - 1] * sqrt((n - k + 1.0) * (if (k == 1) 2 else 1) / (n + k))
        }
        var x = 0.0; var y = 0.0; var zz = 0.0
        for (n in 1..nMax) {
            val ar = (re / r).pow(n + 2)
            for (k in 0..n) {
                val c = cos(k * lam); val sn = sin(k * lam)
                val pn = s[n][k] * pp[n][k]; val dpn = s[n][k] * dp[n][k]
                x += ar * (gg(n, k) * c + hh(n, k) * sn) * dpn
                if (st > 1e-10) y += ar * k * (gg(n, k) * sn - hh(n, k) * c) * pn / st
                zz -= (n + 1) * ar * (gg(n, k) * c + hh(n, k) * sn) * pn
            }
        }
        val psi = phic - phi
        val xg = x * cos(psi) - zz * sin(psi)
        return Math.toDegrees(atan2(y, xg))
    }

    fun covers(day: LocalDate) = !day.isBefore(start) && day.isBefore(end)

    companion object {
        /** A decimal year: 2026.5 is about the 2nd of July 2026. */
        fun year(day: LocalDate) = day.year + (day.dayOfYear - 1.0) / day.lengthOfYear()

        /** NOAA's WMM.COF text. */
        fun fromCof(text: String): Magnetic {
            var epoch = Double.NaN; var name = ""; var start: LocalDate? = null
            val rows = ArrayList<DoubleArray>()
            var nMax = 0
            for (line in text.lines()) {
                val v = line.trim().split(Regex("\\s+"))
                if (v.size == 3 && start == null) {
                    epoch = v[0].toDouble(); name = v[1]
                    val (mo, d, y) = v[2].split("/").map { it.toInt() }
                    start = LocalDate.of(y, mo, d)
                } else if (v.size == 6) {
                    val n = v[0].toInt(); val k = v[1].toInt()
                    require(k <= n) { "bad coefficient row" }
                    rows += doubleArrayOf(n.toDouble(), k.toDouble(), v[2].toDouble(), v[3].toDouble(), v[4].toDouble(), v[5].toDouble())
                    nMax = maxOf(nMax, n)
                }
            }
            require(start != null && rows.size == nMax * (nMax + 3) / 2) { "not a WMM coefficient file" }
            val size = nMax * (nMax + 1) / 2 + nMax + 1
            val g = DoubleArray(size); val h = DoubleArray(size); val gd = DoubleArray(size); val hd = DoubleArray(size)
            for (r in rows) {
                val i = (r[0] * (r[0] + 1) / 2 + r[1]).toInt()
                g[i] = r[2]; h[i] = r[3]; gd[i] = r[4]; hd[i] = r[5]
            }
            return checked(Magnetic(name, epoch, start, start.plusYears(5), nMax, g, h, gd, hd))
        }

        /** The server's wmm.json (the geomagnetism package's layout); null when it is not a usable model. */
        fun fromJson(text: String): Magnetic? = runCatching {
            val o = JSONObject(text)
            fun arr(key: String) = o.getJSONArray(key).let { a: JSONArray -> DoubleArray(a.length()) { a.getDouble(it) } }
            fun day(key: String) = OffsetDateTime.parse(o.getString(key)).withOffsetSameInstant(ZoneOffset.UTC).toLocalDate()
            checked(Magnetic(o.getString("name").trim(), o.getDouble("epoch"), day("start_date"), day("end_date"), o.getInt("n_max"),
                arr("main_field_coeff_g"), arr("main_field_coeff_h"), arr("secular_var_coeff_g"), arr("secular_var_coeff_h")))
        }.getOrNull()

        /** The shape checks any genuine WMM passes (as the server's update tool does). */
        private fun checked(m: Magnetic): Magnetic {
            require(m.nMax in 6..20) { "degree ${m.nMax}" }
            val size = m.nMax * (m.nMax + 1) / 2 + m.nMax + 1
            require(listOf(m.g, m.h, m.gDot, m.hDot).all { it.size >= size }) { "coefficients too short" }
            require(m.g[1] in -32000.0..-28000.0) { "not an Earth main field" }
            require(m.end.isAfter(m.start)) { "end before start" }
            return m
        }
    }
}
