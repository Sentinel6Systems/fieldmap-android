package io.github.sentinel6systems.fieldmap

import io.github.sentinel6systems.fieldmap.ballistics.Atmosphere
import io.github.sentinel6systems.fieldmap.ballistics.BcStandard
import io.github.sentinel6systems.fieldmap.ballistics.DragModel
import io.github.sentinel6systems.fieldmap.ballistics.Load
import io.github.sentinel6systems.fieldmap.ballistics.Options
import io.github.sentinel6systems.fieldmap.ballistics.Pchip
import io.github.sentinel6systems.fieldmap.ballistics.Rifle
import io.github.sentinel6systems.fieldmap.ballistics.Shot
import io.github.sentinel6systems.fieldmap.ballistics.Solver
import io.github.sentinel6systems.fieldmap.ballistics.Tilt
import io.github.sentinel6systems.fieldmap.ballistics.Units
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

/** The calculator's parts, each against a value worked out by hand or from its published source. */
class BallisticsTest {
    // A .308 Win 175 gr match load: G7 BC 0.243, 2,600 fps, 1.24 in long, 1:10 twist, 1.5 in sight height, 100 yd zero.
    private val load = Load(0.243, DragModel.G7, 2600 * Units.FPS, 175 * Units.GRAIN, 0.308 * Units.INCH, 1.24 * Units.INCH)
    private val rifle = Rifle(1.5 * Units.INCH, 100 * Units.YARD, twist = 10 * Units.INCH)

    @Test fun unitsAreExact() {
        assertEquals(1.0472, 100 * Units.YARD * Units.MOA / Units.INCH, 1e-4)       // 1 MOA ≈ 1.047 in at 100 yd
        assertEquals(3.6, 100 * Units.YARD * Units.MIL / Units.INCH, 0.001)          // 1 MIL = 3.6 in at 100 yd
        assertEquals(703.07, Units.BC_LB_IN2, 0.01)
        assertEquals(59.0, Units.kelvinToFahrenheit(Units.fahrenheitToKelvin(59.0)), 1e-9)
    }

    @Test fun icaoStandardAtmosphere() {
        assertEquals(1.2250, Atmosphere.ICAO.density, 0.0005)
        assertEquals(340.3, Atmosphere.ICAO.speedOfSound, 0.1)
        // ICAO Doc 7488 tables: 1,000 m 89,875 Pa 281.65 K; 3,000 m 70,108 Pa 268.65 K.
        assertEquals(89875.0, Atmosphere.standard(1000.0).pressure, 5.0)
        assertEquals(281.65, Atmosphere.standard(1000.0).temperature, 0.01)
        assertEquals(70108.0, Atmosphere.standard(3000.0).pressure, 10.0)
        // At 5,000 ft the standard atmosphere has 24.89 inHg under 29.92 at sea level; a report's 30.00 gives 24.96.
        assertEquals(24.89, Atmosphere.stationPressure(29.92 * Units.INCH_HG, 5000 * Units.FOOT) / Units.INCH_HG, 0.01)
        assertEquals(24.96, Atmosphere.stationPressure(30.0 * Units.INCH_HG, 5000 * Units.FOOT) / Units.INCH_HG, 0.01)
    }

    @Test fun humidAirIsLighter() {
        val dry = Atmosphere(303.15, 101325.0, 0.0).density
        val wet = Atmosphere(303.15, 101325.0, 1.0).density
        assertTrue(wet < dry)
        // Saturated at 30 °C: vapor 4.25 kPa replaces dry air, lighter by 1 − 0.622, so 4246 · 0.378 / 101325 = 1.6 %.
        assertEquals(0.0158, (dry - wet) / dry, 0.0005)
        assertEquals(4246.0, Atmosphere.saturationVaporPressure(303.15), 10.0)      // Buck: 4.246 kPa at 30 °C
    }

    @Test fun pchipPassesThroughThePointsWithoutOvershoot() {
        val x = doubleArrayOf(0.0, 1.0, 2.0, 3.0, 4.0)
        val y = doubleArrayOf(0.0, 0.0, 1.0, 1.0, 1.0)
        val p = Pchip(x, y)
        for (i in x.indices) assertEquals(y[i], p.at(x[i]), 1e-12)
        var v = -1.0
        while (v <= 5.0) { assertTrue(p.at(v) in 0.0..1.0); v += 0.01 }
        // The drag tables: G7 at Mach 1 rises steeply but stays between its neighbors.
        assertEquals(DragModel.G7.cd[DragModel.G7.mach.toList().indexOf(1.0)], DragModel.G7.cd(1.0), 1e-12)
    }

    @Test fun theZeroPutsTheBulletOnTheLineOfSight() {
        val s = Solver(rifle, load, Options(spinDrift = false))
        val zero = s.zeroAngle()
        assertEquals(0.0, s.solve(Shot(), zero, 100 * Units.YARD)!!.drop, 1e-5)
        // A zero offset of 2 in high at 100 yd.
        val high = Solver(rifle.copy(zeroUp = 2 * Units.INCH), load, Options(spinDrift = false))
        assertEquals(2 * Units.INCH, high.solve(Shot(), high.zeroAngle(), 100 * Units.YARD)!!.drop, 1e-5)
        // At the muzzle the bullet is a sight height below the line of sight.
        assertEquals(-1.5 * Units.INCH, s.solve(Shot(), zero, 0.01)!!.drop, 0.001)
    }

    @Test fun theTimeStepIsSmallEnough() {
        val fine = Solver(rifle, load, Options(spinDrift = false), Solver.STEP / 2)
        val normal = Solver(rifle, load, Options(spinDrift = false))
        val a = normal.solve(Shot(), normal.zeroAngle(), 1000 * Units.YARD)!!
        val b = fine.solve(Shot(), fine.zeroAngle(), 1000 * Units.YARD)!!
        assertTrue(abs(a.elevation - b.elevation) / Units.MOA < 0.01)
    }

    @Test fun uphillAndDownhillNeedLessThanLevel() {
        val s = Solver(rifle, load, Options(spinDrift = false))
        val zero = s.zeroAngle()
        val level = s.solve(Shot(), zero, 600 * Units.YARD)!!.elevation
        val up = s.solve(Shot(lookAngle = 30 * Units.DEGREE), zero, 600 * Units.YARD)!!.elevation
        val down = s.solve(Shot(lookAngle = -30 * Units.DEGREE), zero, 600 * Units.YARD)!!.elevation
        assertTrue(up < level && down < level)
        // The rifleman's rule (level × cos θ) is near, not exact.
        assertEquals(level * 0.866, up, 1.5 * Units.MOA)
    }

    @Test fun windFromTheRightNeedsARightCorrection() {
        val s = Solver(rifle, load, Options(spinDrift = false))
        val zero = s.zeroAngle()
        val right = s.solve(Shot(windSpeed = 10 * Units.MPH, windFrom = PI / 2), zero, 500 * Units.YARD)!!
        val left = s.solve(Shot(windSpeed = 10 * Units.MPH, windFrom = -PI / 2), zero, 500 * Units.YARD)!!
        assertTrue(right.windage < 0 && right.windageCorrection > 0)
        assertEquals(right.windageCorrection, -left.windageCorrection, 1e-9)
        // A head wind slows the bullet: it drops a little more.
        val head = s.solve(Shot(windSpeed = 10 * Units.MPH, windFrom = 0.0), zero, 500 * Units.YARD)!!
        val calm = s.solve(Shot(), zero, 500 * Units.YARD)!!
        assertTrue(head.elevation > calm.elevation)
    }

    @Test fun spinDriftGoesWithTheTwist() {
        val s = Solver(rifle, load)
        val sg = s.stability(Atmosphere.ICAO)!!
        assertTrue("SG $sg", sg in 1.3..2.5)
        val p = s.solve(Shot(), s.zeroAngle(), 1000 * Units.YARD)!!
        // Litz: 1.25 · (SG + 1.2) · t^1.83 in.
        assertEquals(1.25 * (sg + 1.2) * Math.pow(p.time, 1.83) * Units.INCH, p.spinDrift, 1e-9)
        assertTrue(p.windage > 0)
        val lefty = Solver(rifle.copy(twistRight = false), load)
        assertTrue(lefty.solve(Shot(), lefty.zeroAngle(), 1000 * Units.YARD)!!.windage < 0)
        // Without the bullet's length there is no stability, and no spin drift.
        assertNull(Solver(rifle, load.copy(length = 0.0)).stability(Atmosphere.ICAO))
    }

    @Test fun coriolisFollowsTheEarthsRotation() {
        val s = Solver(rifle, load, Options(spinDrift = false, coriolis = true))
        val zero = s.zeroAngle()
        val r = 1000 * Units.YARD
        val lat = 45 * Units.DEGREE
        val none = s.solve(Shot(), zero, r)!!
        // Northern hemisphere: to the right, whichever way you shoot.
        assertTrue(s.solve(Shot(azimuth = 0.0, latitude = lat), zero, r)!!.windage > 0)
        assertTrue(s.solve(Shot(azimuth = PI, latitude = lat), zero, r)!!.windage > 0)
        // Shooting east the bullet hits high, west low (Eötvös effect).
        assertTrue(s.solve(Shot(azimuth = PI / 2, latitude = lat), zero, r)!!.drop > none.drop)
        assertTrue(s.solve(Shot(azimuth = -PI / 2, latitude = lat), zero, r)!!.drop < none.drop)
        // Size: about 2ΩT·sin φ·R/2 sideways, a few inches at 1,000 yd.
        val side = s.solve(Shot(azimuth = 0.0, latitude = lat), zero, r)!!.windage
        assertEquals(Solver.EARTH_RATE * Math.sin(lat) * none.time * r, side, 0.3 * side)
    }

    @Test fun theShotAngleFromThePhonesTilt() {
        val g = 9.81
        val up = 10 * Units.DEGREE
        // Flat on the rifle, screen up: level, then the top raised 10°.
        assertEquals(0.0, Tilt.angle(0.0, 0.0, g), 1e-9)
        assertEquals(up, Tilt.angle(0.0, g * Math.sin(up), g * Math.cos(up)), 1e-9)
        // On its side against the stock, the same 10° down: turning the phone about the barrel changes nothing.
        assertEquals(-up, Tilt.angle(g * Math.cos(up), -g * Math.sin(up), 0.0), 1e-9)
        // The average waits for enough readings, then evens out the shake.
        val avg = Tilt.Average(4)
        avg.add(0.0, g * Math.sin(up) + 0.3, g * Math.cos(up))
        assertNull(avg.angle)
        avg.add(0.0, g * Math.sin(up) - 0.3, g * Math.cos(up))
        avg.add(0.0, g * Math.sin(up) + 0.2, g * Math.cos(up))
        avg.add(0.0, g * Math.sin(up) - 0.2, g * Math.cos(up))
        assertEquals(up, avg.angle!!, 1e-9)
    }

    @Test fun armyStandardMetroBcIsCorrected() {
        val asm = load.copy(bcStandard = BcStandard.ARMY_STANDARD_METRO)
        assertEquals(0.982, asm.bcIcao / load.bcIcao, 0.001)
    }

    @Test fun temperatureChangesTheMuzzleVelocity() {
        val sensitive = load.copy(temperatureSensitivity = 1.0 * Units.FPS * 9 / 5)   // 1 fps per °F
        assertEquals(2640.0, sensitive.velocityAt(Units.fahrenheitToKelvin(99.0)) / Units.FPS, 0.01)
    }

    @Test fun pointBlankRange() {
        // A .270 Win 130 gr (G1 0.435, 3,060 fps) and an 8 in kill zone: a little over 300 yd, zeroed near 260 yd.
        val deer = Load(0.435, DragModel.G1, 3060 * Units.FPS, 130 * Units.GRAIN)
        val s = Solver(rifle, deer, Options(spinDrift = false))
        val size = 8 * Units.INCH
        val best = s.pointBlank(s.bestPointBlankAngle(size), size)
        assertEquals(4 * Units.INCH, best.peak, 0.1 * Units.INCH)
        assertTrue("MPBR ${best.range / Units.YARD} yd", best.range / Units.YARD in 290.0..340.0)
        assertTrue("far zero ${best.farZero!! / Units.YARD} yd", best.farZero!! / Units.YARD in 230.0..290.0)
        // With a 100 yd zero the point-blank range is shorter.
        assertTrue(s.pointBlank(s.zeroAngle(), size).range < best.range)
    }

    @Test fun farDistancesTheBulletDoesNotReachAreNull() {
        val s = Solver(rifle, load)
        assertNull(s.solve(Shot(), s.zeroAngle(), 20000.0))
    }
}
