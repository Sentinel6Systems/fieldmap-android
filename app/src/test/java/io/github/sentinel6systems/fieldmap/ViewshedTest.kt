package io.github.sentinel6systems.fieldmap

import io.github.sentinel6systems.fieldmap.ballistics.Viewshed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The viewshed: what a made-up ground hides and shows, as the server's terrain tool answers for the same ground. */
class ViewshedTest {
    private val grid = Viewshed.Grid(40.0, -75.0, 1000.0, 20.0)       // 101 × 101 cells
    private fun ground(height: (i: Int, j: Int) -> Float) = FloatArray(grid.n * grid.n) { height(it % grid.n, it / grid.n) }
    private fun at(cells: ByteArray, i: Int, j: Int) = cells[j * grid.n + i]

    @Test fun flatGroundIsSeenToTheRadius() {
        val cells = Viewshed.compute(grid, ground { _, _ -> 100f }, observer = 2.0, target = 0.0)
        val c = grid.c
        assertEquals(Viewshed.GROUND, at(cells, c, c))
        assertEquals(Viewshed.GROUND, at(cells, c + 40, c))
        assertEquals(Viewshed.GROUND, at(cells, c - 30, c + 30))
        // The corner of the square is outside the circle.
        assertEquals(Viewshed.NONE, at(cells, 0, 0))
        val share = Viewshed.share(cells)
        assertEquals(share.cells, share.ground)
    }

    @Test fun aWallHidesTheGroundBehindItAndATallTargetShowsOverIt() {
        // A wall 10 m high, 200 m east of the observer, running north to south.
        val c = grid.c
        val h = ground { i, _ -> if (i == c + 10) 110f else 100f }
        val low = Viewshed.compute(grid, h, observer = 2.0, target = 0.0)
        assertEquals(Viewshed.GROUND, at(low, c + 5, c))          // before the wall
        assertEquals(Viewshed.GROUND, at(low, c + 10, c))         // the wall's top
        assertEquals(Viewshed.HIDDEN, at(low, c + 20, c))         // behind it
        assertEquals(Viewshed.GROUND, at(low, c - 20, c))         // the other way
        // 400 m out the line over the wall is 16 m up: a 20 m mast shows, a 10 m one does not.
        assertEquals(Viewshed.TARGET, at(Viewshed.compute(grid, h, 2.0, 20.0), c + 20, c))
        assertEquals(Viewshed.HIDDEN, at(Viewshed.compute(grid, h, 2.0, 10.0), c + 20, c))
        // From above the wall's height more is seen.
        assertTrue(Viewshed.share(Viewshed.compute(grid, h, 30.0, 0.0)).ground > Viewshed.share(low).ground)
    }

    @Test fun noDataAtTheObserverGivesNothing() {
        val cells = Viewshed.compute(grid, ground { _, _ -> Float.NaN }, 2.0, 0.0)
        assertEquals(0, Viewshed.share(cells).cells)
    }

    @Test fun theEarthsCurveHidesFarFlatGround() {
        // Over 20 km of level sea, an eye 2 m up sees the surface to about 5.5 km (k = 7/6). A 20 m mast
        // shows to about 22 km, a 5 m one to about 14 km.
        val far = Viewshed.Grid(40.0, -75.0, 20000.0, 100.0)
        val sea = FloatArray(far.n * far.n)
        fun east(cells: ByteArray, km: Int) = cells[far.c * far.n + far.c + km * 10]
        val surface = Viewshed.compute(far, sea, 2.0, 0.0)
        assertEquals(Viewshed.GROUND, east(surface, 4))
        assertEquals(Viewshed.HIDDEN, east(surface, 8))
        assertEquals(Viewshed.TARGET, east(Viewshed.compute(far, sea, 2.0, 20.0), 19))
        val mast = Viewshed.compute(far, sea, 2.0, 5.0)
        assertEquals(Viewshed.TARGET, east(mast, 10))
        assertEquals(Viewshed.HIDDEN, east(mast, 19))
    }

    @Test fun thePictureCoversTheCircleNorthUp() {
        val cells = Viewshed.compute(grid, ground { _, j -> if (j <= grid.c) 100f else Float.NaN }, 2.0, 0.0)
        val picture = Viewshed.picture(grid, cells)
        val p = picture.frame
        assertTrue(p.west < -75.0 && p.east > -75.0 && p.south < 40.0 && p.north > 40.0)
        // About 1 km each way: 0.009 degrees of latitude.
        assertEquals(0.009, p.north - 40.0, 0.002)
        // Data only in the north half: the picture's top half has answers, its bottom half none.
        val top = (0 until p.width).count { picture.cells[(p.height / 4) * p.width + it] != Viewshed.NONE }
        val bottom = (0 until p.width).count { picture.cells[(p.height * 3 / 4) * p.width + it] != Viewshed.NONE }
        assertTrue(top > 0)
        assertEquals(0, bottom)
    }
}
