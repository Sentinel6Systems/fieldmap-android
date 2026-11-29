package io.github.sentinel6systems.fieldmap

import io.github.sentinel6systems.fieldmap.ballistics.Atmosphere
import io.github.sentinel6systems.fieldmap.ballistics.DragModel
import io.github.sentinel6systems.fieldmap.ballistics.Load
import io.github.sentinel6systems.fieldmap.ballistics.Rifle
import io.github.sentinel6systems.fieldmap.ballistics.Shot
import io.github.sentinel6systems.fieldmap.ballistics.Solver
import io.github.sentinel6systems.fieldmap.ballistics.Units
import org.json.JSONObject
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos

/**
 * The calculator against an independent solver: py-ballisticcalc 3.1.1, whose results for five loads,
 * two atmospheres, uphill, downhill and wind are in test/resources/ballistics. The target of the spec:
 * within 0.1 MOA in elevation and windage out to 1,000 yd.
 */
class BallisticsOracleTest {
    private val data = JSONObject(javaClass.classLoader!!.getResource("ballistics/py-ballisticcalc-3.1.1.json")!!.readText())

    @Test fun matchesPyBallisticcalcWithinATenthOfAMoa() {
        val loads = data.getJSONObject("loads")
        val atmos = data.getJSONObject("atmos")
        val cases = data.getJSONArray("cases")
        var worstElev = 0.0
        var worstWind = 0.0
        var worstVelocity = 0.0
        val report = StringBuilder()
        for (i in 0 until cases.length()) {
            val c = cases.getJSONObject(i)
            val l = loads.getJSONObject(c.getString("load"))
            val a = atmos.getJSONObject(c.getString("atmo"))
            val air = Atmosphere(Units.fahrenheitToKelvin(a.getDouble("tf")), a.getDouble("inhg") * Units.INCH_HG, a.getDouble("rh") / 100)
            val load = Load(l.getDouble("bc"), DragModel.valueOf(l.getString("table")), l.getDouble("mv") * Units.FPS, l.getDouble("gr") * Units.GRAIN)
            val rifle = Rifle(l.getDouble("sh") * Units.INCH, 100 * Units.YARD)
            val solver = Solver(rifle, load)
            val zero = solver.zeroAngle(air)
            val shot = Shot(air, c.getDouble("look") * Units.DEGREE, c.getDouble("wind") * Units.MPH, c.getDouble("wdir") * Units.DEGREE)
            val rows = c.getJSONArray("rows")
            for (j in 0 until rows.length()) {
                val r = rows.getJSONObject(j)
                val p = solver.solve(shot, zero, r.getDouble("r") * Units.YARD)!!
                // py-ballisticcalc keeps the scope straight above the bore on a slope; here it turns with the rifle,
                // as on a real rifle, which puts the muzzle h·(1 − cos θ) further from the line of sight.
                val range = r.getDouble("r") * Units.YARD
                val slope = rifle.sightHeight * (1 - cos(shot.lookAngle)) / range / Units.MOA
                val de = p.elevation / Units.MOA - (r.getDouble("elev_moa") + slope)
                val dw = p.windageCorrection / Units.MOA - r.getDouble("wind_moa")
                val dv = (p.velocity / Units.FPS - r.getDouble("v")) / r.getDouble("v")
                worstElev = maxOf(worstElev, abs(de))
                worstWind = maxOf(worstWind, abs(dw))
                worstVelocity = maxOf(worstVelocity, abs(dv))
                if (abs(de) > 0.1 || abs(dw) > 0.1) report.append("${c.getString("load")} ${c.getString("atmo")} look ${c.getDouble("look")} wind ${c.getDouble("wind")}@${c.getDouble("wdir")} ${r.getInt("r")} yd: elevation %+.3f, windage %+.3f MOA\n".format(de, dw))
            }
        }
        println("Worst differences against py-ballisticcalc: elevation %.3f MOA, windage %.3f MOA, velocity %.2f %%".format(worstElev, worstWind, worstVelocity * 100))
        assertTrue(report.toString(), report.isEmpty())
        assertTrue("velocity differs by ${worstVelocity * 100} %", worstVelocity < 0.005)
    }
}
