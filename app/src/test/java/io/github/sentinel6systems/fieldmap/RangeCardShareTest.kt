package io.github.sentinel6systems.fieldmap

import com.squareup.wire.ProtoReader
import io.github.sentinel6systems.fieldmap.ballistics.CardShare
import io.github.sentinel6systems.fieldmap.ballistics.CardTarget
import io.github.sentinel6systems.fieldmap.ballistics.RangeCard
import io.github.sentinel6systems.fieldmap.ballistics.RangeCardStore
import io.github.sentinel6systems.fieldmap.data.Drawings
import io.github.sentinel6systems.fieldmap.data.Marker
import io.github.sentinel6systems.fieldmap.mesh.MeshCodec
import io.github.sentinel6systems.fieldmap.share.Pending
import io.github.sentinel6systems.fieldmap.share.ShareJson
import io.github.sentinel6systems.fieldmap.share.ShareMerge
import io.github.sentinel6systems.fieldmap.share.ShareState
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID

/** A shared range card travels as shared markers: through the server's state, the merge and the mesh. */
class RangeCardShareTest {
    // Made here, not written out: real UUIDs give the mesh its real sizes.
    private val uid = UUID.randomUUID().toString()
    private val other = UUID.randomUUID().toString()
    private val cardId = UUID.randomUUID().toString()
    private val first = UUID.randomUUID().toString()
    private val second = UUID.randomUUID().toString()
    private val at = "2027-01-15T08:00:00Z"

    private fun card() = RangeCard(
        id = cardId, name = "North Ridge",
        targets = listOf(
            CardTarget(first, 1, "Gate", 48.51, -122.24, measured = 412.3, color = "#1f5fa8", updated = at, by = uid),
            CardTarget(second, 2, "", 48.52, -122.26, updated = at, by = uid),
        ),
        lockLat = 48.5, lockLon = -122.25, windSpeed = 3.25, windFrom = 270.0, lastNumber = 3,
        left = 300.5, right = 20.0, facing = 340.2, shared = true, updated = at, by = uid,
    )

    /** The server's answer to `state` with these shared markers in it, read as the app reads it. */
    private fun fromServer(items: List<Marker>, full: Boolean = true): ShareState = ShareJson.state(JSONObject().put("rev", 7).put("full", full)
        .put("markers", JSONArray().apply { items.forEach { put(JSONObject(ShareJson.marker(it))) } }).toString())!!

    @Test fun aCardGoesThroughTheServerAndComesBackTheSame() {
        val c = card()
        val items = CardShare.items(c)
        assertEquals(3, items.size)
        val state = fromServer(items)
        assertEquals(items, state.markers)
        assertEquals(c, CardShare.cards(state.markers, emptyList()).single())
        // The server takes one object of plain values in a marker's properties, besides "fieldmap".
        val properties = JSONObject(ShareJson.marker(items[1])).getJSONObject("properties")
        assertEquals("range-target", properties.getJSONObject("fieldmap").getString("kind"))
        // The server takes one level of objects of plain values (no lists), at most 32 keys.
        val values = properties.getJSONObject("card")
        assertTrue(values.length() <= 32)
        assertTrue(values.keys().asSequence().all { values.get(it).let { v -> v !is JSONObject && v !is JSONArray } })
        assertTrue(!properties.getJSONObject("fieldmap").has("card"))
    }

    @Test fun aCardItemIsNeverOneOfTheMarkers() {
        val f = File.createTempFile("markers", ".geojson").apply { delete(); deleteOnExit() }
        val store = io.github.sentinel6systems.fieldmap.data.MarkerStore(f)
        val items = CardShare.items(card())
        store.cardItems = { items }
        store.replaceAll(items + Marker("lq3k9zabc", 48.5, -122.25, "Water", "#1f5fa8"))
        assertEquals(listOf("lq3k9zabc"), store.markers.map { it.id })
        assertEquals(4, store.all.size)
        // Navigate's panels never get one; the sharing does.
        assertNull(store.get(items[0].id))
        assertEquals(items[0], store.item(items[0].id))
        assertEquals(1, store.addAll(Drawings.fromGeoJson(Drawings.toGeoJson(items + Marker("other123", 1.0, 2.0, "B", "#1f5fa8"), sharing = true), "#000000") { "x" }.markers))
    }

    @Test fun aCardItemFitsOnePacketAndComesBackOverTheMesh() {
        val c = card()
        for (m in CardShare.items(c)) {
            val bytes = MeshCodec.marker(m)!!
            assertTrue("${bytes.size} bytes", bytes.size <= 120)
            val back = MeshCodec.change(MeshCodec.decode(bytes)!!.card_item!!)!!
            assertEquals(m, back.marker)
        }
        // The longest name there is, in the widest letters: it still fits, or goes without its name.
        val worst = CardShare.items(c.copy(name = "🎯".repeat(15), windSpeed = 99.99, lastNumber = 9999))[0]
        assertTrue(MeshCodec.marker(worst)!!.size <= MeshCodec.MAX_PAYLOAD)
        val wide = CardShare.items(c.copy(name = "漢".repeat(Drawings.MAX_LABEL)))[0]
        assertTrue(MeshCodec.marker(wide)!!.size <= MeshCodec.MAX_PAYLOAD)
        // A deleted item goes as any deleted marker, by its id.
        val gone = MeshCodec.change(MeshCodec.decode(MeshCodec.deleted(c.targets[0].id, 1_800_000_123_456L, uid))!!.marker!!)!!
        assertNull(gone.marker)
        assertEquals(c.targets[0].id, gone.id)
    }

    @Test fun aNameTooLongForOnePacketIsCutNeverInHalfAnEmoji() {
        val item = CardShare.items(card())[0].copy(label = "\uD83C\uDFAF".repeat(100))
        val bytes = MeshCodec.marker(item)!!
        assertTrue("${bytes.size} bytes", bytes.size <= MeshCodec.MAX_PAYLOAD)
        val label = MeshCodec.decode(bytes)!!.card_item!!.label
        assertTrue(label.isNotEmpty() && item.label.startsWith(label) && label.length % 2 == 0)
    }

    @Test fun anUpdateFromAnAppBeforeRangeCardsKeepsTheCard() {
        val items = CardShare.items(card())
        // An older app renamed target 2: it comes back without its card, later.
        val plain = items[2].copy(label = "Barn", updated = "2027-01-15T09:00:00Z", card = null)
        val merged = ShareMerge.merge(items, ShareState(8, false, emptyList(), listOf(plain), emptyList()), Pending())
        assertEquals(items[2].card, merged.markers.first { it.id == plain.id }.card)
        // It moved target 1: its range from a rangefinder was for the old place.
        val moved = items[1].copy(lat = 48.515, updated = "2027-01-15T09:00:00Z", card = null)
        val after = ShareMerge.merge(items, ShareState(9, false, emptyList(), listOf(moved), emptyList()), Pending())
        val t = CardShare.cards(after.markers, listOf(card())).single().targets.first { it.number == 1 }
        assertEquals(48.515, t.lat, 0.0)
        assertNull(t.measured)
        // The same place again (as the mesh rounds it) keeps it.
        val near = CardShare.stale(card().targets[0], card().targets[0].copy(lat = 48.5100001))
        assertEquals(412.3, near.measured!!, 0.0)
    }

    @Test fun appsFromBeforeSkipACardItem() {
        val bytes = MeshCodec.marker(CardShare.items(card())[1])!!
        // Its only field at the top is number 7, which an app from before does not know (Wire keeps it as unknown).
        val r = ProtoReader(Buffer().write(bytes))
        val token = r.beginMessage()
        val tags = ArrayList<Int>()
        while (true) { val tag = r.nextTag(); if (tag == -1) break; tags += tag; r.skip() }
        r.endMessageAndGetUnknownFields(token)
        assertEquals(listOf(7), tags)
        // What such an app looks at is all empty.
        val m = MeshCodec.decode(bytes)!!
        assertNull(m.position); assertNull(m.marker); assertNull(m.arrow); assertNull(m.route); assertNull(m.text); assertNull(m.delivered)
    }

    @Test fun theMergeOfMarkersCarriesTheCard() {
        val c = card()
        val items = CardShare.items(c)
        // Another device renamed target 2 later and deleted target 1.
        val renamed = items[2].copy(label = "Barn", updated = "2027-01-15T09:00:00Z", by = other)
        val merged = ShareMerge.merge(items, ShareState(8, false, emptyList(), listOf(renamed), listOf(c.targets[0].id)), Pending())
        val back = CardShare.cards(merged.markers, listOf(c)).single()
        assertEquals(listOf("Barn"), back.targets.map { it.name })
        assertEquals(3, back.lastNumber)
        // A change made here and not sent yet stands.
        val mine = items[2].copy(label = "Tree", updated = "2027-01-15T10:00:00Z")
        val kept = ShareMerge.merge(items.take(2) + mine, ShareState(8, false, emptyList(), listOf(renamed), emptyList()), Pending(put = setOf(mine.id)))
        assertEquals("Tree", CardShare.cards(kept.markers, listOf(c)).single().targets.first { it.number == 2 }.name)
    }

    @Test fun aCardKnownOnlyByItsTargetsMakesNoCardItemUp() {
        val c = card()
        val targetsOnly = CardShare.items(c).drop(1)
        val known = CardShare.cards(targetsOnly, emptyList()).single()
        assertEquals("Shared Card", known.name)
        assertEquals("", known.updated)
        assertEquals(2, CardShare.items(known).size)
        // Its own item comes later: the card has its name, position and sector.
        assertEquals(c, CardShare.cards(CardShare.items(c), listOf(known)).single())
    }

    @Test fun theStoreTellsOfChangesMadeHereOnly() {
        val f = File.createTempFile("rangecards", ".json").apply { delete(); deleteOnExit() }
        val s = RangeCardStore(f)
        val told = ArrayList<Pair<RangeCard, RangeCard?>>()
        s.onChange = { before, after -> told += before to after }
        val own = s.card
        s.takeShared(listOf(card()))
        assertEquals(2, s.cards.size)
        assertEquals(own.id, s.card.id)
        assertTrue(told.isEmpty())
        s.select(card().id)
        s.put(s.card.copy(weatherAt = 5))
        s.stamp(s.card.copy(updated = "2027-01-15T11:00:00Z"))
        s.put(s.card.copy(windSpeed = 4.0))
        assertEquals(2, told.size)
        assertEquals("2027-01-15T11:00:00Z", told[1].first.updated)
        // What comes from the others keeps this phone's weather time; a card deleted elsewhere goes.
        s.takeShared(listOf(card().copy(name = "Ridge")))
        assertEquals("Ridge", s.card.name)
        assertEquals(5L, s.card.weatherAt)
        s.takeShared(emptyList())
        assertEquals(listOf(own.id), s.cards.map { it.id })
        s.remove(own.id)
        assertEquals(own.id, told.last().first.id)
        assertNull(told.last().second)
    }

    @Test fun anotherServerOrAFileGivesThisPhonesOwnCard() {
        val s = RangeCardStore(null)
        s.takeShared(listOf(card()))
        s.unshareAll()
        assertTrue(s.cards.none { it.shared || it.updated.isNotEmpty() || it.targets.any { t -> t.by.isNotEmpty() } })
        val copy = RangeCardStore(null).fromFile(s.export(card()))
        assertNotNull(copy)
        assertTrue(!copy!!.shared && copy.updated.isEmpty())
    }
}
