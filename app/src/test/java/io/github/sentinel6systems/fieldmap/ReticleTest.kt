package io.github.sentinel6systems.fieldmap

import io.github.sentinel6systems.fieldmap.ballistics.FocalPlane
import io.github.sentinel6systems.fieldmap.ballistics.ReticleDrawing
import io.github.sentinel6systems.fieldmap.ballistics.ReticlePacks
import io.github.sentinel6systems.fieldmap.ballistics.ReticleStore
import io.github.sentinel6systems.fieldmap.ballistics.ReticleUnits
import io.github.sentinel6systems.fieldmap.ballistics.Units
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Reticle packs (format v1), made here from the app's generic geometry: no third-party pack is used. */
class ReticleTest {
    private fun entry(id: String, vararg extra: Pair<String, Any?>) = JSONObject().put("id", id).put("name", id).put("file", "svg/$id.svg")
        .put("units", "MIL").put("center", JSONArray(listOf(100, 100))).put("unit_px", 10).put("focal_plane", "FFP")
        .apply { for ((k, v) in extra) put(k, v ?: JSONObject.NULL) }

    private fun pack(vararg entries: JSONObject, name: String = "Test Pack") =
        JSONObject().put("format", "reticle-pack").put("version", 1).put("name", name).put("reticles", JSONArray(entries.toList())).toString()

    private fun zip(files: Map<String, String>): ByteArray = ByteArrayOutputStream().also { b ->
        ZipOutputStream(b).use { z -> for ((n, t) in files) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }.toByteArray()

    private val svg = ReticleDrawing.svg(ReticleDrawing.Spec(ReticleUnits.MIL, 10.0, 10.0, 10.0, 1.0)).first

    @Test fun entriesAreCheckedOneByOne() {
        val text = pack(
            entry("good"),
            entry("good"),                                                   // repeated id
            entry("missing").put("file", "svg/nothere.svg"),
            entry("escape").put("file", "../etc/x.svg"),
            entry("units").put("units", "inch"),
            entry("center").put("center", JSONArray(listOf(1))),
            entry("zero").put("unit_px", 0),
            entry("unknown-units").put("units", "unknown").put("unit_px", 0).put("note", "From a photo; scale not measured."),
            entry("sfp-no-mag").put("focal_plane", "SFP"),
            entry("focal").put("focal_plane", "rear"),
        )
        val files = setOf("svg/good.svg", "svg/missing.svg", "svg/units.svg", "svg/center.svg", "svg/zero.svg", "svg/unknown-units.svg", "svg/sfp-no-mag.svg", "svg/focal.svg")
        val c = ReticlePacks.parse(text) { f -> if (f in files) 100L else null }
        assertEquals(listOf("good", "unknown-units", "sfp-no-mag"), c.reticles.map { it.id })
        assertEquals(7, c.skipped.size)
        // Units unknown: kept, with its note, but no hold.
        val unknown = c.reticles[1]
        assertEquals("From a photo; scale not measured.", unknown.note)
        assertNull(ReticlePacks.hold(unknown, 0.001, 0.002, null))
        // SFP without a calibrated magnification is treated as unknown focal plane (drawn as FFP).
        assertEquals(FocalPlane.UNKNOWN, c.reticles[2].focalPlane)
    }

    @Test fun aPackThatIsNotVersion1IsRefused() {
        for (bad in listOf("not json", """{"format":"other","version":1,"reticles":[]}""", """{"format":"reticle-pack","version":2,"reticles":[]}""")) {
            try { ReticlePacks.parse(bad) { null }; throw AssertionError("accepted: $bad") } catch (e: ReticlePacks.Refused) {}
        }
    }

    @Test fun holdsGoOppositeTheCorrection() {
        val r = ReticlePacks.parse(pack(entry("a"))) { 1L }.reticles[0]
        // Dial 2 MIL up and 0.5 MIL right: hold the mark 2 MIL below and 0.5 MIL left of the center.
        val h = ReticlePacks.hold(r, 0.5 * Units.MIL, 2 * Units.MIL, null)!!
        assertEquals(95.0, h.x, 1e-9)
        assertEquals(120.0, h.y, 1e-9)
        // An MOA correction on a MIL reticle is converted exactly.
        val m = ReticlePacks.hold(r, 0.0, 3.4377 * Units.MOA, null)!!
        assertEquals(1.0, m.marksDown, 1e-4)
    }

    @Test fun secondFocalPlaneHoldsAtThreeMagnifications() {
        val r = ReticlePacks.parse(pack(entry("s").put("focal_plane", "SFP").put("calibrated_mag", 10))) { 1L }.reticles[0]
        val up = 2 * Units.MIL
        // At 10x the marks are true: 2 MIL. At 5x each mark covers 2 MIL: hold 1 mark. At 20x each covers 0.5: hold 4.
        for ((mag, marks) in listOf(10.0 to 2.0, 5.0 to 1.0, 20.0 to 4.0)) {
            val h = ReticlePacks.hold(r, 0.0, up, mag)!!
            assertEquals("at ${mag}x", marks, h.marksDown, 1e-9)
            assertEquals(100 + marks * 10, h.y, 1e-9)
            assertEquals(10.0 / mag, ReticlePacks.subtension(r, mag), 1e-12)
        }
        // FFP: the same at every magnification.
        val f = ReticlePacks.parse(pack(entry("f"))) { 1L }.reticles[0]
        assertEquals(2.0, ReticlePacks.hold(f, 0.0, up, 20.0)!!.marksDown, 1e-9)
    }

    @Test fun packsLoadFromAZipAndAreReplacedByName() {
        val root = Files.createTempDirectory("reticles").toFile().also { it.deleteOnExit() }
        val store = ReticleStore(File(root, "reticles"))
        assertTrue(store.packs().first().builtIn)                                     // the generic pack is always there
        assertEquals(6, store.packs().first().contents.reticles.size)
        val good = zip(mapOf("my-pack/pack.json" to pack(entry("a"), entry("b").put("file", "svg/none.svg")), "my-pack/svg/a.svg" to svg))
        val first = store.loadZip(ByteArrayInputStream(good), replace = false) as ReticleStore.Result.Loaded
        assertEquals(listOf("a"), first.pack.contents.reticles.map { it.id })
        assertEquals(1, first.pack.contents.skipped.size)
        assertTrue(store.find("${first.pack.dir}/a") != null)
        assertTrue(store.loadZip(ByteArrayInputStream(good), replace = false) is ReticleStore.Result.SameName)
        val again = store.loadZip(ByteArrayInputStream(good), replace = true) as ReticleStore.Result.Loaded
        assertTrue(again.replaced)
        assertEquals(2, store.packs().size)
        store.remove(again.pack.dir)
        assertEquals(1, store.packs().size)
    }

    @Test fun badZipsAreRefusedAndLeaveNothingBehind() {
        val root = Files.createTempDirectory("reticles").toFile().also { it.deleteOnExit() }
        val store = ReticleStore(File(root, "reticles"))
        val slip = zip(mapOf("pack.json" to pack(entry("a")), "svg/a.svg" to svg, "../../evil.txt" to "x"))
        assertTrue(store.loadZip(ByteArrayInputStream(slip), false) is ReticleStore.Result.Refused)
        assertTrue(!File(root, "evil.txt").exists())
        assertTrue(store.loadZip(ByteArrayInputStream("not a zip at all".toByteArray()), false) is ReticleStore.Result.Refused)
        assertTrue(store.loadZip(ByteArrayInputStream(zip(mapOf("readme.txt" to "hi"))), false) is ReticleStore.Result.Refused)
        // Too large: 21 MB of one file.
        val huge = ByteArrayOutputStream().also { b -> ZipOutputStream(b).use { z ->
            z.putNextEntry(ZipEntry("pack.json")); z.write(pack(entry("a")).toByteArray()); z.closeEntry()
            z.putNextEntry(ZipEntry("svg/a.svg")); z.write(ByteArray(21 * 1024 * 1024)); z.closeEntry()
        } }.toByteArray()
        assertTrue(store.loadZip(ByteArrayInputStream(huge), false) is ReticleStore.Result.Refused)
        assertEquals(1, store.packs().size)
    }

    @Test fun myReticlesAreKeptInTheirOwnPack() {
        val root = Files.createTempDirectory("reticles").toFile().also { it.deleteOnExit() }
        val store = ReticleStore(File(root, "reticles"))
        val (r, text) = ReticleDrawing.entry("mine-1", "My Scope", ReticleDrawing.Spec(ReticleUnits.MOA, 20.0, 20.0, 20.0, 2.0, 1.0, 5), FocalPlane.SFP, 12.0)
        store.saveMine(r, text)
        val found = store.find("${ReticleStore.MINE}/mine-1")!!
        assertEquals(12.0, found.second.calibratedMag)
        assertTrue(store.svg(found.first, found.second)!!.startsWith("<svg"))
        store.deleteMine("mine-1")
        assertNull(store.find("${ReticleStore.MINE}/mine-1"))
    }

    @Test fun theGenericGridPutsItsMarksWhereItSays() {
        // MIL hash: center at 10 MIL in from the edges, 10 SVG units per MIL.
        val (text, cx, cy) = ReticleDrawing.svg(ReticleDrawing.Spec(ReticleUnits.MIL, 10.0, 10.0, 10.0, 1.0, 0.2, 2, posts = 8.0))
        assertEquals(100.0, cx, 1e-9); assertEquals(100.0, cy, 1e-9)
        assertTrue(text.contains("viewBox=\"0 0 200 200\""))
        // The 1 MIL mark below the center is at y = 110.
        assertTrue(text.contains("y1=\"110\" x2=\"103\" y2=\"110\""))
        assertTrue(ReticlePacks.safePath("svg/a.svg") && !ReticlePacks.safePath("svg/../a.svg") && !ReticlePacks.safePath("/a.svg"))
    }
}
