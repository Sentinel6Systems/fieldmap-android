package io.github.sentinel6systems.fieldmap

import io.github.sentinel6systems.fieldmap.geo.Arrows
import io.github.sentinel6systems.fieldmap.geo.RouteProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Navigate Route: how far is left along the route, and whether the position is off it. */
class RouteProgressTest {
    // About 1112 m due north, then about 852 m due east.
    private val start = 40.0 to -75.0
    private val corner = 40.01 to -75.0
    private val end = 40.01 to -74.99
    private val line = listOf(start, corner, end)
    private val total = Arrows.inverse(start.first, start.second, corner.first, corner.second).first +
        Arrows.inverse(corner.first, corner.second, end.first, end.second).first

    @Test fun halfwayUpTheFirstLeg() {
        val w = RouteProgress.where(line, 40.005, -75.0)!!
        assertEquals(total - 556.0, w.remaining, 2.0)
        assertEquals(0.0, w.off, 0.5)
        assertFalse(w.offRoute)
        assertFalse(w.arrived)
    }

    @Test fun besideTheLineCountsFromTheNearestPlaceOnIt() {
        // About 85 m east of the first leg's middle: off the route, the same distance left.
        val w = RouteProgress.where(line, 40.005, -74.999)!!
        assertEquals(total - 556.0, w.remaining, 2.0)
        assertEquals(85.0, w.off, 1.0)
        assertTrue(w.offRoute)
    }

    @Test fun beforeTheStartAllIsLeft() {
        val w = RouteProgress.where(line, 39.999, -75.0)!!
        assertEquals(total, w.remaining, 0.5)
        assertEquals(111.0, w.off, 1.0)
    }

    @Test fun atTheEndItIsArrived() {
        val w = RouteProgress.where(line, 40.01, -74.9901)!!
        assertTrue(w.remaining < RouteProgress.ARRIVED_M)
        assertTrue(w.arrived)
    }

    @Test fun outAndBackKeepsToThePartItWasOn() {
        // There and back on the same road: the same place is on the way out and on the way back.
        val back = listOf(start, corner, start)
        val leg = Arrows.inverse(start.first, start.second, corner.first, corner.second).first
        val out = RouteProgress.where(back, 40.005, -75.0, previous = 400.0)!!
        assertEquals(2 * leg - 556.0, out.remaining, 2.0)
        val home = RouteProgress.where(back, 40.005, -75.0, previous = 1600.0)!!
        assertEquals(556.0, home.remaining, 2.0)
    }

    @Test fun noLineNoProgress() {
        assertNull(RouteProgress.where(listOf(start), 40.0, -75.0))
    }
}
