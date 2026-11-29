package io.github.sentinel6systems.fieldmap.ballistics

import java.util.Locale
import kotlin.math.abs

/**
 * The drop table as lines of fixed-width text, the same on the screen and on paper: the range, the
 * dope (the elevation correction), the wind correction and the velocity. In the correction units
 * chosen in Setup: MOA, MIL, or both side by side (the turret's first).
 */
object DropTable {
    fun table(rows: List<CardRow>, r: RifleProfile, l: LoadProfile, s: BallisticsSettings): List<String> {
        val f = Format(s.metric)
        val units = when (s.correction) {
            CorrectionUnits.MOA -> listOf(AngleUnit.MOA)
            CorrectionUnits.MIL -> listOf(AngleUnit.MIL)
            CorrectionUnits.BOTH -> listOf(r.turret, if (r.turret == AngleUnit.MOA) AngleUnit.MIL else AngleUnit.MOA)
        }
        val out = ArrayList<String>()
        out += String.format(Locale.US, "%5s", f.distanceUnit) + units.joinToString("") { String.format(Locale.US, " %6s", it.title) } +
            units.joinToString("") { String.format(Locale.US, " %6s", if (units.size == 1) "Wind" else "W ${it.title}") } + String.format(Locale.US, " %6s", f.velocityUnit)
        for (row in rows) {
            val p = row.point
            out += String.format(Locale.US, "%5.0f", f.distanceOut(p.range)) +
                units.joinToString("") { String.format(Locale.US, " %6.1f", tidy(row.elevation.inUnit(it), 1)) } +
                units.joinToString("") { String.format(Locale.US, " %6.1f", abs(row.wind.inUnit(it))) } +
                String.format(Locale.US, " %6.0f", f.velocityOut(p.velocity))
        }
        return out
    }

    /** Rounded to the shown digits first, so that a hair below zero prints as 0.0 and not as -0.0. */
    private fun tidy(v: Double, digits: Int): Double {
        val scale = Math.pow(10.0, digits.toDouble())
        return Math.round(v * scale) / scale + 0.0
    }

    /** The lines over the table: what it is for. */
    fun header(r: RifleProfile, l: LoadProfile, c: Conditions, s: BallisticsSettings): List<String> {
        val f = Format(s.metric)
        return listOf(
            "${r.name} · ${l.name}",
            "${f.field(l.weight / Units.GRAIN, 0)} gr · ${l.drag.name} ${f.field(l.bc, 3)} · ${f.velocity(l.muzzleVelocity)} · Zero ${f.distance(r.zeroRange)} · Sight ${f.small(r.sightHeight)}",
            "${f.temperature(c.temperature)} · ${f.pressure(c.stationPressure)} station · ${f.field(c.humidity * 100, 0)} % · Wind ${f.speed(s.cardWind)} full value" +
                if (c.lookAngle != 0.0) String.format(Locale.US, " · Angle %+.0f°", c.lookAngle / Units.DEGREE) else "",
        )
    }
}
