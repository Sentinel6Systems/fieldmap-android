package io.github.sentinel6systems.fieldmap.ballistics

import java.util.Locale
import kotlin.math.abs

/** The range card as lines of fixed-width text: the same on the screen and on paper. */
object RangeCard {
    fun table(rows: List<CardRow>, r: RifleProfile, l: LoadProfile, s: BallisticsSettings): List<String> {
        val f = Format(s.metric)
        val u = r.turret
        val digits = if (u == AngleUnit.MOA) 1 else 2
        val out = ArrayList<String>()
        out += String.format(Locale.US, "%6s %7s %5s %7s %8s %6s %7s %5s", f.distanceUnit, "Up ${u.title}", "Clk", "Wind", "Drop ${f.smallUnit}", f.velocityUnit, f.energyUnit, "s")
        for (row in rows) {
            val p = row.point
            out += String.format(
                Locale.US, "%6.0f %7.${digits}f %5d %7.${digits}f %8.1f %6.0f %7.0f %5.2f",
                f.distanceOut(p.range), tidy(row.elevation.inUnit(u), digits), row.elevation.clicks(r.clickElevation, u), abs(row.wind.inUnit(u)),
                tidy(f.smallOut(-p.drop), 1), f.velocityOut(p.velocity), f.energyOut(p.energy), p.time,
            )
        }
        return out
    }

    /** Rounded to the shown digits first, so that a hair below zero prints as 0.0 and not as -0.0. */
    private fun tidy(v: Double, digits: Int): Double {
        val scale = Math.pow(10.0, digits.toDouble())
        return Math.round(v * scale) / scale + 0.0
    }

    /** The lines over the table: what the card is for. */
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
