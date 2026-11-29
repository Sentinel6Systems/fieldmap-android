package io.github.sentinel6systems.fieldmap

import io.github.sentinel6systems.fieldmap.geo.Routes
import io.github.sentinel6systems.fieldmap.geo.Utm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The grid references must be the ones the print tool of fieldmap-server gives. The expected
 * values were produced by its print/src/utm.js for round positions around the world: both
 * hemispheres, the Norway and Svalbard zones, a zone's edge and its middle.
 */
class UtmTest {
    /** The convergence must be the turn of the grid itself: a short line due north, measured on the grid. */
    @Test fun theConvergenceIsTheGridsOwnTurn() {
        for ((lat, lon) in listOf(40.0 to -75.0, 40.0 to -73.0, 40.0 to -77.9, 62.0 to 27.4, -33.5 to 151.25, 5.0 to 8.9, 60.0 to 5.0)) {
            val zone = Utm.zoneFor(lat, lon)
            val a = Utm.toUtm(lat, lon, zone)
            val b = Utm.toUtm(lat + 0.001, lon, zone)
            // True north on the grid: its bearing there is minus the convergence.
            val grid = Math.toDegrees(kotlin.math.atan2(b.easting - a.easting, b.northing - a.northing))
            assertEquals("at $lat, $lon", -grid, Utm.convergence(lat, lon), 0.002)
        }
        assertEquals(0.0, Utm.convergence(40.0, -75.0), 1e-9)
        assertEquals(1.2859, Utm.convergence(40.0, -73.0), 0.001)
    }

    /** A grid bearing is the true one less the convergence, kept in 0-360, and there is none where MGRS has no UTM grid. */
    @Test fun gridBearingsTurnWithTheGrid() {
        assertEquals(88.714, Utm.gridBearing(90.0, 40.0, -73.0)!!, 0.001)
        assertEquals(90.0, Utm.gridBearing(90.0, 40.0, -75.0)!!, 1e-9)
        // Across north both ways: east of the central meridian a bearing just east of north goes below 360,
        // west of it one just west of north goes past 0.
        assertEquals(359.714, Utm.gridBearing(1.0, 40.0, -73.0)!!, 0.001)
        assertEquals(0.865, Utm.gridBearing(359.0, 40.0, -77.9)!!, 0.002)
        // Southern hemisphere: the grid turns the other way.
        assert(Utm.gridBearing(90.0, -33.5, 154.0)!! > 90.0)
        assertNull(Utm.gridBearing(45.0, 85.0, 0.0))
        assertNull(Utm.gridBearing(45.0, -81.0, 0.0))
    }

    /** Navigate's bearings: magnetic, then grid from the same place, each rounded on its own; true only when neither is known. */
    @Test fun bearingTextShowsMagneticAndGrid() {
        // 13° W declination: magnetic is the true bearing plus 13.
        assertEquals("103°M · 089°G", Routes.bearingText(90.0, 40.0, -73.0, -13.0))
        assertEquals("355°M · 000°G", Routes.bearingText(1.0, 40.0, -73.0, 6.0))
        assertEquals("000°M · 001°G", Routes.bearingText(359.0, 40.0, -77.9, -0.8))
        // Before the magnetic model is loaded, grid alone; above the UTM grid, magnetic alone.
        assertEquals("089°G", Routes.bearingText(90.0, 40.0, -73.0, null))
        assertEquals("035°M", Routes.bearingText(45.0, 85.0, 0.0, 10.0))
        assertEquals("045°T", Routes.bearingText(45.0, 85.0, 0.0, null))
    }

    private class Case(val lat: Double, val lon: Double, val mgrs: String, val mgrs4: String, val easting: Double, val northing: Double)

    private val cases = listOf(
        Case(0.0, 0.0, "31N AA 66021 00000", "31N AA 6602 0000", 166021.443, 0.000),
        Case(10.0, 10.0, "32P PS 09600 05578", "32P PS 0960 0557", 609600.773, 1105578.589),
        Case(45.0, -100.0, "14T MQ 21184 83436", "14T MQ 2118 8343", 421184.697, 4983436.768),
        Case(-33.5, 151.25, "56H LH 37440 91910", "56H LH 3744 9191", 337440.638, 6291910.313),
        Case(60.0, 5.0, "32V KM 76979 58157", "32V KM 7697 5815", 276979.926, 6658157.202),
        Case(60.0, 10.5, "32V NM 83661 52359", "32V NM 8366 5235", 583661.747, 6652359.682),
        Case(75.0, 15.0, "33X WD 00000 23606", "33X WD 0000 2360", 500000.000, 8323606.812),
        Case(-45.0, -70.0, "19G DL 21184 16563", "19G DL 2118 1656", 421184.697, 5016563.232),
        Case(51.5, -0.5, "30U XC 73519 08392", "30U XC 7351 0839", 673519.504, 5708392.653),
        Case(35.0, 139.0, "54S UD 17483 74870", "54S UD 1748 7487", 317483.906, 3874870.635),
        Case(-79.5, 179.9, "60C WS 58974 72753", "60C WS 5897 7275", 558974.643, 1172753.137),
        Case(83.9, -179.9, "1X DP 65609 17795", "1X DP 6560 1779", 465609.169, 9317795.753),
        Case(0.0001, 6.0, "32N JF 66021 00011", "32N JF 6602 0001", 166021.443, 11.068),
        Case(40.0, -74.999, "18T WK 00085 27757", "18T WK 0008 2775", 500085.360, 4427757.219),
        Case(-0.0001, -6.0, "30M SE 66021 99988", "30M SE 6602 9998", 166021.443, 9999988.932),
    )

    @Test
    fun `grid references match the print tool`() {
        for (c in cases) {
            assertEquals("${c.lat}, ${c.lon}", c.mgrs, Utm.toMgrs(c.lat, c.lon))
            assertEquals("${c.lat}, ${c.lon} to 10 m", c.mgrs4, Utm.toMgrs(c.lat, c.lon, 4))
        }
    }

    @Test
    fun `eastings and northings match the print tool to a millimetre`() {
        for (c in cases) {
            val u = Utm.toUtm(c.lat, c.lon)
            assertEquals("easting of ${c.lat}, ${c.lon}", c.easting, u.easting, 0.001)
            assertEquals("northing of ${c.lat}, ${c.lon}", c.northing, u.northing, 0.001)
        }
    }

    @Test
    fun `there is no reference outside the UTM latitudes`() {
        assertNull(Utm.toMgrs(84.5, 10.0))
        assertNull(Utm.toMgrs(-80.5, 10.0))
    }
}
