package io.github.sentinel6systems.fieldmap.ballistics

import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * The shot angle from the phone laid along the barrel, its top toward the target: the angle of the phone's
 * long edge (its y axis) to the horizontal. A phone at rest measures "up" with its gravity sensor or
 * accelerometer, so the angle is the part of "up" along the long edge against the rest. How the phone is
 * turned about the barrel (screen up, or on its side against the stock) does not change it.
 */
object Tilt {
    /** The angle in radians from one reading (x, y, z in the phone's axes); + is the top of the phone up. */
    fun angle(x: Double, y: Double, z: Double): Double = atan2(y, sqrt(x * x + z * z))

    /**
     * Readings averaged over a short time, so that a hand's shake evens out. The angle is null until
     * there are enough of them.
     */
    class Average(private val size: Int = 25) {
        private val xs = ArrayDeque<Triple<Double, Double, Double>>()

        fun add(x: Double, y: Double, z: Double) {
            xs.addLast(Triple(x, y, z))
            while (xs.size > size) xs.removeFirst()
        }

        val angle: Double?
            get() = if (xs.size < size) null
            else angle(xs.sumOf { it.first }, xs.sumOf { it.second }, xs.sumOf { it.third })
    }
}
