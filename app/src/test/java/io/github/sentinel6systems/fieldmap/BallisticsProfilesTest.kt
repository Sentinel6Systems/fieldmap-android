package io.github.sentinel6systems.fieldmap

import io.github.sentinel6systems.fieldmap.ballistics.AngleUnit
import io.github.sentinel6systems.fieldmap.ballistics.BallisticsSettings
import io.github.sentinel6systems.fieldmap.ballistics.BallisticsStore
import io.github.sentinel6systems.fieldmap.ballistics.Calculator
import io.github.sentinel6systems.fieldmap.ballistics.Conditions
import io.github.sentinel6systems.fieldmap.ballistics.Dial
import io.github.sentinel6systems.fieldmap.ballistics.DragModel
import io.github.sentinel6systems.fieldmap.ballistics.Format
import io.github.sentinel6systems.fieldmap.ballistics.LoadProfile
import io.github.sentinel6systems.fieldmap.ballistics.Presets
import io.github.sentinel6systems.fieldmap.ballistics.DropTable
import io.github.sentinel6systems.fieldmap.ballistics.CorrectionUnits
import io.github.sentinel6systems.fieldmap.ballistics.RifleProfile
import io.github.sentinel6systems.fieldmap.ballistics.Units
import io.github.sentinel6systems.fieldmap.ballistics.Warning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/** The calculator's saved profiles, its readout and its range card. */
class BallisticsProfilesTest {
    private val rifle = RifleProfile(id = "r", name = "Test Rifle", twist = 10 * Units.INCH)
    private val load = LoadProfile(id = "l", rifleId = "r", name = "Test Load", weight = 168 * Units.GRAIN, bc = 0.263, drag = DragModel.G7,
        muzzleVelocity = 2700 * Units.FPS, length = 1.2 * Units.INCH, minEnergy = 1000 * Units.FOOT_POUND)

    @Test fun theStoreReadsBackWhatItWrote() {
        val file = File.createTempFile("ballistics", ".json").apply { deleteOnExit() }
        val s = BallisticsStore(file)
        s.putRifle(rifle)
        s.putLoad(load)
        s.setConditions(Conditions(range = 500 * Units.YARD, windSpeed = 4.0, windClock = 9.0, seaLevel = true))
        s.setSettings(BallisticsSettings(metric = true, spinDrift = false))
        val again = BallisticsStore(file)
        assertEquals(listOf(rifle), again.rifles)
        assertEquals(listOf(load), again.loads)
        assertEquals("r", again.rifle?.id)
        assertEquals("l", again.load?.id)
        assertEquals(s.conditions, again.conditions)
        assertEquals(s.settings, again.settings)
        // Deleting the rifle takes its loads with it.
        again.deleteRifle("r")
        assertTrue(again.rifles.isEmpty() && again.loads.isEmpty())
        assertNull(again.load)
    }

    @Test fun aDelayedSaveWritesOnceWithEveryChange() {
        val file = File.createTempFile("ballistics", ".json").apply { delete(); deleteOnExit() }
        val waiting = mutableListOf<() -> Unit>()
        val s = BallisticsStore(file) { waiting += it }
        s.putRifle(rifle)
        s.setConditions(Conditions(range = 400 * Units.YARD))
        s.setConditions(Conditions(range = 450 * Units.YARD))
        assertEquals(1, waiting.size)
        assertTrue(!file.exists())
        waiting.single()()
        assertEquals(450 * Units.YARD, BallisticsStore(file).conditions.range, 1e-9)
        // Flush writes what is still waiting; the late call then has nothing to do.
        s.setConditions(Conditions(range = 500 * Units.YARD))
        s.flush()
        assertEquals(500 * Units.YARD, BallisticsStore(file).conditions.range, 1e-9)
    }

    @Test fun theZeroIsFoundOnceAndIsTheSame() {
        val fresh = io.github.sentinel6systems.fieldmap.ballistics.Solver(rifle.rifle(), load.load()).zeroAngle(rifle.zeroAir)
        assertEquals(fresh, Calculator.zeroAngle(rifle, load), 0.0)
        assertEquals(fresh, Calculator.zeroAngle(rifle.copy(name = "Renamed"), load), 0.0)
        assertTrue(Calculator.zeroAngle(rifle.copy(zeroRange = 200 * Units.YARD), load) > fresh)
    }

    @Test fun myLoadsOutliveTheRifleAndReplaceByName() {
        val file = File.createTempFile("ballistics", ".json").apply { deleteOnExit() }
        val s = BallisticsStore(file)
        s.putRifle(rifle)
        s.putLoad(load)
        s.keepLoad(load)
        // Kept again under the same name: replaced, not added twice.
        s.keepLoad(load.copy(muzzleVelocity = 2650 * Units.FPS))
        assertEquals(1, s.library.size)
        val kept = s.library.single()
        assertEquals("", kept.rifleId)
        assertTrue(kept.id != load.id)
        assertEquals(2650 * Units.FPS, kept.muzzleVelocity, 1e-9)
        s.deleteRifle("r")
        val again = BallisticsStore(file)
        assertEquals(listOf(kept), again.library)
        // My Loads are no rifle's loads.
        assertTrue(again.loads.isEmpty())
        again.forgetLoad(kept.id)
        assertTrue(BallisticsStore(file).library.isEmpty())
    }

    @Test fun aDamagedFileStartsEmpty() {
        val file = File.createTempFile("ballistics", ".json").apply { deleteOnExit(); writeText("{not json") }
        assertTrue(BallisticsStore(file).rifles.isEmpty())
    }

    @Test fun clicksAreRoundedToTheTurret() {
        assertEquals(13, Dial(3.24 * Units.MOA).clicks(0.25, AngleUnit.MOA))
        assertEquals(-12, Dial(-1.24 * Units.MIL).clicks(0.1, AngleUnit.MIL))
        assertEquals(3.4377, Dial(1 * Units.MIL).inUnit(AngleUnit.MOA), 0.0001)          // 1 MIL = 3.438 MOA
    }

    @Test fun theClockGivesTheWindsDirection() {
        assertEquals(Math.PI / 2, Conditions(windClock = 3.0).windFrom, 1e-12)
        assertEquals(0.0, Conditions(windClock = 0.0).windFrom, 1e-12)
        // Sea-level pressure becomes station pressure with the altitude.
        assertTrue(Conditions(pressure = 101325.0, seaLevel = true, altitude = 1500.0).stationPressure < 90000)
    }

    @Test fun theSolutionAndItsWarnings() {
        val near = Calculator.solve(rifle, load, Conditions(range = 300 * Units.YARD), BallisticsSettings())!!
        assertTrue(near.elevation.radians > 0)
        assertTrue(near.warnings.isEmpty())
        // The bracket is the wind alone: 10 mph needs twice what 5 mph needs, near enough.
        assertEquals(2.0, near.bracket[1].second.radians / near.bracket[0].second.radians, 0.05)
        val far = Calculator.solve(rifle, load, Conditions(range = 1200 * Units.YARD), BallisticsSettings())!!
        assertTrue(far.warnings.any { it is Warning.BelowEnergy })
        assertTrue(far.warnings.contains(Warning.Transonic))
        // Without the bullet's length, spin drift cannot be included, and the readout says so.
        assertTrue(Calculator.solve(rifle, load.copy(length = 0.0), Conditions(), BallisticsSettings())!!.warnings.contains(Warning.NoSpinDrift))
        // A lead for a target crossing at 10 mph.
        assertNotNull(Calculator.solve(rifle, load, Conditions(targetSpeed = 10 * Units.MPH), BallisticsSettings())!!.lead)
        // Out of reach.
        assertNull(Calculator.solve(rifle, load, Conditions(range = 20000.0), BallisticsSettings()))
    }

    @Test fun theZeroCheckCrossesAtTheZero() {
        val z = Calculator.zero(rifle, load, listOf(50.0, 100.0, 200.0).map { it * Units.YARD })!!
        assertEquals(0.0, z.path[1].drop, 1e-5)
        assertTrue(z.path[0].drop < 0 && z.path[2].drop < 0)
        assertTrue(z.bestPointBlank.range >= z.pointBlank.range)
    }

    @Test fun theDropTableHasARowPerStep() {
        val s = BallisticsSettings(cardStart = 100 * Units.YARD, cardEnd = 1000 * Units.YARD, cardStep = 100 * Units.YARD)
        val rows = Calculator.card(rifle, load, Conditions(), s)
        assertEquals(10, rows.size)
        assertEquals(0, rows[0].elevation.clicks(0.25, AngleUnit.MOA))
        assertTrue(rows.zipWithNext().all { (a, b) -> b.elevation.radians > a.elevation.radians && b.wind.radians > a.wind.radians })
        val text = DropTable.table(rows, rifle, load, s)
        assertEquals(11, text.size)
        assertTrue(text.all { it.length == text[0].length })
        // Range, dope, wind and velocity, in the correction units chosen: one, or both side by side.
        assertEquals(listOf("yd", "MOA", "MIL", "W", "MOA", "W", "MIL", "fps"), text[0].trim().split(Regex(" +")))
        assertEquals(listOf("yd", "MIL", "Wind", "fps"), DropTable.table(rows, rifle, load, s.copy(correction = CorrectionUnits.MIL))[0].trim().split(Regex(" +")))
        assertEquals(listOf("yd", "MOA", "Wind", "fps"), DropTable.table(rows, rifle, load, s.copy(correction = CorrectionUnits.MOA))[0].trim().split(Regex(" +")))
        // The same card at the shot's conditions as the Shoot panel gives.
        val at500 = Calculator.solve(rifle, load, Conditions(range = 500 * Units.YARD), s.copy(spinDrift = true))!!
        assertTrue(abs(at500.elevation.radians - rows[4].elevation.radians) < 1e-9)
    }

    @Test fun numbersAreReadAndShownInEitherSystem() {
        assertEquals(1000.5, Format.parse("1,000.5")!!, 1e-9)
        assertEquals(0.25, Format.parse("0,25")!!, 1e-9)
        assertEquals(1000.0, Format.parse("1,000")!!, 1e-9)
        assertEquals(-3.5, Format.parse(" -3.5 ")!!, 1e-9)
        assertNull(Format.parse("abc"))
        val imperial = Format(false)
        val metric = Format(true)
        assertEquals("1,000 yd", imperial.distance(1000 * Units.YARD))
        assertEquals("914 m", metric.distance(1000 * Units.YARD))
        assertEquals("59 °F", imperial.temperature(288.15))
        assertEquals("15 °C", metric.temperature(288.15))
        assertEquals("29.92 inHg", imperial.pressure(101325.0))
        assertEquals("1,013 hPa", metric.pressure(101325.0))
        assertEquals("3.2 MOA", imperial.angle(-3.24 * Units.MOA, AngleUnit.MOA))
        assertEquals("0.94 MIL", imperial.angle(0.94 * Units.MIL, AngleUnit.MIL))
        assertEquals("0.25", imperial.field(0.25, 3))
        assertEquals(42.0, imperial.temperatureOut(imperial.temperatureIn(42.0)), 1e-9)
    }

    @Test fun everyPresetIsComplete() {
        assertEquals(27, Presets.all.size)
        for (p in Presets.all) {
            assertTrue(p.title, p.bc in 0.1..0.8 && p.velocityFps in 2000.0..3500.0 && p.weightGr in 40.0..250.0)
            assertTrue(p.title, p.source.contains("https://") && p.source.contains("read 2026-", ignoreCase = true))
            // Every preset reaches 300 yd with a 100 yd zero.
            assertNotNull(p.title, Calculator.solve(rifle, p.toLoad("r"), Conditions(), BallisticsSettings()))
        }
    }

    @Test fun aVelocityAt78FtBecomesTheMuzzleVelocity() {
        val m855 = Presets.all.single { it.title.startsWith("M855 ") }
        // 3,025 fps at 78 ft; the Army gives 3,113 fps at the muzzle of an M16 for the same load.
        assertEquals(3113.0, m855.muzzleVelocity / Units.FPS, 25.0)
        for (p in Presets.all.filter { it.at78Ft }) {
            val lost = p.muzzleVelocity / Units.FPS - p.velocityFps
            assertTrue("${p.title}: $lost fps", lost in 30.0..120.0)
        }
        // A muzzle velocity as published is used as it is.
        val m193 = Presets.all.single { it.title.startsWith("M193 ") }
        assertEquals(3240.0, m193.muzzleVelocity / Units.FPS, 1e-9)
    }
}
