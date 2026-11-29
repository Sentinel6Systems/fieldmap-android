package io.github.sentinel6systems.fieldmap.ballistics

import kotlin.math.atan2

/**
 * The rifle and its scope. SI units: lengths in meters.
 *
 * @property sightHeight center of the bore to center of the scope.
 * @property zeroRange the distance the rifle is zeroed at.
 * @property twist rifling twist, meters per turn; 0 when not known (then no spin drift).
 * @property zeroUp a deliberate zero offset: the bullet hits this much high at the zero distance.
 * @property zeroRight the same, to the right.
 */
data class Rifle(
    val sightHeight: Double,
    val zeroRange: Double,
    val twist: Double = 0.0,
    val twistRight: Boolean = true,
    val zeroUp: Double = 0.0,
    val zeroRight: Double = 0.0,
)

/** The atmosphere a maker's BC is corrected to. Most use ICAO; some older tables use Army Standard Metro. */
enum class BcStandard { ICAO, ARMY_STANDARD_METRO }

/**
 * The cartridge. SI units: mass in kg, lengths in m, velocity in m/s.
 *
 * @property bc ballistic coefficient as published, lb/in², against `drag`.
 * @property length bullet length; 0 when not known (then no stability or spin drift).
 * @property velocityTemperature the temperature `muzzleVelocity` was measured at, K.
 * @property temperatureSensitivity change of muzzle velocity per kelvin, (m/s)/K; 0 = none.
 */
data class Load(
    val bc: Double,
    val drag: DragModel,
    val muzzleVelocity: Double,
    val mass: Double,
    val diameter: Double = 0.0,
    val length: Double = 0.0,
    val velocityTemperature: Double = 288.15,
    val temperatureSensitivity: Double = 0.0,
    val bcStandard: BcStandard = BcStandard.ICAO,
) {
    /** The BC against ICAO density, in kg/m². An Army Standard Metro BC is about 1.8 % higher for the same bullet. */
    val bcIcao: Double get() = bc * Units.BC_LB_IN2 *
        if (bcStandard == BcStandard.ARMY_STANDARD_METRO) Atmosphere.ARMY_STANDARD_METRO_DENSITY / Atmosphere.ICAO.density else 1.0

    /** Muzzle velocity at an air temperature. */
    fun velocityAt(temperature: Double): Double = muzzleVelocity + temperatureSensitivity * (temperature - velocityTemperature)
}

/**
 * One shot's conditions.
 *
 * @property lookAngle the angle of the line of sight above the horizontal (negative downhill), rad.
 * @property windFrom where the wind comes from, clockwise from the target: 0 head wind, π/2 from the right, rad.
 * @property azimuth the shot's direction, clockwise from true north, rad; with `latitude` it gives Coriolis.
 * @property latitude the shooter's latitude, rad.
 */
data class Shot(
    val atmosphere: Atmosphere = Atmosphere.ICAO,
    val lookAngle: Double = 0.0,
    val windSpeed: Double = 0.0,
    val windFrom: Double = 0.0,
    val azimuth: Double? = null,
    val latitude: Double? = null,
)

/** What the solution includes beyond the point-mass path. */
data class Options(val spinDrift: Boolean = true, val coriolis: Boolean = false)

/**
 * The bullet at one distance along the line of sight. SI units.
 *
 * @property drop below (negative) or above the line of sight.
 * @property windage right (positive) or left of the line of sight, with spin drift when included.
 * @property spinDrift the part of `windage` that is spin drift.
 */
data class Point(
    val range: Double,
    val drop: Double,
    val windage: Double,
    val velocity: Double,
    val energy: Double,
    val time: Double,
    val mach: Double,
    val spinDrift: Double,
) {
    /** The scope correction up (positive) or down, rad: dial this, or hold the mark this far below the center. */
    val elevation: Double get() = -atan2(drop, range)

    /** The scope correction right (positive) or left, rad. */
    val windageCorrection: Double get() = -atan2(windage, range)
}
