package io.github.sentinel6systems.fieldmap.ballistics

import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * The air the bullet flies through: temperature, station pressure (the pressure where the shooter is,
 * not corrected to sea level) and relative humidity, 0 to 1.
 */
data class Atmosphere(val temperature: Double, val pressure: Double, val humidity: Double = 0.0) {
    /** Air density, kg/m³: dry air and water vapor as ideal gases. */
    val density: Double get() {
        val vapor = humidity.coerceIn(0.0, 1.0) * saturationVaporPressure(temperature)
        return ((pressure - vapor) * DRY_AIR + vapor * WATER) / (GAS_CONSTANT * temperature)
    }

    /** The speed of sound, m/s, from the temperature (humidity's small effect is left out). */
    val speedOfSound: Double get() = sqrt(1.4 * 287.05 * temperature)

    companion object {
        private const val GAS_CONSTANT = 8.314462618
        private const val DRY_AIR = 0.0289652      // kg/mol
        private const val WATER = 0.018016         // kg/mol
        private const val LAPSE = 0.0065           // K/m, ICAO troposphere
        private const val EXPONENT = 5.25588       // g·M / (R·L)

        /** ICAO standard sea level: 15 °C, 1013.25 hPa, dry (ICAO Doc 7488). Density 1.2250 kg/m³. */
        val ICAO = Atmosphere(288.15, 101325.0)

        /** The density of Army Standard Metro (59 °F, 29.53 inHg, 78 % humidity), 0.0751265 lb/ft³. */
        const val ARMY_STANDARD_METRO_DENSITY = 1.2034

        /** The ICAO standard atmosphere at an altitude in meters above sea level. */
        fun standard(altitude: Double): Atmosphere {
            val t = 288.15 - LAPSE * altitude
            return Atmosphere(t, 101325.0 * (t / 288.15).pow(EXPONENT))
        }

        /** Station pressure from a weather report's sea-level pressure (altimeter setting) and the altitude. */
        fun stationPressure(seaLevel: Double, altitude: Double): Double = seaLevel * (1 - LAPSE * altitude / 288.15).pow(EXPONENT)

        /** Saturation vapor pressure over water, Pa (Buck, J. Appl. Meteor. 1981). */
        fun saturationVaporPressure(temperature: Double): Double {
            val c = temperature - 273.15
            return 611.21 * exp((18.678 - c / 234.5) * (c / (257.14 + c)))
        }
    }
}
