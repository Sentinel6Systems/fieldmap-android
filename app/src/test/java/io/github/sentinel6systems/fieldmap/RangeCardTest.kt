package io.github.sentinel6systems.fieldmap

import io.github.sentinel6systems.fieldmap.ballistics.RangeCard
import io.github.sentinel6systems.fieldmap.ballistics.RangeCardStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The range cards: their file, the targets' numbers, and the card's wind as each shot meets it. */
class RangeCardTest {
    private fun file() = File.createTempFile("rangecards", ".json").apply { delete(); deleteOnExit() }

    @Test fun theStoreReadsBackWhatItWrote() {
        val f = file()
        val s = RangeCardStore(f)
        val a = s.addTarget(40.0, -75.0)
        s.addTarget(40.001, -75.002)
        s.putTarget(a.copy(name = "Gate"))
        s.put(s.card.copy(lockLat = 39.99, lockLon = -75.01, windSpeed = 3.5, windFrom = 225.0, weatherAt = 1234L))
        val again = RangeCardStore(f)
        assertEquals(s.card, again.card)
        assertEquals("1 · Gate", again.card.targets[0].title)
        assertEquals("2 · Target 2", again.card.targets[1].title)
        assertTrue(again.card.locked)
    }

    @Test fun aNumberIsNotGivenTwice() {
        val f = file()
        val s = RangeCardStore(f)
        s.addTarget(40.0, -75.0)
        val two = s.addTarget(40.0, -75.0)
        s.removeTarget(two.id)
        assertEquals(3, s.addTarget(40.0, -75.0).number)
        assertEquals(listOf(1, 3), RangeCardStore(f).card.targets.map { it.number })
        // Also after the last one went, and the app was closed in between.
        val again = RangeCardStore(f)
        again.removeTarget(again.card.targets.last().id)
        assertEquals(4, RangeCardStore(f).addTarget(40.0, -75.0).number)
    }

    @Test fun aDamagedFileStartsWithAnEmptyCard() {
        val f = file().apply { writeText("{not json") }
        assertTrue(RangeCardStore(f).card.targets.isEmpty())
    }

    @Test fun theWindMeetsEachShotOnItsOwnClock() {
        val west = RangeCard(windFrom = 270.0)
        assertEquals(9.0, west.windClock(0.0), 1e-9)       // shooting north: from the left
        assertEquals(0.0, west.windClock(270.0), 1e-9)     // shooting west: in the face (12)
        assertEquals(6.0, west.windClock(90.0), 1e-9)      // shooting east: from behind
        assertEquals(3.0, west.windClock(180.0), 1e-9)     // shooting south: from the right
        assertEquals(10.5, west.windClock(315.0 + 360), 1e-9)
    }

    @Test fun theCompassNamesTheNearestOfEight() {
        assertEquals("N", RangeCard.compass(350.0))
        assertEquals("N", RangeCard.compass(22.0))
        assertEquals("NE", RangeCard.compass(23.0))
        assertEquals("W", RangeCard.compass(-90.0))
        assertEquals("NW", RangeCard.compass(315.0))
    }
}
