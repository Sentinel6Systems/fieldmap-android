package io.github.sentinel6systems.fieldmap.ballistics

import kotlin.math.abs
import kotlin.math.sign

/**
 * A monotone piecewise cubic through tabulated points (Fritsch and Carlson, "Monotone Piecewise Cubic
 * Interpolation", SIAM J. Numer. Anal. 17, 1980), with the usual shape-preserving end slopes. It follows
 * the drag tables smoothly without the overshoot a plain spline gives near Mach 1. Outside the table the
 * end values are held.
 */
class Pchip(private val x: DoubleArray, private val y: DoubleArray) {
    private val d = DoubleArray(x.size)

    init {
        require(x.size >= 3 && x.size == y.size) { "Pchip needs at least three points" }
        val n = x.size
        val h = DoubleArray(n - 1) { x[it + 1] - x[it] }
        val delta = DoubleArray(n - 1) { (y[it + 1] - y[it]) / h[it] }
        for (k in 1 until n - 1) {
            d[k] = if (delta[k - 1] * delta[k] <= 0) 0.0 else {
                val w1 = 2 * h[k] + h[k - 1]
                val w2 = h[k] + 2 * h[k - 1]
                (w1 + w2) / (w1 / delta[k - 1] + w2 / delta[k])
            }
        }
        d[0] = end(h[0], h[1], delta[0], delta[1])
        d[n - 1] = end(h[n - 2], h[n - 3], delta[n - 2], delta[n - 3])
    }

    /** The three-point end slope, kept to the shape of the data. */
    private fun end(h0: Double, h1: Double, m0: Double, m1: Double): Double {
        val s = ((2 * h0 + h1) * m0 - h0 * m1) / (h0 + h1)
        return when {
            sign(s) != sign(m0) -> 0.0
            sign(m0) != sign(m1) && abs(s) > abs(3 * m0) -> 3 * m0
            else -> s
        }
    }

    fun at(v: Double): Double {
        if (v <= x[0]) return y[0]
        if (v >= x[x.size - 1]) return y[y.size - 1]
        var lo = 0
        var hi = x.size - 1
        while (hi - lo > 1) { val mid = (lo + hi) ushr 1; if (x[mid] <= v) lo = mid else hi = mid }
        val h = x[hi] - x[lo]
        val t = (v - x[lo]) / h
        val t2 = t * t
        val t3 = t2 * t
        return (2 * t3 - 3 * t2 + 1) * y[lo] + (t3 - 2 * t2 + t) * h * d[lo] + (-2 * t3 + 3 * t2) * y[hi] + (t3 - t2) * h * d[hi]
    }
}
