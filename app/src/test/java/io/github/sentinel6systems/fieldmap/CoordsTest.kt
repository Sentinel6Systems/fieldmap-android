package io.github.sentinel6systems.fieldmap

import io.github.sentinel6systems.fieldmap.geo.CoordFormat
import io.github.sentinel6systems.fieldmap.geo.Coords
import org.junit.Assert.assertEquals
import org.junit.Test

class CoordsTest {
    @Test
    fun `each format writes the same position`() {
        assertEquals("14T MQ 21184 83436", Coords.text(45.0, -100.0, CoordFormat.MGRS))
        assertEquals("14T MQ 2118 8343", Coords.text(45.0, -100.0, CoordFormat.MGRS, brief = true))
        // The same metres as the MGRS digits above, and the southern northing with its 10 000 km.
        assertEquals("14T 421184E 4983436N", Coords.text(45.0, -100.0, CoordFormat.UTM))
        assertEquals("56H 337440E 6291910N", Coords.text(-33.5, 151.25, CoordFormat.UTM))
        assertEquals("45.12345, -100.54321", Coords.text(45.12345, -100.54321, CoordFormat.DECIMAL))
        assertEquals("45°07'24.4\"N 100°32'35.6\"W", Coords.text(45.12345, -100.54321, CoordFormat.DMS))
        assertEquals("45°07'24\"N 100°32'36\"W", Coords.text(45.12345, -100.54321, CoordFormat.DMS, brief = true))
        assertEquals("33°30'00.0\"S 151°15'00.0\"E", Coords.text(-33.5, 151.25, CoordFormat.DMS))
    }

    @Test
    fun `seconds that round up carry into the minute and the degree`() {
        // 9.99999° is 9°59'59.964": one decimal of a second gives 10°00'00.0".
        assertEquals("10°00'00.0\"N 0°00'00.0\"E", Coords.text(9.99999, 0.0, CoordFormat.DMS))
        assertEquals("1°01'00\"N 0°00'00\"E", Coords.text(1.0 + 59.6 / 3600, 0.0, CoordFormat.DMS, brief = true))
    }

    @Test
    fun `near the poles MGRS and UTM give decimal degrees`() {
        assertEquals("85.00000, 10.00000", Coords.text(85.0, 10.0, CoordFormat.MGRS))
        assertEquals("-81.00000, 10.00000", Coords.text(-81.0, 10.0, CoordFormat.UTM))
    }

    private fun near(got: Pair<Double, Double>?, lat: Double, lon: Double, metres: Double = 2.0) {
        org.junit.Assert.assertNotNull("no position", got)
        val dy = (got!!.first - lat) * 111320
        val dx = (got.second - lon) * 111320 * Math.cos(Math.toRadians(lat))
        org.junit.Assert.assertTrue("${got.first}, ${got.second} is ${Math.hypot(dx, dy)} m off", Math.hypot(dx, dy) < metres)
    }

    @Test
    fun `typed positions read back from every format the app writes`() {
        for ((lat, lon) in listOf(45.009 to 10.0805, 61.32 to -149.5, -33.87 to 151.2, -54.8 to -68.3, 78.2 to 15.6, 0.5 to 0.5, -0.5 to -179.5)) {
            for (f in CoordFormat.entries) near(Coords.parse(Coords.text(lat, lon, f)), lat, lon)
            val mgrs = Coords.text(lat, lon, CoordFormat.MGRS)
            val back = Coords.parse(mgrs)!!
            assertEquals(mgrs, Coords.text(back.first, back.second, CoordFormat.MGRS))
        }
    }

    @Test
    fun `typed positions in the usual ways`() {
        near(Coords.parse("45.009, 10.0805"), 45.009, 10.0805)
        near(Coords.parse("45.009 10.0805"), 45.009, 10.0805)
        near(Coords.parse("10.0805E 45.009N"), 45.009, 10.0805)
        near(Coords.parse("N45 00.54 E10 04.83"), 45.009, 10.0805)
        near(Coords.parse("45 0 32.4 N 10 4 49.8 E"), 45.009, 10.0805)
        near(Coords.parse("-33.87 151.2"), -33.87, 151.2)
        near(Coords.parse("33°52'12\"S 151°12'E"), -33.87, 151.2, 3.0)
        near(Coords.parse("6vup6606901089"), Coords.parse("6V UP 66069 01089")!!.first, Coords.parse("6V UP 66069 01089")!!.second)
    }

    @Test
    fun `text that is not a position is refused`() {
        for (bad in listOf("", "hello", "100 200", "45.5N 46.5N", "10E 20W", "45 61 0 N 10 0 0 E", "33Z AA 1 1", "61 UP 123 1234", "45.5 -10.2 3")) {
            org.junit.Assert.assertNull(bad, Coords.parse(bad))
        }
    }
}
