package io.github.sentinel6systems.fieldmap.ballistics

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** The angular unit a reticle is drawn in; UNKNOWN: drawn, but no hold points (the scale is not known). */
enum class ReticleUnits(val radians: Double?) { MIL(Units.MIL), MOA(Units.MOA), UNKNOWN(null) }

enum class FocalPlane { FFP, SFP, UNKNOWN }

/**
 * One reticle of a pack (reticle pack format v1). Coordinates in the SVG's user units.
 *
 * @property unitPx SVG user units per 1 MIL (or 1 MOA) at the calibrated magnification.
 * @property focalPlane as the pack says; an SFP entry without a calibrated magnification is treated as UNKNOWN.
 */
data class Reticle(
    val id: String,
    val name: String,
    val maker: String,
    val file: String,
    val units: ReticleUnits,
    val note: String,
    val centerX: Double,
    val centerY: Double,
    val unitPx: Double,
    val focalPlane: FocalPlane,
    val calibratedMag: Double?,
    val magRange: Pair<Double, Double>?,
) {
    /** Whether the reticle's marks change size with the magnification, and by how much is known. */
    val sfp: Boolean get() = focalPlane == FocalPlane.SFP && calibratedMag != null
}

/** Where to put the reticle on the target for a correction. */
data class Hold(
    /** The point in SVG user units. */
    val x: Double, val y: Double,
    /** The hold read off the reticle's own marks (left negative, down positive), in its units at this magnification. */
    val marksRight: Double, val marksDown: Double,
)

/** A pack's contents after the checks: the reticles that can be used, and why the others were skipped. */
data class PackContents(val name: String, val reticles: List<Reticle>, val skipped: List<String>)

/** The reticle pack format v1 (see the spec): pack.json and one SVG per reticle. */
object ReticlePacks {
    const val MAX_PACK_BYTES = 20L * 1024 * 1024
    const val MAX_SVG_BYTES = 2L * 1024 * 1024
    const val MAX_ENTRIES = 2000

    class Refused(message: String) : Exception(message)

    /**
     * Reads pack.json. `size` gives a file's size in bytes inside the pack (null when it is not there).
     * A pack that is not format "reticle-pack" version 1 is refused as a whole; a bad entry is skipped
     * with a short reason. Never throws anything but [Refused].
     */
    fun parse(text: String, size: (String) -> Long?): PackContents {
        val o = try { JSONObject(text) } catch (e: Exception) { throw Refused("pack.json is not valid JSON.") }
        if (o.optString("format") != "reticle-pack") throw Refused("pack.json is not a reticle pack (format is not \"reticle-pack\").")
        if (o.optInt("version", -1) != 1) throw Refused("This pack is version ${o.opt("version")}; the app reads version 1.")
        val name = o.optString("name").trim().ifEmpty { "Unnamed Pack" }
        val list = o.optJSONArray("reticles") ?: throw Refused("pack.json has no \"reticles\" list.")
        val out = ArrayList<Reticle>()
        val skipped = ArrayList<String>()
        val ids = HashSet<String>()
        for (i in 0 until list.length()) {
            if (i >= MAX_ENTRIES) { skipped += "Entries after the ${MAX_ENTRIES}th: too many in one pack."; break }
            val e = list.optJSONObject(i)
            val label = e?.optString("id")?.ifEmpty { null } ?: "#${i + 1}"
            fun skip(why: String) { skipped += "$label: $why" }
            if (e == null) { skip("not an object."); continue }
            val id = e.optString("id").trim()
            if (id.isEmpty()) { skip("no id."); continue }
            if (!ids.add(id)) { skip("id used twice."); continue }
            val file = e.optString("file").trim()
            if (file.isEmpty()) { skip("no file."); continue }
            if (!safePath(file)) { skip("file path leaves the pack."); continue }
            val bytes = size(file)
            if (bytes == null) { skip("file $file not found."); continue }
            if (bytes > MAX_SVG_BYTES) { skip("file $file is larger than 2 MB."); continue }
            val units = when (e.optString("units")) { "MIL" -> ReticleUnits.MIL; "MOA" -> ReticleUnits.MOA; "unknown" -> ReticleUnits.UNKNOWN; else -> null }
            if (units == null) { skip("units must be MIL, MOA or unknown."); continue }
            val c = e.optJSONArray("center")
            val cx = c?.optDouble(0, Double.NaN) ?: Double.NaN
            val cy = c?.optDouble(1, Double.NaN) ?: Double.NaN
            if (c == null || c.length() != 2 || !cx.isFinite() || !cy.isFinite()) { skip("center must be two numbers."); continue }
            val unitPx = e.optDouble("unit_px", Double.NaN)
            if (units != ReticleUnits.UNKNOWN && !(unitPx > 0)) { skip("unit_px must be above 0."); continue }
            var focal = when (e.optString("focal_plane")) { "FFP" -> FocalPlane.FFP; "SFP" -> FocalPlane.SFP; "unknown" -> FocalPlane.UNKNOWN; else -> null }
            if (focal == null) { skip("focal_plane must be FFP, SFP or unknown."); continue }
            val cal = e.optDouble("calibrated_mag", Double.NaN).takeIf { it.isFinite() && it > 0 }
            if (focal == FocalPlane.SFP && cal == null) focal = FocalPlane.UNKNOWN
            val range = e.optJSONArray("mag_range")?.let { r ->
                val a = r.optDouble(0, Double.NaN); val b = r.optDouble(1, Double.NaN)
                if (a.isFinite() && b.isFinite() && a > 0 && b >= a) a to b else null
            }
            out += Reticle(id, e.optString("name").trim().ifEmpty { id }, e.optString("maker").trim(), file, units, e.optString("note").trim(),
                cx, cy, if (unitPx.isFinite()) unitPx else 0.0, focal, cal, range)
        }
        return PackContents(name, out, skipped)
    }

    /** A path inside the pack: relative, no "..", no backslashes or drive letters. */
    fun safePath(path: String): Boolean {
        if (path.isEmpty() || path.startsWith("/") || path.contains('\\') || path.contains(':') || path.contains('\u0000')) return false
        return path.split('/').none { it == ".." || it == "." || it.isEmpty() }
    }

    /**
     * Where to hold for a correction (dial `right` and `up`, rad): the reticle mark opposite the correction.
     * Null when the reticle's units are unknown. For SFP, `magnification` (null: the calibrated one) scales it:
     * each mark covers calibrated/current true units, so the hold sits current/calibrated further out.
     */
    fun hold(r: Reticle, right: Double, up: Double, magnification: Double?): Hold? {
        val u = r.units.radians ?: return null
        val scale = if (r.sfp && magnification != null && magnification > 0) magnification / r.calibratedMag!! else 1.0
        val marksRight = -right / u * scale
        val marksDown = up / u * scale
        return Hold(r.centerX + marksRight * r.unitPx, r.centerY + marksDown * r.unitPx, marksRight, marksDown)
    }

    /** How many true units one of the reticle's units covers at a magnification (1 for FFP). */
    fun subtension(r: Reticle, magnification: Double?): Double =
        if (r.sfp && magnification != null && magnification > 0) r.calibratedMag!! / magnification else 1.0

    fun toJson(name: String, reticles: List<Reticle>): String = JSONObject()
        .put("format", "reticle-pack").put("version", 1).put("name", name)
        .put("reticles", JSONArray().apply {
            for (r in reticles) put(JSONObject().put("id", r.id).put("name", r.name).put("maker", r.maker).put("file", r.file)
                .put("units", when (r.units) { ReticleUnits.MIL -> "MIL"; ReticleUnits.MOA -> "MOA"; ReticleUnits.UNKNOWN -> "unknown" })
                .apply { if (r.note.isNotEmpty()) put("note", r.note) }
                .put("center", JSONArray(listOf(r.centerX, r.centerY))).put("unit_px", r.unitPx)
                .put("focal_plane", when (r.focalPlane) { FocalPlane.FFP -> "FFP"; FocalPlane.SFP -> "SFP"; FocalPlane.UNKNOWN -> "unknown" })
                .put("calibrated_mag", r.calibratedMag ?: JSONObject.NULL)
                .apply { r.magRange?.let { put("mag_range", JSONArray(listOf(it.first, it.second))) } })
        }).toString(1)
}

/**
 * Reticles drawn from simple geometry: the app's generic ones, and "My Reticle", which the person describes
 * from their own scope's manual. No manufacturer's drawing is used.
 */
object ReticleDrawing {
    /**
     * A grid reticle as SVG. Distances in the reticle's units; `unitPx` SVG units per unit.
     *
     * @param main spacing of the main marks; @param minor spacing of the small marks (0 = none);
     * @param numberEvery a number at every n-th main mark (0 = none); @param dots dots instead of hash lines.
     * @param posts thick posts from this far out to the edge (0 = none).
     */
    data class Spec(
        val units: ReticleUnits, val up: Double, val down: Double, val side: Double,
        val main: Double, val minor: Double = 0.0, val numberEvery: Int = 0, val dots: Boolean = false,
        val centerDot: Boolean = false, val posts: Double = 0.0, val unitPx: Double = 10.0,
        val bdcDrops: List<Double> = emptyList(),
    )

    private fun n(v: Double) = String.format(Locale.US, "%.3f", v).trimEnd('0').trimEnd('.')

    /** The SVG text, and the center in SVG units. */
    fun svg(s: Spec): Triple<String, Double, Double> {
        val p = s.unitPx
        val w = 2 * s.side * p
        val h = (s.up + s.down) * p
        val cx = s.side * p
        val cy = s.up * p
        val thin = 0.04 * p * (if (s.units == ReticleUnits.MOA) 3.4 else 1.0)
        val sb = StringBuilder()
        sb.append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 ${n(w)} ${n(h)}\">")
        sb.append("<g stroke=\"#000\" stroke-width=\"${n(thin)}\" fill=\"none\">")
        // The crosshair, thin inside the posts.
        val inner = if (s.posts > 0) s.posts else maxOf(s.side, s.up, s.down)
        sb.append("<line x1=\"${n(cx - minOf(inner, s.side) * p)}\" y1=\"${n(cy)}\" x2=\"${n(cx + minOf(inner, s.side) * p)}\" y2=\"${n(cy)}\"/>")
        sb.append("<line x1=\"${n(cx)}\" y1=\"${n(cy - minOf(inner, s.up) * p)}\" x2=\"${n(cx)}\" y2=\"${n(cy + minOf(inner, s.down) * p)}\"/>")
        sb.append("</g>")
        if (s.posts > 0) {
            val t = 6 * thin
            sb.append("<g fill=\"#000\">")
            if (s.side > s.posts) {
                sb.append("<rect x=\"0\" y=\"${n(cy - t / 2)}\" width=\"${n((s.side - s.posts) * p)}\" height=\"${n(t)}\"/>")
                sb.append("<rect x=\"${n(cx + s.posts * p)}\" y=\"${n(cy - t / 2)}\" width=\"${n((s.side - s.posts) * p)}\" height=\"${n(t)}\"/>")
            }
            if (s.up > s.posts) sb.append("<rect x=\"${n(cx - t / 2)}\" y=\"0\" width=\"${n(t)}\" height=\"${n((s.up - s.posts) * p)}\"/>")
            if (s.down > s.posts) sb.append("<rect x=\"${n(cx - t / 2)}\" y=\"${n(cy + s.posts * p)}\" width=\"${n(t)}\" height=\"${n((s.down - s.posts) * p)}\"/>")
            sb.append("</g>")
        }
        // Marks along the four arms, out to the posts or the edge.
        fun marks(step: Double, len: Double, dotR: Double) {
            if (step <= 0) return
            val k0 = 1
            for ((dx, dy, reach) in listOf(Triple(1, 0, s.side), Triple(-1, 0, s.side), Triple(0, 1, s.down), Triple(0, -1, s.up))) {
                val limit = if (s.posts > 0) minOf(reach, s.posts) else reach
                var k = k0
                while (k * step <= limit + 1e-9) {
                    val x = cx + dx * k * step * p
                    val y = cy + dy * k * step * p
                    if (s.dots) sb.append("<circle cx=\"${n(x)}\" cy=\"${n(y)}\" r=\"${n(dotR * p)}\" fill=\"#000\"/>")
                    else if (dx != 0) sb.append("<line x1=\"${n(x)}\" y1=\"${n(y - len * p / 2)}\" x2=\"${n(x)}\" y2=\"${n(y + len * p / 2)}\" stroke=\"#000\" stroke-width=\"${n(thin)}\"/>")
                    else sb.append("<line x1=\"${n(x - len * p / 2)}\" y1=\"${n(y)}\" x2=\"${n(x + len * p / 2)}\" y2=\"${n(y)}\" stroke=\"#000\" stroke-width=\"${n(thin)}\"/>")
                    k++
                }
            }
        }
        val big = if (s.units == ReticleUnits.MOA) 0.12 else 0.04
        marks(s.minor, s.main * 0.3, s.main * big * 0.6)
        marks(s.main, s.main * 0.6, s.main * big)
        if (s.numberEvery > 0) {
            val size = s.main * 0.7 * p
            var k = s.numberEvery
            // Not at the very edge, where the number would be cut off.
            while (k * s.main < minOf(s.down, if (s.posts > 0) s.posts else s.down) - 1e-9) {
                sb.append("<text x=\"${n(cx + s.main * 0.5 * p)}\" y=\"${n(cy + k * s.main * p + size * 0.35)}\" font-size=\"${n(size)}\" font-family=\"sans-serif\" fill=\"#000\">${n(k * s.main)}</text>")
                k += s.numberEvery
            }
            k = s.numberEvery
            while (k * s.main < minOf(s.side, if (s.posts > 0) s.posts else s.side) - 1e-9) {
                sb.append("<text x=\"${n(cx + k * s.main * p)}\" y=\"${n(cy - s.main * 0.5 * p)}\" font-size=\"${n(size)}\" font-family=\"sans-serif\" text-anchor=\"middle\" fill=\"#000\">${n(k * s.main)}</text>")
                k += s.numberEvery
            }
        }
        for (d in s.bdcDrops) sb.append("<circle cx=\"${n(cx)}\" cy=\"${n(cy + d * p)}\" r=\"${n(0.5 * p)}\" fill=\"#000\"/>")
        if (s.centerDot) sb.append("<circle cx=\"${n(cx)}\" cy=\"${n(cy)}\" r=\"${n(if (s.units == ReticleUnits.MOA) 0.25 * p else 0.05 * p)}\" fill=\"#000\"/>")
        sb.append("</svg>")
        return Triple(sb.toString(), cx, cy)
    }

    /** One reticle of a pack from a spec: its entry and its SVG text. */
    fun entry(id: String, name: String, s: Spec, focal: FocalPlane, calibratedMag: Double?, note: String = ""): Pair<Reticle, String> {
        val (text, cx, cy) = svg(s)
        return Reticle(id, name, "", "svg/$id.svg", s.units, note, cx, cy, s.unitPx, focal, calibratedMag, null) to text
    }

    /** The app's own generic reticles: simple patterns, not any maker's. */
    fun generic(): List<Pair<Reticle, String>> = listOf(
        entry("mil-hash", "MIL Hash", Spec(ReticleUnits.MIL, 10.0, 10.0, 10.0, main = 1.0, minor = 0.2, numberEvery = 2, posts = 8.0), FocalPlane.FFP, null),
        entry("moa-hash", "MOA Hash", Spec(ReticleUnits.MOA, 40.0, 40.0, 40.0, main = 2.0, minor = 1.0, numberEvery = 5, posts = 30.0, unitPx = 4.0), FocalPlane.FFP, null),
        entry("mil-dot", "Mil-Dot", Spec(ReticleUnits.MIL, 8.0, 8.0, 8.0, main = 1.0, dots = true, posts = 5.0), FocalPlane.SFP, 10.0,
            "Generic mil-dot: dots 1 MIL apart at 10x. Many scopes are calibrated at another magnification: check the manual."),
        entry("thick-thin", "Thick-Thin Crosshair", Spec(ReticleUnits.MOA, 40.0, 40.0, 40.0, main = 0.0, posts = 8.0, unitPx = 4.0), FocalPlane.SFP, 10.0,
            "Generic thick-thin crosshair: thin lines 8 MOA from the center to each post at 10x. Measure your own scope before holding with it."),
        entry("fine-crosshair", "Fine Crosshair", Spec(ReticleUnits.MOA, 40.0, 40.0, 40.0, main = 0.0, centerDot = true, unitPx = 4.0), FocalPlane.FFP, null,
            "No marks: the hold point shows where to aim, but you must judge it on the target."),
        entry("simple-bdc", "Simple BDC", Spec(ReticleUnits.MOA, 20.0, 40.0, 20.0, main = 0.0, posts = 14.0, unitPx = 4.0,
            bdcDrops = listOf(2.0, 4.0, 6.0, 8.0, 10.0, 12.0)), FocalPlane.SFP, 10.0,
            "Generic BDC: dots every 2 MOA below the center at 10x. Real BDC reticles differ: check the manual."),
    )
}
