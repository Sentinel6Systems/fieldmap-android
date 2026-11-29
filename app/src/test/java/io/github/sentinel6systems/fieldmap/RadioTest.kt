package io.github.sentinel6systems.fieldmap

import io.github.sentinel6systems.fieldmap.ballistics.Radio
import io.github.sentinel6systems.fieldmap.ballistics.Viewshed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.log10

/**
 * Radio coverage: the cases of fieldmap-server's own tests (print/test/terrain.test.mjs), so that the
 * app answers as the map in the browser does.
 */
class RadioTest {
    @Test fun freeSpaceLossMatchesItuP525() {
        assertEquals(92.45, Radio.fspl(1000.0, 1000.0), 0.01)
        assertEquals(32.45 + 20 * log10(146.0) + 20, Radio.fspl(10000.0, 146.0), 1e-9)
        // From the definition 20 log(4 pi d / lambda): 5 km at 462 MHz.
        assertEquals(20 * log10(4 * PI * 5000 * 462e6 / 299792458), Radio.fspl(5000.0, 462.0), 0.01)
    }

    @Test fun knifeEdgeLossMatchesItuP526() {
        assertEquals(0.0, Radio.knifeEdgeLoss(-0.78), 0.01)
        assertEquals(0.0, Radio.knifeEdgeLoss(-1.0), 0.0)
        assertEquals(6.0, Radio.knifeEdgeLoss(0.0), 0.05)
        assertEquals(13.9, Radio.knifeEdgeLoss(1.0), 0.05)
        assertEquals(19.0, Radio.knifeEdgeLoss(2.0), 0.1)
        assertEquals(20.5, Radio.knifeEdgeLoss(2.4), 0.1)
    }

    /** A grid with heights from f(x, y), metres east and north of the centre. */
    private fun terrain(radius: Double, res: Double, f: (Double, Double) -> Float): Pair<Viewshed.Grid, FloatArray> {
        val g = Viewshed.Grid(40.0, -100.0, radius, res)
        return g to FloatArray(g.n * g.n) { f((it % g.n - g.c) * res, (g.c - it / g.n) * res) }
    }

    @Test fun flatGroundAndHighAntennasAreClearEverywhereAtFreeSpaceLoss() {
        val (g, h) = terrain(5000.0, 50.0) { _, _ -> 100f }
        val r = Radio.area(g, h, 60.0, 60.0, 462.0)
        assertTrue(r.radials >= 2 * PI * 100)
        assertTrue(r.cls.all { it == Radio.CLEAR })
        assertEquals(Radio.fspl(5000.0, 462.0), r.loss[r.samples - 1].toDouble(), 1e-3)
    }

    /** The class 10 km due east over ground that is flat but for ridges running north to south. */
    private fun east(antenna: Double, ridges: Map<Int, Float>): Byte {
        val (g, h) = terrain(10000.0, 100.0) { x, _ -> ridges[Math.round(x / 100).toInt()] ?: 0f }
        val r = Radio.area(g, h, antenna, antenna, 150.0)
        return r.cls[r.radials / 4 * r.samples + 99]
    }

    @Test fun pathClassesClearMarginalDiffractionBlocked() {
        assertEquals(Radio.CLEAR, east(80.0, emptyMap()))
        assertEquals(Radio.MARGINAL, east(20.0, mapOf(50 to 15f)))
        assertEquals(Radio.DIFFRACTION, east(10.0, mapOf(50 to 40f)))
        assertEquals(Radio.RIDGES, east(10.0, mapOf(30 to 40f, 70 to 40f)))
        assertEquals(Radio.BLOCKED, east(10.0, mapOf(50 to 300f)))
    }

    @Test fun theLinkBudgetColoursByMargin() {
        val b = Radio.Budget()                                  // 5 W, -2 and -2 dBi, -116 dBm
        assertEquals(37 - 4.0, b.base, 0.02)
        // 33 dBm - loss + 116: a loss of 120 dB leaves 29 dB.
        assertEquals(29.0, b.margin(120.0), 0.02)
        assertEquals(Radio.CLEAR, Radio.shade(Radio.DIFFRACTION, 120f, b))
        assertEquals(Radio.MARGINAL, Radio.shade(Radio.CLEAR, 135f, b))
        assertEquals(Radio.DIFFRACTION, Radio.shade(Radio.BLOCKED, 145f, b))
        assertEquals(Radio.NONE, Radio.shade(Radio.CLEAR, 150f, b))
        assertEquals(Radio.NONE, Radio.shade(Radio.RIDGES, 100f, b))
        // Without a budget: by the class.
        assertEquals(Radio.DIFFRACTION, Radio.shade(Radio.DIFFRACTION, 100f, null))
        assertEquals(Radio.NONE, Radio.shade(Radio.BLOCKED, 100f, null))
    }

    @Test fun thePictureHasTheTransmitterClearAndTheCircleFilled() {
        val (g, h) = terrain(2000.0, 50.0) { _, _ -> 100f }
        val p = Radio.picture(g, Radio.area(g, h, 30.0, 30.0, 462.0))
        val mid = p.frame.height / 2 * p.frame.width + p.frame.width / 2
        assertEquals(Radio.CLEAR, p.cls[mid])
        assertEquals(Radio.NONE, p.cls[0])                      // the corner is outside the circle
        assertTrue(p.cls.count { it == Radio.CLEAR } > p.cls.size / 2)
    }
}
