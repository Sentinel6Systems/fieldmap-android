package io.github.sentinel6systems.fieldmap.ballistics

import kotlin.math.PI

/**
 * The calculator works in SI units (m, s, kg, K, Pa, rad) throughout; these are the factors to and
 * from the units on the screen. Multiply to get SI, divide to get the screen unit.
 */
object Units {
    const val YARD = 0.9144
    const val FOOT = 0.3048
    const val INCH = 0.0254
    const val CM = 0.01
    const val FPS = 0.3048
    const val MPH = 0.44704
    const val KMH = 1 / 3.6
    const val GRAIN = 6.479891e-5
    const val GRAM = 0.001
    const val FOOT_POUND = 1.3558179483314004
    const val INCH_HG = 3386.389
    const val HPA = 100.0

    /** A true minute of angle (1.047 in at 100 yd), in radians. */
    const val MOA = PI / 10800
    /** A milliradian. */
    const val MIL = 0.001
    const val DEGREE = PI / 180

    /** BC in lb/in², the unit makers publish it in, to kg/m². */
    const val BC_LB_IN2 = 0.45359237 / (0.0254 * 0.0254)

    fun fahrenheitToKelvin(f: Double) = (f - 32) * 5 / 9 + 273.15
    fun kelvinToFahrenheit(k: Double) = (k - 273.15) * 9 / 5 + 32
    fun celsiusToKelvin(c: Double) = c + 273.15
}
