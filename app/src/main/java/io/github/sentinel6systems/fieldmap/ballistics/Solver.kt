package io.github.sentinel6systems.fieldmap.ballistics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The trajectory of a bullet as a point mass (3 degrees of freedom): drag from a standard drag function
 * scaled by the BC and the air density, gravity, wind, and optionally the Earth's rotation, integrated
 * with the classical 4th-order Runge-Kutta method in time. The model is the one in McCoy, Modern Exterior
 * Ballistics (1999), ch. 5. Spin drift is added from Litz's published approximation (Applied Ballistics
 * for Long Range Shooting), with the gyroscopic stability from Miller's twist rule (Precision Shooting, 2005).
 *
 * Frame: x horizontal toward the target, y up, z to the right; the muzzle at the origin.
 */
class Solver(private val rifle: Rifle, private val load: Load, private val options: Options = Options(), private val step: Double = STEP) {

    /** The bore's angle above the line of sight that puts the bullet on the zero: level, no wind, in `zeroAir`. */
    fun zeroAngle(zeroAir: Atmosphere = Atmosphere.ICAO): Double {
        val r = rifle.zeroRange
        require(r > 0) { "Zero distance must be above 0" }
        val level = Shot(zeroAir)
        var angle = rifle.sightHeight / r
        repeat(40) {
            val p = path(level, angle, 0.0, listOf(r), spin = false, coriolis = false).firstOrNull()
                ?: throw IllegalArgumentException("The bullet does not reach the zero distance")
            val miss = rifle.zeroUp - p.drop
            angle += miss / r
            if (abs(miss) < 1e-6) return angle
        }
        return angle
    }

    /**
     * The bullet at each of `ranges` (meters along the line of sight, in any order) for one shot, with the
     * rifle zeroed at `zero` (from [zeroAngle]). Null for a distance the bullet does not reach.
     */
    fun solve(shot: Shot, zero: Double, ranges: List<Double>): List<Point?> {
        val sorted = ranges.sorted()
        val found = path(shot, zero, rifle.zeroRight / rifle.zeroRange, sorted, options.spinDrift, options.coriolis)
        val byRange = found.associateBy { it.range }
        return ranges.map { byRange[it] }
    }

    fun solve(shot: Shot, zero: Double, range: Double): Point? = solve(shot, zero, listOf(range))[0]

    /** Miller's gyroscopic stability factor in this air, or null when length, diameter or twist is not known. */
    fun stability(air: Atmosphere, velocity: Double = load.muzzleVelocity): Double? {
        if (load.length <= 0 || load.diameter <= 0 || rifle.twist <= 0) return null
        val d = load.diameter / Units.INCH
        val t = rifle.twist / load.diameter            // calibers per turn
        val l = load.length / load.diameter            // calibers
        val grains = load.mass / Units.GRAIN
        val sg = 30 * grains / (t * t * d.pow(3) * l * (1 + l * l))
        val fps = velocity / Units.FPS
        val tempF = Units.kelvinToFahrenheit(air.temperature)
        val inHg = air.pressure / Units.INCH_HG
        return sg * cbrt(fps / 2800) * ((tempF + 460) / (59 + 460)) * (29.92 / inHg)
    }

    // The integration. `angle`: bore above the line of sight; `side`: bore to the right of it.
    private fun path(shot: Shot, angle: Double, side: Double, ranges: List<Double>, spin: Boolean, coriolis: Boolean): List<Point> {
        if (ranges.isEmpty()) return emptyList()
        val air = shot.atmosphere
        val sound = air.speedOfSound
        val k = air.density * PI / (8 * load.bcIcao)    // drag at the muzzle's height: a = k · Cd(M) · |v| · v
        val t0 = air.temperature
        val theta = shot.lookAngle
        val ux = cos(theta); val uy = sin(theta)          // along the line of sight
        val nx = -sin(theta); val ny = cos(theta)         // up from it
        val sx = rifle.sightHeight * nx; val sy = rifle.sightHeight * ny   // the scope
        val wx = -shot.windSpeed * cos(shot.windFrom)
        val wz = -shot.windSpeed * sin(shot.windFrom)
        // The Earth's rotation in this frame (x toward the azimuth, y up, z right).
        var ox = 0.0; var oy = 0.0; var oz = 0.0
        if (coriolis && shot.azimuth != null && shot.latitude != null) {
            ox = EARTH_RATE * cos(shot.latitude) * cos(shot.azimuth)
            oy = EARTH_RATE * sin(shot.latitude)
            oz = -EARTH_RATE * cos(shot.latitude) * sin(shot.azimuth)
        }
        val sg = if (spin) stability(air) else null

        val v0 = load.velocityAt(air.temperature)
        val elevation = theta + angle
        val s = DoubleArray(6)                            // x, y, z, vx, vy, vz
        s[3] = v0 * cos(elevation) * cos(side); s[4] = v0 * sin(elevation); s[5] = v0 * cos(elevation) * sin(side)
        val d = DoubleArray(6)
        fun deriv(st: DoubleArray, out: DoubleArray) {
            val vx = st[3]; val vy = st[4]; val vz = st[5]
            val ax = vx - wx; val az = vz - wz
            val speed = sqrt(ax * ax + vy * vy + az * az)
            // The air thins and cools as the bullet climbs (ICAO lapse rate from the shooter's conditions).
            val temp = t0 - LAPSE * st[1]
            val ratio = (temp / t0).pow(EXPONENT - 1)
            val drag = k * ratio * load.drag.cd(speed / (sound * sqrt(temp / t0))) * speed
            out[0] = vx; out[1] = vy; out[2] = vz
            out[3] = -drag * ax - 2 * (oy * vz - oz * vy)
            out[4] = -drag * vy - GRAVITY - 2 * (oz * vx - ox * vz)
            out[5] = -drag * az - 2 * (ox * vy - oy * vx)
        }
        val k1 = DoubleArray(6); val k2 = DoubleArray(6); val k3 = DoubleArray(6); val k4 = DoubleArray(6); val tmp = DoubleArray(6)

        val out = ArrayList<Point>(ranges.size)
        var next = 0
        var t = 0.0
        var along = 0.0                                   // distance along the line of sight from the scope
        val prev = DoubleArray(6)
        while (next < ranges.size && t < MAX_TIME) {
            System.arraycopy(s, 0, prev, 0, 6)
            val prevAlong = along
            deriv(s, k1)
            for (i in 0..5) tmp[i] = s[i] + k1[i] * step / 2
            deriv(tmp, k2)
            for (i in 0..5) tmp[i] = s[i] + k2[i] * step / 2
            deriv(tmp, k3)
            for (i in 0..5) tmp[i] = s[i] + k3[i] * step
            deriv(tmp, k4)
            for (i in 0..5) s[i] += (k1[i] + 2 * k2[i] + 2 * k3[i] + k4[i]) * step / 6
            t += step
            along = (s[0] - sx) * ux + (s[1] - sy) * uy
            // Every distance passed in this step, by linear interpolation within it.
            while (next < ranges.size && along >= ranges[next]) {
                val f = (ranges[next] - prevAlong) / (along - prevAlong)
                for (i in 0..5) d[i] = prev[i] + (s[i] - prev[i]) * f
                val time = t - step + step * f
                val v = sqrt(d[3] * d[3] + d[4] * d[4] + d[5] * d[5])
                val drift = if (sg != null) spinDrift(sg, time) else 0.0
                out += Point(
                    range = ranges[next],
                    drop = (d[0] - sx) * nx + (d[1] - sy) * ny,
                    windage = d[2] + drift,
                    velocity = v,
                    energy = 0.5 * load.mass * v * v,
                    time = time,
                    mach = v / sound,
                    spinDrift = drift,
                )
                next++
            }
            val speed = sqrt(s[3] * s[3] + s[4] * s[4] + s[5] * s[5])
            if (speed < MIN_SPEED || s[1] < -MAX_FALL) break
        }
        return out
    }

    /** Litz: SD = 1.25 · (SG + 1.2) · t^1.83 inches, toward the twist. */
    private fun spinDrift(sg: Double, time: Double): Double =
        1.25 * (sg + 1.2) * time.pow(1.83) * Units.INCH * if (rifle.twistRight) 1 else -1

    /** The maximum point-blank range for a kill zone of `size` (its diameter): see [mpbr]. */
    data class PointBlank(val range: Double, val nearZero: Double?, val farZero: Double?, val peak: Double)

    /**
     * How far the path stays within ± size/2 of the line of sight, from the muzzle out, level, no wind, in `air`,
     * with the bore at `angle` above the line of sight. Also where it crosses the line of sight and its highest point.
     */
    fun pointBlank(angle: Double, size: Double, air: Atmosphere = Atmosphere.ICAO, limit: Double = 1500.0): PointBlank {
        val ranges = (1..limit.toInt()).map { it.toDouble() }
        val pts = path(Shot(air), angle, 0.0, ranges, spin = false, coriolis = false)
        var near: Double? = null
        var far: Double? = null
        var peak = -rifle.sightHeight
        var last = -rifle.sightHeight
        for (p in pts) {
            if (p.drop > size / 2 || p.drop < -size / 2) return PointBlank(p.range - 1, near, far, peak)
            if (last < 0 && p.drop >= 0 && near == null) near = p.range
            if (last >= 0 && p.drop < 0 && near != null && far == null) far = p.range
            peak = maxOf(peak, p.drop)
            last = p.drop
        }
        return PointBlank(pts.lastOrNull()?.range ?: 0.0, near, far, peak)
    }

    /** The bore angle that gives the longest point-blank range for a kill zone of `size`: the path peaks at size/2. */
    fun bestPointBlankAngle(size: Double, air: Atmosphere = Atmosphere.ICAO): Double {
        var lo = 0.0
        var hi = 0.02                                     // 20 mrad: far more than any rifle needs
        repeat(50) {
            val mid = (lo + hi) / 2
            val p = path(Shot(air), mid, 0.0, (1..1500).map { it.toDouble() }, spin = false, coriolis = false)
            if ((p.maxOfOrNull { it.drop } ?: 0.0) > size / 2) hi = mid else lo = mid
        }
        return lo
    }

    companion object {
        const val GRAVITY = 9.80665
        const val EARTH_RATE = 7.292115e-5               // rad/s
        /** The time step, s: halving it changes the drop at 1,000 yd by far less than 0.01 MOA (see the tests). */
        const val STEP = 0.0005
        private const val LAPSE = 0.0065
        private const val EXPONENT = 5.25588
        private const val MAX_TIME = 15.0
        private const val MIN_SPEED = 50.0
        private const val MAX_FALL = 3000.0
    }
}
