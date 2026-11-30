package io.github.sentinel6systems.fieldmap.ballistics

import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.asinh
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Heights from the server's elevation tiles (terrain-RGB or Terrarium, 256 px, Web Mercator), and what
 * they say about a shot: a Kotlin port of fieldmap-server's print/src/terrain/core.js (decodeTile,
 * pixelMetres, tileSampler, profileAnalysis), with the shot's own geometry added.
 */
object Terrain {
    const val TILE = 256
    private const val NODATA_BELOW = -9000.0
    private const val A = 6378137.0
    /** Earth radius for the curvature of a line of sight, m. */
    const val EARTH_R = 6371000.0
    /** Earth radius factor for sight with standard refraction, as the server's terrain tools use. */
    const val SIGHT_K = 7.0 / 6.0

    /** ARGB pixels of one tile to heights in meters (NaN where there is no data). */
    fun decode(argb: IntArray, terrarium: Boolean): FloatArray = FloatArray(argb.size) { i ->
        val p = argb[i]
        val a = p ushr 24
        val r = (p shr 16) and 255; val g = (p shr 8) and 255; val b = p and 255
        if (a == 0 || (r == 0 && g == 0 && b == 0)) return@FloatArray Float.NaN
        val h = if (terrarium) r * 256.0 + g + b / 256.0 - 32768 else -10000 + (r * 65536.0 + g * 256 + b) * 0.1
        if (h < NODATA_BELOW) Float.NaN else h.toFloat()
    }

    /** Ground size of one tile pixel in meters at a latitude and zoom. */
    fun pixelMeters(lat: Double, z: Int) = 2 * PI * A * cos(Math.toRadians(lat)) / (TILE * 2.0.pow(z))

    /** Web Mercator y of a latitude in degrees: 0 at the top of the world, 1 at the bottom. */
    fun mercY(lat: Double) = (1 - asinh(tan(Math.toRadians(lat))) / PI) / 2

    /** World pixel coordinates at zoom z, pixel centers at whole numbers. */
    fun fx(lon: Double, z: Int) = (lon + 180) / 360 * TILE * 2.0.pow(z) - 0.5
    fun fy(lat: Double, z: Int) = mercY(lat) * TILE * 2.0.pow(z) - 0.5

    /** The tiles (x, y) at zoom z that heights at these points need, neighbors for the interpolation included. */
    fun tilesFor(points: List<Pair<Double, Double>>, z: Int): Set<Pair<Int, Int>> {
        val out = HashSet<Pair<Int, Int>>()
        for ((lat, lon) in points) {
            val x = floor(fx(lon, z)).toInt(); val y = floor(fy(lat, z)).toInt()
            for (dx in 0..1) for (dy in 0..1) out += Math.floorDiv(x + dx, TILE) to Math.floorDiv(y + dy, TILE)
        }
        return out
    }

    /** Heights at zoom z from decoded tiles: bilinear between pixel centers; NaN when a pixel is missing. */
    class Sampler(val z: Int, private val tile: (Int, Int) -> FloatArray?) {
        private fun px(ix: Int, iy: Int): Double {
            val t = tile(Math.floorDiv(ix, TILE), Math.floorDiv(iy, TILE)) ?: return Double.NaN
            return t[Math.floorMod(iy, TILE) * TILE + Math.floorMod(ix, TILE)].toDouble()
        }

        fun height(lat: Double, lon: Double): Double {
            val x = fx(lon, z); val y = fy(lat, z)
            val x0 = floor(x).toInt(); val y0 = floor(y).toInt()
            val dx = x - x0; val dy = y - y0
            return (px(x0, y0) * (1 - dx) + px(x0 + 1, y0) * dx) * (1 - dy) + (px(x0, y0 + 1) * (1 - dx) + px(x0 + 1, y0 + 1) * dx) * dy
        }
    }

    /**
     * The tiles of a deleted Offline Area that no other area of the same server uses: the ones that can go.
     * `gone` is the area's entry ({base, tiles}); `others` all the remaining entries by area id.
     */
    fun unshared(gone: JSONObject, others: JSONObject): List<String> {
        val base = gone.getString("base")
        val still = HashSet<String>()
        for (k in others.keys()) others.getJSONObject(k).takeIf { it.getString("base") == base }?.getJSONArray("tiles")?.let { a ->
            for (i in 0 until a.length()) still += a.getString(i)
        }
        val tiles = gone.getJSONArray("tiles")
        return (0 until tiles.length()).map { tiles.getString(it) }.filter { it !in still }
    }

    /** Points along the geodesic from a to b, about `step` meters apart (at least two). */
    fun profilePoints(lat1: Double, lon1: Double, lat2: Double, lon2: Double, step: Double): Pair<List<Pair<Double, Double>>, Double> {
        val line = Geodesy.inverse(lat1, lon1, lat2, lon2)
        val n = max(1, ceil(line.distance / step).toInt())
        val each = line.distance / n
        val pts = (0..n).map { i -> if (i == 0) lat1 to lon1 else if (i == n) lat2 to lon2 else Geodesy.direct(lat1, lon1, line.bearing, i * each) }
        return pts to each
    }

    /**
     * The line of sight over a sampled profile: the Earth's curvature as a bulge over the chord (radius
     * k·R), the straight line from the shooter's eye to the target point, the worst clearance and where.
     */
    data class Sight(val worstIndex: Int, val clear: Boolean, val terrain: DoubleArray)

    fun sight(ground: DoubleArray, step: Double, shooterAbove: Double, targetAbove: Double, k: Double = SIGHT_K): Sight {
        val e = ground.size - 1
        val d = e * step
        val kr2 = 2 * k * EARTH_R
        val terrain = DoubleArray(ground.size) { i -> ground[i] + (i * step) * (d - i * step) / kr2 }
        val top0 = ground[0] + shooterAbove
        val top1 = ground[e] + targetAbove
        var worst = -1
        var worstCl = Double.POSITIVE_INFINITY
        for (i in 1 until e) {
            if (terrain[i].isNaN()) continue
            val cl = top0 + (top1 - top0) * i / e - terrain[i]
            if (cl < worstCl) { worstCl = cl; worst = i }
        }
        return Sight(worst, worst < 0 || worstCl > 0, terrain)
    }

    /**
     * The geometry of a shot from the shooter's eye to the target point. Heights are above sea level.
     *
     * @property angle above (+) or below the shooter's horizontal, with the Earth's curvature (no refraction:
     *   the bullet goes to the real point).
     */
    data class Geometry(val horizontal: Double, val lineOfSight: Double, val heightDifference: Double, val angle: Double, val bearing: Double)

    fun geometry(lat1: Double, lon1: Double, eye: Double, lat2: Double, lon2: Double, aim: Double): Geometry {
        val line = Geodesy.inverse(lat1, lon1, lat2, lon2)
        val d = line.distance
        val dh = aim - eye
        val drop = d * d / (2 * EARTH_R)                  // the target sits this much below a flat-Earth view
        val rise = dh - drop
        return Geometry(d, sqrt(d * d + rise * rise), dh, atan2(rise, d), line.bearing)
    }
}
