package io.github.sentinel6systems.fieldmap

import io.github.sentinel6systems.fieldmap.data.Drawings
import io.github.sentinel6systems.fieldmap.data.Shape
import io.github.sentinel6systems.fieldmap.data.ShapeStore
import io.github.sentinel6systems.fieldmap.geo.Shapes
import io.github.sentinel6systems.fieldmap.share.Pending
import io.github.sentinel6systems.fieldmap.share.ShareMerge
import io.github.sentinel6systems.fieldmap.share.ShareState
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Circles, rectangles and polygons drawn on the device: as the server keeps them, read back, kept and named. */
class DrawShapesTest {
    private val by = "abcdef0123456789"
    private val at = "2026-11-28T12:00:00Z"
    private val circle = Shape("c1-0001", "", center = 38.840911 to -105.044307, radius = 250.0, kind = "circle", label = "C1", color = "#d7263d", shared = false)
    private val rect = Shape("r1-0001", "Hazards", Shapes.rectRing(38.85 to -105.0, 38.84 to -105.02), kind = "rect", label = "R1", color = "#1f5fa8", shared = false)
    private val polygon = Shape("p1-0001", "", listOf(38.84 to -105.04, 38.845 to -105.03, 38.85 to -105.045), kind = "polygon", label = "P1", shared = false)

    /** The server's rules for a shared area (fieldmap-server tools/share-server.py clean_marker). */
    private fun assertServerTakes(f: JSONObject, id: String) {
        assertEquals("Feature", f.getString("type"))
        assertEquals(id, f.getString("id"))
        val g = f.getJSONObject("geometry")
        assertEquals("Polygon", g.getString("type"))
        val rings = g.getJSONArray("coordinates")
        assertEquals("one ring", 1, rings.length())
        val ring = rings.getJSONArray(0)
        assertTrue("4 to 200 points: ${ring.length()}", ring.length() in 4..200)
        for (i in 0 until ring.length()) {
            val p = ring.getJSONArray(i)
            assertEquals(2, p.length())
            assertTrue(p.getDouble(0) in -180.0..180.0 && p.getDouble(1) in -90.0..90.0)
            // Six decimals at most, as the map in the browser sends them.
            for (k in 0..1) assertTrue(p.get(k).toString(), p.get(k).toString().substringAfter('.', "").length <= 6)
        }
        assertEquals("closed", ring.getJSONArray(0).toString(), ring.getJSONArray(ring.length() - 1).toString())
        val p = f.getJSONObject("properties")
        val fm = p.getJSONObject("fieldmap")
        assertEquals(id, fm.getString("id"))
        assertTrue(fm.getBoolean("shared"))
        assertEquals(by, p.getString("by"))
        assertEquals(at, p.getString("updated"))
        for (k in listOf("name", "stroke", "marker-color", "fill")) assertTrue(k, p.has(k))
        // The only lists in "fieldmap": a circle's center (one [lon, lat]), a rectangle's two corners.
        for (k in fm.keys()) if (fm.get(k) is JSONArray) assertTrue(k, k in setOf("center", "points"))
        if (fm.has("center")) assertEquals(2, fm.getJSONArray("center").length())
        if (fm.has("points")) { assertEquals(2, fm.getJSONArray("points").length()); assertEquals(2, fm.getJSONArray("points").getJSONArray(0).length()) }
    }

    @Test fun aShapeIsSharedAsTheMapInTheBrowserSharesIt() {
        val c = Drawings.sharedShapeFeature(circle, by, at)
        assertServerTakes(c, circle.id)
        val fm = c.getJSONObject("properties").getJSONObject("fieldmap")
        assertEquals("circle", fm.getString("kind"))
        assertEquals(-105.044307, fm.getJSONArray("center").getDouble(0), 1e-9)
        assertEquals(250.0, fm.getDouble("radius"), 0.0)
        assertEquals("traced with 96 points, closed", 97, c.getJSONObject("geometry").getJSONArray("coordinates").getJSONArray(0).length())
        assertFalse("Ungrouped has no group", fm.has("group"))

        val r = Drawings.sharedShapeFeature(rect, by, at)
        assertServerTakes(r, rect.id)
        assertEquals("Hazards", r.getJSONObject("properties").getJSONObject("fieldmap").getString("group"))
        assertEquals(5, r.getJSONObject("geometry").getJSONArray("coordinates").getJSONArray(0).length())

        assertServerTakes(Drawings.sharedShapeFeature(polygon, by, at), polygon.id)
        // The most corners a polygon drawn here has: a ring of 200 points, closed.
        val big = polygon.copy(ring = (0 until Shapes.MAX_CORNERS).map { 38.8 + it * 1e-4 to -105.0 + (it % 2) * 1e-3 })
        assertServerTakes(Drawings.sharedShapeFeature(big, by, at), big.id)
    }

    @Test fun aSharedShapeReadsBackAsTheSameShape() {
        for (s in listOf(circle, rect, polygon)) {
            val back = Drawings.shape(Drawings.sharedShapeFeature(s, by, at), s.id)
            assertNotNull(s.kind, back)
            back!!
            assertEquals(s.kind, back.kind)
            assertEquals(s.label, back.label)
            assertEquals(s.color, back.color)
            assertEquals(s.group, back.group)
            assertEquals(by, back.by)
            assertEquals(at, back.updated)
            assertTrue("a shape of the server is shared", back.shared)
            if (s.center != null) {
                assertEquals(s.center!!.first, back.center!!.first, 1e-6)
                assertEquals(s.center!!.second, back.center!!.second, 1e-6)
                assertEquals(s.radius, back.radius, 1e-9)
            } else {
                assertEquals(s.ring.size, back.ring.size)
                s.ring.zip(back.ring).forEach { (a, b) -> assertEquals(a.first, b.first, 1e-6); assertEquals(a.second, b.second, 1e-6) }
            }
        }
    }

    @Test fun anEditKeepsWhatTheServersFeatureHolds() {
        val served = Drawings.sharedShapeFeature(circle, "web", at)
        served.getJSONObject("properties").getJSONObject("fieldmap").put("unit", "ft")
        val s = circle.copy(shared = true, feature = served.toString(), label = "Pond", color = "#2a9d3f", group = "Water")
        val f = JSONObject(Drawings.editedShapeFeature(s, by, "2026-11-28T13:00:00Z"))
        val p = f.getJSONObject("properties")
        val fm = p.getJSONObject("fieldmap")
        assertEquals("ft", fm.getString("unit"))
        assertEquals("Pond", fm.getString("label"))
        assertEquals("Pond", p.getString("name"))
        assertEquals("#2a9d3f", p.getString("stroke"))
        assertEquals("#2a9d3f", fm.getString("color"))
        assertEquals("Water", fm.getString("group"))
        assertEquals(by, p.getString("by"))
        // With no feature yet (shared just now), a new one.
        assertServerTakes(JSONObject(Drawings.editedShapeFeature(circle, by, at)), circle.id)
    }

    @Test fun thisDevicesOwnShapesStayThroughTheServersAnswers() {
        val theirs = circle.copy(id = "srv-0001", shared = true)
        val mine = polygon
        val full = ShareState(1, true, emptyList(), emptyList(), emptyList(), shapes = emptyList())
        assertEquals("a full answer without them", listOf(mine), ShareMerge.shapes(listOf(theirs, mine), full))
        val removed = ShareState(2, false, emptyList(), emptyList(), listOf(mine.id))
        assertEquals("an id removed there is not this device's own", listOf(theirs, mine), ShareMerge.shapes(listOf(theirs, mine), removed))
        // Taken back here and still to be deleted there: the server's copy does not come back.
        val stillThere = ShareState(3, true, emptyList(), emptyList(), emptyList(), shapes = listOf(mine.copy(shared = true)))
        assertEquals(listOf(mine), ShareMerge.shapes(listOf(mine), stillThere, Pending(deleted = mapOf(mine.id to at))))
    }

    @Test fun theStoreKeepsWhetherAShapeIsSharedAndNamesNewOnes() {
        val dir = Files.createTempDirectory("shapes").toFile()
        try {
            val file = File(dir, "shapes.json")
            val store = ShapeStore(file)
            store.add(circle)
            store.add(rect.copy(shared = true, by = by, updated = at))
            store.add(polygon.copy(id = "srv-0002", shared = true, by = "web"))
            assertEquals(listOf(false, true, true), ShapeStore(file).shapes.map { it.shared })
            assertEquals(by, ShapeStore(file).shapes[1].by)
            assertEquals("C2", store.nextName("circle"))
            assertEquals("R2", store.nextName("rect"))
            assertEquals("P2", store.nextName("polygon"))
            // Another server: its shapes go; this device's stay, as its own.
            store.serverChanged(by)
            assertEquals(listOf(circle.id, rect.id), store.shapes.map { it.id })
            assertTrue(store.shapes.none { it.shared })
            // A file from before: every shape in it was the server's.
            val old = JSONObject(ShapeStore.write(listOf(circle)))
            old.getJSONArray("shapes").getJSONObject(0).remove("shared")
            assertTrue(ShapeStore.read(old.toString()).single().shared)
        } finally { dir.deleteRecursively() }
    }

    @Test fun drawingRules() {
        assertEquals(listOf(38.84 to -105.02, 38.84 to -105.0, 38.85 to -105.0, 38.85 to -105.02), rect.ring)
        assertFalse(Shapes.canFinish(2))
        assertTrue(Shapes.canFinish(3))
        assertTrue(Shapes.canAddCorner(Shapes.MAX_CORNERS - 1))
        assertFalse(Shapes.canAddCorner(Shapes.MAX_CORNERS))
    }

    @Test fun theFeaturesForTheServersOwnCheck() {
        // Written for fieldmap-server's tools/share-server.py clean_marker to read (docs/testing.md).
        val out = JSONArray().apply { for (s in listOf(circle, rect, polygon)) put(Drawings.sharedShapeFeature(s, by, at)) }
        File("build/shape-features.json").apply { parentFile?.mkdirs() }.writeText(out.toString())
    }
}
