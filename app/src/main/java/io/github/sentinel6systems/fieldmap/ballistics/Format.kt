package io.github.sentinel6systems.fieldmap.ballistics

import java.util.Locale
import kotlin.math.abs

/**
 * Numbers as the screen shows them, in imperial units (the default) or metric. Bullet weight is
 * always in grains: that is how bullets are sold, in metric countries too.
 */
class Format(val metric: Boolean) {
    private fun n(v: Double, digits: Int) = String.format(Locale.US, "%,.${digits}f", v)

    val distanceUnit get() = if (metric) "m" else "yd"
    val smallUnit get() = if (metric) "cm" else "in"
    val velocityUnit get() = if (metric) "m/s" else "fps"
    val energyUnit get() = if (metric) "J" else "ft-lb"
    val temperatureUnit get() = if (metric) "°C" else "°F"
    val pressureUnit get() = if (metric) "hPa" else "inHg"
    val heightUnit get() = if (metric) "m" else "ft"
    val speedUnit get() = if (metric) "m/s" else "mph"

    // SI to the screen unit, and back. Each pair is exact inverses.
    fun distanceOut(m: Double) = m / if (metric) 1.0 else Units.YARD
    fun distanceIn(v: Double) = v * if (metric) 1.0 else Units.YARD
    fun smallOut(m: Double) = m / if (metric) Units.CM else Units.INCH
    fun smallIn(v: Double) = v * if (metric) Units.CM else Units.INCH
    fun velocityOut(v: Double) = v / if (metric) 1.0 else Units.FPS
    fun velocityIn(v: Double) = v * if (metric) 1.0 else Units.FPS
    fun energyOut(j: Double) = j / if (metric) 1.0 else Units.FOOT_POUND
    fun energyIn(v: Double) = v * if (metric) 1.0 else Units.FOOT_POUND
    fun temperatureOut(k: Double) = if (metric) k - 273.15 else Units.kelvinToFahrenheit(k)
    fun temperatureIn(v: Double) = if (metric) Units.celsiusToKelvin(v) else Units.fahrenheitToKelvin(v)
    fun pressureOut(pa: Double) = pa / if (metric) Units.HPA else Units.INCH_HG
    fun pressureIn(v: Double) = v * if (metric) Units.HPA else Units.INCH_HG
    fun heightOut(m: Double) = m / if (metric) 1.0 else Units.FOOT
    fun heightIn(v: Double) = v * if (metric) 1.0 else Units.FOOT
    fun speedOut(v: Double) = v / if (metric) 1.0 else Units.MPH
    fun speedIn(v: Double) = v * if (metric) 1.0 else Units.MPH

    fun distance(m: Double) = "${n(distanceOut(m), 0)} $distanceUnit"
    fun small(m: Double) = "${n(smallOut(m), 1)} $smallUnit"
    fun velocity(v: Double) = "${n(velocityOut(v), 0)} $velocityUnit"
    fun energy(j: Double) = "${n(energyOut(j), 0)} $energyUnit"
    fun temperature(k: Double) = "${n(temperatureOut(k), 0)} $temperatureUnit"
    fun pressure(pa: Double) = "${n(pressureOut(pa), if (metric) 0 else 2)} $pressureUnit"
    fun height(m: Double) = "${n(heightOut(m), 0)} $heightUnit"
    fun speed(v: Double) = "${n(speedOut(v), 0)} $speedUnit"
    fun time(s: Double) = "${n(s, 2)} s"

    /** An angle: 0.1 MOA or 0.01 MIL resolution, no sign. */
    fun angle(rad: Double, u: AngleUnit) = "${n(abs(rad / u.radians), if (u == AngleUnit.MOA) 1 else 2)} ${u.title}"

    /** A value in the screen unit for an input field: no grouping, trailing zeros dropped. */
    fun field(v: Double, digits: Int): String {
        val s = String.format(Locale.US, "%.${digits}f", v)
        return if (s.contains('.')) s.trimEnd('0').trimEnd('.') else s
    }

    companion object {
        fun up(rad: Double) = if (rad >= 0) "UP" else "DOWN"
        fun right(rad: Double) = if (rad >= 0) "RIGHT" else "LEFT"
        /**
         * A number typed in a field: "1,000.5" reads as US style; a single comma that is not followed by exactly
         * three digits ("0,25") is a decimal comma. Null when it is not a number.
         */
        fun parse(text: String): Double? {
            val t = text.trim().replace(" ", "")
            val decimalComma = t.count { it == ',' } == 1 && !t.contains('.') && t.substringAfter(',').length != 3
            val clean = if (decimalComma) t.replace(',', '.') else t.replace(",", "")
            return clean.toDoubleOrNull()?.takeIf { it.isFinite() }
        }
    }
}
