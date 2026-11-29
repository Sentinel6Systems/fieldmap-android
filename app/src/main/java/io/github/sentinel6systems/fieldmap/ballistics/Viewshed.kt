package io.github.sentinel6systems.fieldmap.ballistics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * What can be seen from a point: a Kotlin port of the viewshed of fieldmap-server's terrain tools
 * (print/src/terrain/core.js: gridSpec, buildGrid, viewshed, toMercator), so that the app and the
 * map in the browser give the same answer from the same elevation data.
 *
 * Heights are metres above sea level. The earth's curve, with refraction, is an earth of radius
 * k × 6,371 km: a point at distance d sits d² / (2 k R) lower than on a flat earth.
 */
object Viewshed {
    private const val A = 6378137.0
    private const val E2 = 0.00669437999014       // WGS 84
    private const val D2R = PI / 180

    /** A cell's answer. */
    const val NONE: Byte = 0          // outside the radius, or no elevation data
    const val HIDDEN: Byte = 1
    const val GROUND: Byte = 2        // the ground there is seen
    const val TARGET: Byte = 3        // the ground is hidden, a target standing on it is seen

    /**
     * A square grid of cells `res` metres apart, centred on a point and large enough for a circle of
     * `radius` metres. Cell (i, j): i east from the west edge, j south from the north edge; the centre
     * cell is (c, c). x = (i - c) res east, y = (c - j) res north.
     */
    class Grid(val lat0: Double, val lon0: Double, val radius: Double, val res: Double) {
        val c = ceil(radius / res).toInt()
        val n = 2 * c + 1
        // Radii of curvature of the ellipsoid at the centre: along the meridian, and across it.
        private val m: Double
        private val nn: Double
        init {
            val s = sin(lat0 * D2R)
            val w = 1 - E2 * s * s
            m = A * (1 - E2) / (w * sqrt(w))
            nn = A / sqrt(w)
        }

        fun lat(y: Double) = lat0 + y / m / D2R
        fun lon(x: Double, lat: Double) = lon0 + x / (nn * cos(lat * D2R)) / D2R
        fun x(lon: Double, lat: Double) = (lon - lon0) * D2R * nn * cos(lat * D2R)
        fun y(lat: Double) = (lat - lat0) * D2R * m

        /** West, south, east, north: the box of the grid with a cell to spare. */
        val bounds: DoubleArray = run {
            val half = c * res + res
            val north = lat(half); val south = lat(-half)
            val wide = max(abs(lon(half, north) - lon0), abs(lon(half, south) - lon0))
            doubleArrayOf(lon0 - wide, south, lon0 + wide, north)
        }
    }

    /** The zoom whose pixels are no coarser than `res` metres, within the source's zooms. */
    fun zoomFor(lat: Double, res: Double, minZoom: Int, maxZoom: Int): Int {
        for (z in minZoom..maxZoom) if (Terrain.pixelMeters(lat, z) <= res * 1.05) return z
        return maxZoom
    }

    /** The grid's heights from a sampler: n × n, row 0 at the north edge; NaN where there is no data. */
    fun heights(g: Grid, sampler: Terrain.Sampler): FloatArray {
        val h = FloatArray(g.n * g.n)
        for (j in 0 until g.n) {
            val la = g.lat((g.c - j) * g.res)
            for (i in 0 until g.n) h[j * g.n + i] = sampler.height(la, g.lon((i - g.c) * g.res, la)).toFloat()
        }
        return h
    }

    /**
     * The viewshed over a grid by R2 ray casting: one ray from the observer to every cell on the edge
     * of the grid; along a ray the height between two cells is interpolated, and the steepest slope
     * so far is the horizon. Each cell takes the answer of the ray that passes closest to its centre.
     *
     * @param observer the eye's height above the ground at the centre, m.
     * @param target the height of what is looked for above the ground, m; 0: the ground itself.
     * @return n × n answers (NONE, HIDDEN, GROUND, TARGET).
     */
    fun compute(g: Grid, h: FloatArray, observer: Double, target: Double, k: Double = Terrain.SIGHT_K): ByteArray {
        val n = g.n; val c = g.c; val res = g.res
        val out = ByteArray(n * n)
        val z0 = h[c * n + c]
        if (z0.isNaN()) return out
        val eye = z0 + observer
        val kR2 = 2 * k * Terrain.EARTH_R
        val rMax = min(g.radius, c * res)
        val r2Max = (rMax / res).pow(2)
        // Heights with the earth's curve applied, from the eye's own height.
        val he = FloatArray(n * n)
        for (j in 0 until n) for (i in 0 until n) {
            val cells2 = ((i - c) * (i - c) + (j - c) * (j - c)).toDouble()
            he[j * n + i] = (h[j * n + i] - cells2 * res * res / kR2 - eye).toFloat()
            if (cells2 <= r2Max && !h[j * n + i].isNaN()) out[j * n + i] = HIDDEN
        }
        out[c * n + c] = GROUND
        val best = FloatArray(n * n) { Float.POSITIVE_INFINITY }
        best[c * n + c] = -1f
        fun ray(ei: Int, ej: Int) {
            val dx = ei - c; val dy = ej - c
            val steps = max(abs(dx), abs(dy))
            if (steps == 0) return
            val xMajor = abs(dx) >= abs(dy)
            val sx = dx.toDouble() / steps; val sy = dy.toDouble() / steps
            val stride = hypot(sx, sy)
            var horizon = Double.NEGATIVE_INFINITY
            for (t in 1..steps) {
                val fx = c + sx * t; val fy = c + sy * t
                // Between the two cells the ray passes, across its minor axis.
                val hz: Double; val ci: Int; val cj: Int; val off: Double
                if (xMajor) {
                    val y0 = floor(fy).toInt(); val w = fy - y0; val x = fx.roundToInt()
                    val a = he[y0 * n + x]; val b = if (w > 1e-9) he[(y0 + 1) * n + x] else a
                    hz = a + (b - a) * w; ci = x; cj = fy.roundToInt(); off = abs(fy - cj)
                } else {
                    val x0 = floor(fx).toInt(); val w = fx - x0; val y = fy.roundToInt()
                    val a = he[y * n + x0]; val b = if (w > 1e-9) he[y * n + x0 + 1] else a
                    hz = a + (b - a) * w; ci = fx.roundToInt(); cj = y; off = abs(fx - ci)
                }
                if (hz.isNaN()) continue
                val d = t * stride
                val slope = hz / d
                val cell = cj * n + ci
                if (out[cell] != NONE && off < best[cell]) {
                    best[cell] = off.toFloat()
                    out[cell] = if (slope >= horizon) GROUND else if (target > 0 && (hz + target) / d >= horizon) TARGET else HIDDEN
                }
                if (slope > horizon) horizon = slope
            }
        }
        for (e in 0 until n) { ray(e, 0); ray(e, n - 1); ray(0, e); ray(n - 1, e) }
        return out
    }

    /** Where a picture lies on the map: Web Mercator pixels, row 0 at the north, and the box they cover. */
    class Frame(val width: Int, val height: Int, val west: Double, val south: Double, val east: Double, val north: Double)

    /** The answers as a picture for the map. */
    class Picture(val frame: Frame, val cells: ByteArray)

    private fun mercY(lat: Double) = (1 - asinh(tan(lat * D2R)) / PI) / 2
    private fun mercLat(y: Double) = atan(sinh(PI * (1 - 2 * y))) / D2R

    /**
     * The map's own pixels over a grid, at the zoom whose pixels are about one cell: `put` is told each
     * pixel's place in the picture and where its middle is on the grid (metres east and north of the centre).
     */
    fun raster(g: Grid, put: (pixel: Int, x: Double, y: Double) -> Unit): Frame {
        val z = max(0, (ln(2 * PI * A * cos(g.lat0 * D2R) / (Terrain.TILE * g.res)) / ln(2.0)).roundToInt())
        val world = Terrain.TILE * 2.0.pow(z)
        val (w0, s0, e0, n0) = g.bounds
        val x0 = floor((w0 + 180) / 360 * world).toInt(); val x1 = ceil((e0 + 180) / 360 * world).toInt()
        val y0 = floor(mercY(n0) * world).toInt(); val y1 = ceil(mercY(s0) * world).toInt()
        val width = x1 - x0; val height = y1 - y0
        for (py in 0 until height) {
            val lat = mercLat((y0 + py + 0.5) / world)
            val y = g.y(lat)
            for (px in 0 until width) put(py * width + px, g.x((x0 + px + 0.5) / world * 360 - 180, lat), y)
        }
        return Frame(width, height, x0 / world * 360 - 180, mercLat(y1 / world), x1 / world * 360 - 180, mercLat(y0 / world))
    }

    /** How many pixels the picture of a grid has: for the arrays `raster` fills. */
    fun rasterSize(g: Grid): Int = raster(g) { _, _, _ -> }.let { it.width * it.height }

    /** The grid's answers on the map's own pixels. */
    fun picture(g: Grid, cells: ByteArray): Picture {
        val data = ByteArray(rasterSize(g))
        val frame = raster(g) { pixel, x, y ->
            val i = (x / g.res).roundToInt() + g.c
            val j = g.c - (y / g.res).roundToInt()
            if (i in 0 until g.n && j in 0 until g.n) data[pixel] = cells[j * g.n + i]
        }
        return Picture(frame, data)
    }

    /** How much of the circle is seen: the cells with data, and of them those whose ground, or only a target, is seen. */
    class Share(val cells: Int, val ground: Int, val target: Int)

    fun share(cells: ByteArray): Share {
        var all = 0; var ground = 0; var target = 0
        for (v in cells) { if (v != NONE) all++; if (v == GROUND) ground++ else if (v == TARGET) target++ }
        return Share(all, ground, target)
    }
}
