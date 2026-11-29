package io.github.sentinel6systems.fieldmap.ballistics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Where a VHF or UHF radio can probably reach from a point: a Kotlin port of the radio coverage of
 * fieldmap-server's terrain tools (print/src/terrain/core.js: fspl, knifeEdgeLoss, pathClass,
 * radioArea, and the drawing's link margin), so that the app and the map in the browser agree.
 *
 * Terrain only: free-space loss (ITU-R P.525) plus single knife-edge diffraction over the worst
 * obstacle (ITU-R P.526). No trees, buildings, reflections or ducting.
 */
object Radio {
    private const val C = 299792458.0
    /** Earth radius factor for radio with standard refraction. */
    const val K = 4.0 / 3.0

    /** A path's class. */
    const val NONE: Byte = 0          // outside the radius, or no elevation data
    const val CLEAR: Byte = 1         // line of sight, 60 % of the first Fresnel zone clear
    const val MARGINAL: Byte = 2      // line of sight, the zone partly blocked
    const val DIFFRACTION: Byte = 3   // one obstruction, up to 20 dB
    const val BLOCKED: Byte = 4       // more than 20 dB
    const val RIDGES: Byte = 5        // two or more separate obstructions

    /** Free-space basic transmission loss, dB (ITU-R P.525): 32.45 + 20 log f(MHz) + 20 log d(km). */
    fun fspl(metres: Double, mhz: Double) = 32.45 + 20 * log10(mhz) + 20 * log10(metres / 1000)

    /** Single knife-edge diffraction loss J(ν), dB (ITU-R P.526 eq. 31); 0 for ν ≤ -0.78. */
    fun knifeEdgeLoss(nu: Double) = if (nu <= -0.78) 0.0 else 6.9 + 20 * log10(sqrt((nu - 0.1) * (nu - 0.1) + 1) + nu - 0.1)

    fun wattsToDbm(watts: Double) = 10 * log10(watts * 1000)

    /** The class of a path from its worst point: ν there, the clearance and the Fresnel radius (m), and how many stretches of ground cut the line. */
    fun pathClass(nu: Double, clearance: Double, fresnel: Double, runs: Int, any: Boolean): Byte = when {
        nu < 0 -> if (clearance >= 0.6 * fresnel || !any) CLEAR else MARGINAL
        runs >= 2 -> RIDGES
        knifeEdgeLoss(nu) > 20 -> BLOCKED
        else -> DIFFRACTION
    }

    /**
     * Coverage along radials from the grid's centre: enough radials that neighbours are at most one
     * cell apart at the edge, samples one cell apart along each.
     * `cls` and `loss` (free-space plus diffraction, dB) are indexed [radial * samples + sample];
     * sample s is (s + 1) × res from the centre. Radial 0 points north, and they go clockwise.
     */
    class Area(val radials: Int, val samples: Int, val cls: ByteArray, val loss: FloatArray)

    /**
     * @param tx the transmitter's antenna above the ground at the centre, m.
     * @param rx the receiver's antenna above the ground wherever it is, m.
     */
    fun area(g: Viewshed.Grid, h: FloatArray, tx: Double, rx: Double, mhz: Double, k: Double = K): Area {
        val n = g.n; val c = g.c; val res = g.res
        val cells = min(floor(g.radius / res).toInt(), c)
        val radials = max(8, ceil(2 * PI * cells).toInt())
        val cls = ByteArray(radials * cells)
        val loss = FloatArray(radials * cells) { Float.NaN }
        val z0 = h[c * n + c]
        if (z0.isNaN() || cells == 0) return Area(radials, cells, cls, loss)
        fun at(x: Double, y: Double): Double {          // between the grid's cells
            var x0 = floor(x).toInt(); var y0 = floor(y).toInt()
            var dx = x - x0; var dy = y - y0
            if (x0 >= n - 1) { x0 = n - 2; dx = 1.0 }
            if (y0 >= n - 1) { y0 = n - 2; dy = 1.0 }
            val i = y0 * n + x0
            return (h[i] * (1 - dx) + h[i + 1] * dx) * (1 - dy) + (h[i + n] * (1 - dx) + h[i + n + 1] * dx) * dy
        }
        val kR2 = 2 * k * Terrain.EARTH_R
        val lambda = C / (mhz * 1e6)
        // Heights with the earth's curve applied, so that the path is a straight line.
        val ze = DoubleArray(cells + 1)
        val free = DoubleArray(cells + 1) { if (it == 0) 0.0 else fspl(it * res, mhz) }
        val inv = DoubleArray(cells + 1) { if (it == 0) 0.0 else 1.0 / it }
        val ht = z0 + tx
        for (r in 0 until radials) {
            val th = 2 * PI * r / radials
            val sx = sin(th); val sy = -cos(th)            // the grid's rows run south
            var valid = cells
            for (s in 1..cells) {
                val z = at(c + sx * s, c + sy * s)
                if (z.isNaN()) { valid = s - 1; break }
                ze[s] = z - (s * res) * (s * res) / kR2
            }
            for (e in 1..valid) {
                val slope = (ze[e] + rx - ht) / e
                // The worst point is the largest -cl|cl| / (i (e - i)), which orders points as ν does.
                var best = Double.NEGATIVE_INFINITY; var bi = -1; var runs = 0; var inRun = false
                for (i in 1 until e) {
                    val cl = ht + slope * i - ze[i]
                    val score = -cl * abs(cl) * inv[i] * inv[e - i]
                    if (score > best) { best = score; bi = i }
                    if (cl < 0) { if (!inRun) { runs++; inRun = true } } else inRun = false
                }
                val cell = r * cells + e - 1
                if (bi < 0) { cls[cell] = CLEAR; loss[cell] = free[e].toFloat(); continue }
                val cl = ht + slope * bi - ze[bi]
                val fresnel = sqrt(lambda * bi * (e - bi) * res / e)
                val nu = -cl / fresnel * sqrt(2.0)
                cls[cell] = pathClass(nu, cl, fresnel, runs, true)
                loss[cell] = (free[e] + knifeEdgeLoss(nu)).toFloat()
            }
        }
        return Area(radials, cells, cls, loss)
    }

    /** The coverage on the map's own pixels: each pixel's class and loss. */
    class Picture(val frame: Viewshed.Frame, val cls: ByteArray, val loss: FloatArray)

    fun picture(g: Viewshed.Grid, a: Area): Picture {
        val size = Viewshed.rasterSize(g)
        val cls = ByteArray(size)
        val loss = FloatArray(size) { Float.NaN }
        val frame = Viewshed.raster(g) { pixel, x, y ->
            val s = (hypot(x, y) / g.res).roundToInt() - 1
            if (s >= a.samples) return@raster
            // At the transmitter itself: clear, with nothing lost.
            if (s < 0) { cls[pixel] = CLEAR; loss[pixel] = 0f; return@raster }
            val r = Math.floorMod((atan2(x, y) / (2 * PI) * a.radials).roundToInt(), a.radials)
            cls[pixel] = a.cls[r * a.samples + s]
            loss[pixel] = a.loss[r * a.samples + s]
        }
        return Picture(frame, cls, loss)
    }

    /**
     * The link budget: what is left of the signal at the receiver's sensitivity, as the map in the
     * browser colours it with Color by Link Margin.
     * @property power W. @property txGain dBi. @property rxGain dBi. @property cable dB. @property sensitivity dBm.
     */
    data class Budget(val power: Double = 5.0, val txGain: Double = -2.0, val rxGain: Double = -2.0, val cable: Double = 0.0, val sensitivity: Double = -116.0) {
        /** The received level without the path's loss, dBm. */
        val base get() = wattsToDbm(max(1e-6, power)) + txGain + rxGain - cable

        /** The margin over the sensitivity for a path with this loss, dB. */
        fun margin(loss: Double) = base - loss - sensitivity
    }

    /**
     * How a pixel is coloured: CLEAR, MARGINAL, DIFFRACTION, or NONE for no colour. Without a budget
     * by the path's class; with one by the margin: 20 dB or more, 10 to 20, 0 to 10, less (or two ridges).
     */
    fun shade(cls: Byte, loss: Float, budget: Budget?): Byte {
        if (cls == NONE) return NONE
        if (budget == null) return if (cls <= DIFFRACTION) cls else NONE
        if (cls == RIDGES) return NONE
        val margin = budget.margin(loss.toDouble())
        return if (margin >= 20) CLEAR else if (margin >= 10) MARGINAL else if (margin >= 0) DIFFRACTION else NONE
    }
}
