package io.github.sentinel6systems.fieldmap.geo

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Where a position is on a route being navigated (Navigate Route): how far along the drawn line it
 * is, how far is left to the end, and how far it is off the line. The line is the route as drawn
 * (along roads where it follows them), lat to lon.
 */
object RouteProgress {
    /** Farther than this from the line, the position is off the route. */
    const val OFF_ROUTE_M = 50.0

    /** This close to the end (along the line), the route is done. */
    const val ARRIVED_M = 25.0

    /**
     * Where on the line a near place could equally be (a route out and back on the same road, or one
     * that crosses itself): within this of the nearest, the place nearest the last one along wins.
     */
    private const val SAME_M = 25.0

    class Where(val along: Double, val remaining: Double, val off: Double) {
        val offRoute get() = off > OFF_ROUTE_M
        val arrived get() = remaining <= ARRIVED_M && !offRoute
    }

    /** Where (lat, lon) is on `line`; `previous`: how far along it was last time, so that it does not jump to another part. Null without a line. */
    fun where(line: List<Pair<Double, Double>>, lat: Double, lon: Double, previous: Double? = null): Where? {
        if (line.size < 2) return null
        // A flat frame in meters about the position: good enough to find the nearest place on each piece.
        val kx = 111320.0 * cos(Math.toRadians(lat))
        val ky = 111320.0
        fun x(p: Pair<Double, Double>) = (p.second - lon) * kx
        fun y(p: Pair<Double, Double>) = (p.first - lat) * ky
        class Near(val along: Double, val off: Double)
        val near = ArrayList<Near>(line.size - 1)
        var start = 0.0
        for (i in 0 until line.size - 1) {
            val a = line[i]
            val b = line[i + 1]
            val piece = Arrows.inverse(a.first, a.second, b.first, b.second).first
            val ax = x(a); val ay = y(a)
            val dx = x(b) - ax; val dy = y(b) - ay
            val sq = dx * dx + dy * dy
            val t = if (sq == 0.0) 0.0 else ((-ax * dx - ay * dy) / sq).coerceIn(0.0, 1.0)
            near += Near(start + t * piece, hypot(ax + t * dx, ay + t * dy))
            start += piece
        }
        val nearest = near.minOf { it.off }
        val best = if (previous == null) near.minBy { it.off }
        else near.filter { it.off <= nearest + SAME_M }.minBy { abs(it.along - previous) }
        return Where(best.along, (start - best.along).coerceAtLeast(0.0), best.off)
    }
}
