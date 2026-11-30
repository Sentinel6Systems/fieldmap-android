package io.github.sentinel6systems.fieldmap.ballistics

import kotlin.math.PI
import kotlin.math.roundToInt

/** Something the shooter should know about a solution. */
sealed class Warning {
    data class BelowEnergy(val min: Double) : Warning()
    data class BelowVelocity(val min: Double) : Warning()
    /** Slower than Mach 1.2: the drag changes fast here and the solution is less reliable. */
    object Transonic : Warning()
    data class Unstable(val sg: Double) : Warning()
    data class Marginal(val sg: Double) : Warning()
    /** Spin drift is on but the bullet's length or the twist is missing. */
    object NoSpinDrift : Warning()
}

/** A correction in one angular unit, and in clicks of the turret when the unit is the turret's. */
data class Dial(val radians: Double) {
    fun inUnit(u: AngleUnit) = radians / u.radians
    fun clicks(click: Double, u: AngleUnit): Int = if (click > 0) (radians / (click * u.radians)).roundToInt() else 0
}

/**
 * The answer for one shot.
 *
 * @property bracket windage for each wind speed of the bracket, full value from the right, without spin drift:
 *   what the wind alone needs.
 * @property lead how far ahead of a target moving across at the given speed, as an angle; null without a speed.
 */
data class Solution(
    val point: Point,
    val elevation: Dial,
    val windage: Dial,
    val bracket: List<Pair<Double, Dial>>,
    val lead: Dial?,
    val stability: Double?,
    val warnings: List<Warning>,
)

/** One line of the drop table. */
data class CardRow(val point: Point, val elevation: Dial, val wind: Dial)

/** The zero: its bore angle, the path near it, and the point-blank range. */
data class ZeroInfo(
    val angle: Double,
    val path: List<Point>,
    val pointBlank: Solver.PointBlank,
    val bestPointBlank: Solver.PointBlank,
)

/** From the person's rifle, load and conditions to the numbers on the screen. */
object Calculator {
    /**
     * Zero angles already found, by rifle, load and the zero's air: the search runs the path many times, and the
     * Shoot panel and the range card ask again for the same zero on every change.
     */
    private val zeros = object : LinkedHashMap<Triple<Rifle, Load, Atmosphere>, Double>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Triple<Rifle, Load, Atmosphere>, Double>) = size > 16
    }

    /** The bore angle of the rifle's zero with this load, in its own air: see [Solver.zeroAngle]. */
    fun zeroAngle(r: RifleProfile, l: LoadProfile): Double {
        val key = Triple(r.rifle(), l.load(), r.zeroAir)
        synchronized(zeros) { zeros[key]?.let { return it } }
        val angle = Solver(key.first, key.second).zeroAngle(key.third)
        synchronized(zeros) { zeros[key] = angle }
        return angle
    }

    private fun solver(r: RifleProfile, l: LoadProfile, s: BallisticsSettings) =
        Solver(r.rifle(), l.load(), Options(spinDrift = s.spinDrift))

    private fun shot(c: Conditions, windSpeed: Double = c.windSpeed, windFrom: Double = c.windFrom) =
        Shot(c.atmosphere, c.lookAngle, windSpeed, windFrom)

    /** The solution at the conditions' distance; null when the bullet does not get there or an input is impossible. */
    fun solve(r: RifleProfile, l: LoadProfile, c: Conditions, s: BallisticsSettings): Solution? = runCatching {
        val sv = solver(r, l, s)
        val zero = zeroAngle(r, l)
        val p = sv.solve(shot(c), zero, c.range) ?: return null
        // The wind alone: the same shot without wind and with each bracket speed from the right, without spin drift.
        val plain = Solver(r.rifle(), l.load(), Options(spinDrift = false))
        val calm = plain.solve(shot(c, 0.0), zero, c.range) ?: return null
        val bracket = s.bracket.map { w -> w to Dial((plain.solve(shot(c, w, PI / 2), zero, c.range) ?: return null).windageCorrection - calm.windageCorrection) }
        val sg = sv.stability(c.atmosphere, l.load().velocityAt(c.temperature))
        val warnings = buildList {
            if (l.minEnergy > 0 && p.energy < l.minEnergy) add(Warning.BelowEnergy(l.minEnergy))
            if (l.minVelocity > 0 && p.velocity < l.minVelocity) add(Warning.BelowVelocity(l.minVelocity))
            if (p.mach < 1.2) add(Warning.Transonic)
            if (sg != null && sg < 1.0) add(Warning.Unstable(sg)) else if (sg != null && sg < 1.4) add(Warning.Marginal(sg))
            if (s.spinDrift && sg == null) add(Warning.NoSpinDrift)
        }
        val lead = if (c.targetSpeed > 0) Dial(c.targetSpeed * p.time / c.range) else null
        Solution(p, Dial(p.elevation), Dial(p.windageCorrection), bracket, lead, sg, warnings)
    }.getOrNull()

    /** The zero in its own air: the path at `ranges`, and the point-blank range for the load's kill zone. */
    fun zero(r: RifleProfile, l: LoadProfile, ranges: List<Double>): ZeroInfo? = runCatching {
        val sv = Solver(r.rifle(), l.load(), Options(spinDrift = false))
        val angle = zeroAngle(r, l)
        val path = sv.solve(Shot(r.zeroAir), angle, ranges).filterNotNull()
        ZeroInfo(angle, path, sv.pointBlank(angle, l.killZone, r.zeroAir), sv.pointBlank(sv.bestPointBlankAngle(l.killZone, r.zeroAir), l.killZone, r.zeroAir))
    }.getOrNull()

    /** The drop table: every `step` from `start` to `end`, the table's wind full value from the right. */
    fun card(r: RifleProfile, l: LoadProfile, c: Conditions, s: BallisticsSettings): List<CardRow> = runCatching {
        val sv = solver(r, l, s)
        val zero = zeroAngle(r, l)
        val ranges = generateSequence(s.cardStart) { it + s.cardStep }.takeWhile { it <= s.cardEnd + 1e-6 }.take(200).toList()
        val still = sv.solve(shot(c, 0.0), zero, ranges)
        val plain = Solver(r.rifle(), l.load(), Options(spinDrift = false))
        val calm = plain.solve(shot(c, 0.0), zero, ranges)
        val windy = plain.solve(shot(c, s.cardWind, PI / 2), zero, ranges)
        ranges.indices.mapNotNull { i ->
            val p = still[i] ?: return@mapNotNull null
            val w = (windy[i]?.windageCorrection ?: return@mapNotNull null) - (calm[i]?.windageCorrection ?: 0.0)
            CardRow(p, Dial(p.elevation), Dial(w))
        }
    }.getOrDefault(emptyList())
}
