package io.github.sentinel6systems.fieldmap

import io.github.sentinel6systems.fieldmap.ballistics.Geodesy
import io.github.sentinel6systems.fieldmap.ballistics.Magnetic
import io.github.sentinel6systems.fieldmap.ballistics.Terrain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import kotlin.math.abs

/** The map side of a shot: distances on the ellipsoid, heights from tiles, the line of sight, declination. */
class BallisticsTerrainTest {
    private fun dms(d: Int, m: Int, s: Double) = (abs(d) + m / 60.0 + s / 3600) * if (d < 0) -1 else 1

    @Test fun vincentyMatchesThePublishedExample() {
        // Flinders Peak to Buninyong (Geoscience Australia's worked example of Vincenty's formulae).
        val lat1 = dms(-37, 57, 3.72030); val lon1 = dms(144, 25, 29.52440)
        val lat2 = dms(-37, 39, 10.15610); val lon2 = dms(143, 55, 35.38390)
        val l = Geodesy.inverse(lat1, lon1, lat2, lon2)
        assertEquals(54972.271, l.distance, 0.001)
        assertEquals(dms(306, 52, 5.37), l.bearing, 1e-5)
        assertEquals(dms(307, 10, 25.07), l.finalBearing, 1e-5)
        val (lat, lon) = Geodesy.direct(lat1, lon1, l.bearing, l.distance)
        assertEquals(lat2, lat, 1e-8)
        assertEquals(lon2, lon, 1e-8)
    }

    @Test fun tilesDecodeToHeights() {
        fun rgb(h: Double): Int { val v = ((h + 10000) * 10).toInt(); return (255 shl 24) or v }
        val heights = Terrain.decode(intArrayOf(rgb(0.0), rgb(1234.5), rgb(-50.0), 0, (255 shl 24)), terrarium = false)
        assertEquals(0f, heights[0], 0.05f)
        assertEquals(1234.5f, heights[1], 0.05f)
        assertEquals(-50f, heights[2], 0.05f)
        assertTrue(heights[3].isNaN() && heights[4].isNaN())            // transparent, and black = no data
        // Terrarium: R·256 + G + B/256 − 32768.
        val t = Terrain.decode(intArrayOf((255 shl 24) or (128 shl 16) or (100 shl 8) or 128), terrarium = true)
        assertEquals(100.5f, t[0], 1e-4f)
    }

    @Test fun heightsAreInterpolatedAcrossTiles() {
        // A plane rising 1 m per pixel eastward and 2 m per pixel southward, over four tiles at zoom 12.
        val z = 12
        val tiles = HashMap<Pair<Int, Int>, FloatArray>()
        val sampler = Terrain.Sampler(z) { x, y ->
            tiles.getOrPut(x to y) { FloatArray(Terrain.TILE * Terrain.TILE) { i -> ((x * 256 + i % 256) + 2 * (y * 256 + i / 256)).toFloat() } }
        }
        val lat = 40.0; val lon = -77.0
        val expected = Terrain.fx(lon, z) + 2 * Terrain.fy(lat, z)
        assertEquals(expected, sampler.height(lat, lon), 1e-3)
        // A missing tile gives no height.
        assertTrue(Terrain.Sampler(z) { _, _ -> null }.height(lat, lon).isNaN())
        // The tiles a point needs include the neighbors of the interpolation.
        assertTrue(Terrain.tilesFor(listOf(lat to lon), z).isNotEmpty())
        assertEquals(29.28, Terrain.pixelMeters(40.0, 12), 0.01)              // 38.2 m at the equator × cos 40°
    }

    @Test fun theEarthsCurveBlocksALowLineFarOut() {
        val step = 100.0
        // Flat sea-level ground; eyes 1 m up. 10 km: the bulge in the middle is d²/(8kR) = 1.68 m, above the line.
        assertFalse(Terrain.sight(DoubleArray(101), step, 1.0, 1.0).clear)
        // 2 km: the bulge is 0.07 m; the line clears it.
        assertTrue(Terrain.sight(DoubleArray(21), step, 1.0, 1.0).clear)
        // A ridge in the middle, 30 m high, between two points 10 m up: blocked there.
        val ridge = DoubleArray(21) { if (it == 10) 30.0 else 0.0 }
        val s = Terrain.sight(ridge, step, 10.0, 10.0)
        assertFalse(s.clear)
        assertEquals(10, s.worstIndex)
        assertEquals(-20.0, s.worstClearance, 0.1)
    }

    @Test fun shotGeometry() {
        // 1,000 m due east, 100 m higher: about 5.7° up, a bit less for the Earth's curve.
        val (lat2, lon2) = Geodesy.direct(40.0, -77.0, 90.0, 1000.0)
        val g = Terrain.geometry(40.0, -77.0, 300.0, lat2, lon2, 400.0)
        assertEquals(1000.0, g.horizontal, 0.01)
        assertEquals(100.0, g.heightDifference, 1e-9)
        assertEquals(Math.toDegrees(Math.atan2(100.0 - 1000.0 * 1000.0 / (2 * Terrain.EARTH_R), 1000.0)), Math.toDegrees(g.angle), 1e-9)
        assertEquals(1005.0, g.lineOfSight, 0.1)
        assertEquals(90.0, g.bearing, 0.01)
        // Level ground 1 km away is a hair below the horizontal.
        val (la, lo) = Geodesy.direct(40.0, -77.0, 0.0, 1000.0)
        assertTrue(Terrain.geometry(40.0, -77.0, 0.0, la, lo, 0.0).angle < 0)
        // The profile's points are evenly spaced and end on the target.
        val (pts, each) = Terrain.profilePoints(40.0, -77.0, lat2, lon2, 30.0)
        assertEquals(1000.0 / 34, each, 1e-6)
        assertEquals(lat2, pts.last().first, 1e-12)
    }

    @Test fun aDeletedAreaKeepsTheTilesAnotherAreaUses() {
        val a = org.json.JSONObject().put("base", "http://192.0.2.10/").put("tiles", org.json.JSONArray(listOf("12/1/1", "12/1/2", "12/2/2")))
        val others = org.json.JSONObject()
            .put("b", org.json.JSONObject().put("base", "http://192.0.2.10/").put("tiles", org.json.JSONArray(listOf("12/1/2"))))
            .put("c", org.json.JSONObject().put("base", "http://198.51.100.7/").put("tiles", org.json.JSONArray(listOf("12/2/2"))))
        // 12/1/2 is area b's too; 12/2/2 belongs to another server's area, a different file.
        assertEquals(listOf("12/1/1", "12/2/2"), Terrain.unshared(a, others))
        assertEquals(listOf("12/1/1", "12/1/2", "12/2/2"), Terrain.unshared(a, org.json.JSONObject()))
    }

    private val wmm = Magnetic.fromCof(File("src/main/assets/ballistics/WMM2025.COF").readText())

    @Test fun declinationMatchesAnIndependentImplementation() {
        // The geomagnetism package (Apache-2.0) with the same WMM-2025 coefficients, at sea level.
        val cases = listOf(
            Triple(40.0, -77.0, "2026-07-01") to -10.8846,
            Triple(60.0, -135.0, "2026-01-01") to 17.9373,
            Triple(45.0, -120.0, "2027-06-01") to 13.7905,
            Triple(30.0, -90.0, "2025-03-01") to -1.5081,
            Triple(48.0, -68.0, "2028-12-01") to -15.8471,
            Triple(35.0, -110.0, "2026-11-28") to 9.1409,
        )
        for ((p, want) in cases) {
            val got = wmm.declination(p.first, p.second, 0.0, Magnetic.year(LocalDate.parse(p.third)))
            assertEquals("${p.first},${p.second} ${p.third}", want, got, 0.02)
        }
        assertEquals("WMM-2025", wmm.name)
        assertTrue(wmm.covers(LocalDate.of(2026, 11, 28)))
        assertFalse(wmm.covers(LocalDate.of(2030, 1, 1)))
    }

    @Test fun theServersModelFileIsReadOrRefused() {
        assertNull(Magnetic.fromJson("""{"name":"x"}"""))
        assertNull(Magnetic.fromJson("not json"))
    }
}
