package io.github.sentinel6systems.fieldmap

import io.github.sentinel6systems.fieldmap.ballistics.RangeCard
import io.github.sentinel6systems.fieldmap.ballistics.RangeCardStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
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

    @Test fun twoLimitsInEitherOrderGiveTheSameSector() {
        // Across north: left 340, right 40, looking at 010.
        assertEquals(Triple(340.0, 40.0, 10.0), RangeCard.sector(340.0, 40.0))
        assertEquals(Triple(340.0, 40.0, 10.0), RangeCard.sector(40.0, 340.0))
        assertEquals(Triple(90.0, 150.0, 120.0), RangeCard.sector(150.0, 90.0))
        val card = RangeCard().withLimits(40.0, 340.0)
        assertEquals(10.0, card.facing!!, 1e-9)
        assertEquals(30.0, card.halfWidth, 1e-9)
        assertTrue(card.inSector(0.0))
        assertTrue(card.inSector(340.0))
        assertTrue(card.inSector(40.0))
        assertFalse(card.inSector(41.0))
        assertFalse(card.inSector(180.0))
    }

    @Test fun withoutLimitsEverythingIsInTheSector() {
        val card = RangeCard().withFacing(-90.0)
        assertEquals(270.0, card.facing!!, 1e-9)
        assertEquals(90.0, card.halfWidth, 1e-9)
        assertTrue(card.inSector(90.0))
    }

    @Test fun theSectorAndAMeasuredRangeAreKept() {
        val f = file()
        val s = RangeCardStore(f)
        val t = s.addTarget(40.0, -75.0)
        s.putTarget(t.copy(measured = 412.5, color = "#1f5fa8"))
        s.put(s.card.withLimits(350.0, 30.0))
        val again = RangeCardStore(f)
        assertEquals(s.card, again.card)
        assertEquals(412.5, again.card.targets[0].measured!!, 1e-9)
        assertEquals("#1f5fa8", again.card.targets[0].color)
        // A new target is red, as a new marker.
        assertEquals("#d7263d", s.addTarget(40.0, -75.0).color)
        assertEquals(10.0, again.card.facing!!, 1e-9)
    }

    @Test fun severalCardsAndTheOneInUse() {
        val f = file()
        val s = RangeCardStore(f)
        val first = s.card
        s.addTarget(40.0, -75.0)
        val second = s.add("North Ridge")
        assertEquals("North Ridge", s.card.name)
        assertTrue(s.card.targets.isEmpty())
        assertEquals(second.id, RangeCardStore(f).card.id)
        s.select(first.id)
        assertEquals(1, s.card.targets.size)
        s.remove(first.id)
        assertEquals(listOf("North Ridge"), RangeCardStore(f).cards.map { it.name })
        assertEquals(second.id, s.card.id)
    }

    @Test fun afterTheLastCardAnEmptyOneIsSaved() {
        val f = file()
        val s = RangeCardStore(f)
        val only = s.card
        s.addTarget(40.0, -75.0)
        s.remove(only.id)
        assertEquals(1, s.cards.size)
        assertTrue(s.card.targets.isEmpty())
        assertTrue(s.card.id != only.id)
        // On the phone too, not only in memory.
        assertEquals(s.card.id, RangeCardStore(f).card.id)
    }

    @Test fun aCardFileComesInAsANewCard() {
        val s = RangeCardStore(file())
        val t = s.addTarget(40.0, -75.0)
        s.putTarget(t.copy(name = "Gate", measured = 300.0))
        s.put(s.card.copy(name = "South", windSpeed = 2.0).withLimits(10.0, 60.0))
        val text = s.export(s.card)
        val other = RangeCardStore(file())
        val got = other.fromFile(text)!!
        assertEquals(s.card.copy(id = got.id, targets = got.targets), got)
        assertEquals(listOf("Gate"), got.targets.map { it.name })
        assertNotEquals(t.id, got.targets[0].id)
        assertEquals(got.id, other.card.id)
        // The same file again: a second card, the first one untouched.
        other.fromFile(text)
        assertEquals(2, other.cards.size)
        assertNull(other.fromFile("{\"type\":\"something else\"}"))
        assertNull(other.fromFile("not json"))
    }

    @Test fun theRingsRunALittlePastTheLimits() {
        // Left 340, right 040: from 330, across 80 degrees.
        val arc = RangeCard().withLimits(340.0, 40.0).arc!!
        assertEquals(330.0, arc.first, 1e-9)
        assertEquals(80.0, arc.second, 1e-9)
        // One direction: the half circle ahead. No sector: whole rings.
        assertEquals(0.0 to 180.0, RangeCard().withFacing(90.0).arc)
        assertNull(RangeCard().arc)
        assertEquals(1600, RangeCard.LIMIT_REACH)
    }
}
