package io.github.sentinel6systems.fieldmap.data

import io.github.sentinel6systems.fieldmap.share.Pending
import io.github.sentinel6systems.fieldmap.share.ShareMerge
import io.github.sentinel6systems.fieldmap.share.ShareState
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * The shapes, kept in a file of the app's own storage: the shared ones of the server (the map in
 * the browser's and those shared from here) and this device's own. The map shows them, and a
 * route that avoids a group keeps away from that group's (Routes.ask), also with no server in reach.
 */
class ShapeStore(private val file: File) {
    var shapes: List<Shape> = emptyList()
        private set

    init {
        shapes = try { if (file.isFile) read(file.readText()) else emptyList() } catch (e: Exception) { emptyList() }
    }

    fun get(id: String): Shape? = shapes.firstOrNull { it.id == id }

    /** Takes an answer of the server; `pending`: what this phone has not sent yet. Returns true when the shapes changed. */
    fun take(state: ShareState, pending: Pending = Pending()): Boolean = set(ShareMerge.shapes(shapes, state, pending))

    /** A new shape drawn here. */
    fun add(s: Shape) = set(shapes + s)

    /** One shape changed here, or gone (null). */
    fun update(id: String, to: Shape?) = set(if (to == null) shapes.filter { it.id != id } else shapes.map { if (it.id == id) to else it })

    /**
     * Another server: its shapes go with it. This device's own stay, and those it shared (made by
     * `uid`) stay as its own, as the markers do.
     */
    fun serverChanged(uid: String) = set(shapes.filter { !it.shared || it.by == uid }.map { it.copy(shared = false, feature = "", updated = "", by = "") })

    /** The name of a new shape of this kind: C1, R1, P1 and on, as on the map in the browser. */
    fun nextName(kind: String): String {
        val prefix = when (kind) { "circle" -> "C"; "rect" -> "R"; else -> "P" }
        val same = shapes.filter { it.kind == kind }
        val used = same.mapNotNull { Regex("^$prefix(\\d+)$").find(it.label)?.groupValues?.get(1)?.toIntOrNull() }.toSet()
        var n = same.size + 1
        while (n in used) n++
        return "$prefix$n"
    }

    private fun set(now: List<Shape>): Boolean {
        if (now == shapes) return false
        shapes = now
        try {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(write(now))
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        } catch (e: Exception) {}
        return true
    }

    companion object {
        /** Positions as GeoJSON has them: [lon, lat]. */
        private fun positions(points: List<Pair<Double, Double>>) = JSONArray().apply { for ((lat, lon) in points) put(JSONArray().put(lon).put(lat)) }
        private fun points(a: JSONArray?) = (0 until (a?.length() ?: 0)).mapNotNull { i -> a?.optJSONArray(i)?.let { it.optDouble(1) to it.optDouble(0) } }

        fun write(shapes: List<Shape>): String = JSONObject().put("version", 3).put("shapes", JSONArray().apply {
            for (s in shapes) put(JSONObject().put("id", s.id).put("group", s.group).put("kind", s.kind).put("label", s.label).put("color", s.color)
                .put("feature", s.feature).put("shared", s.shared).put("updated", s.updated).put("by", s.by).apply {
                    if (s.center != null) put("center", positions(listOf(s.center))).put("radius", s.radius) else put("ring", positions(s.ring))
                })
        }).toString()

        fun read(text: String): List<Shape> {
            val list = JSONObject(text).optJSONArray("shapes") ?: return emptyList()
            return (0 until list.length()).mapNotNull { i ->
                val o = list.optJSONObject(i) ?: return@mapNotNull null
                val center = points(o.optJSONArray("center")).firstOrNull()
                val kind = o.optString("kind").ifEmpty { if (center != null) "circle" else "polygon" }
                Shape(o.optString("id"), o.optString("group"), if (center == null) points(o.optJSONArray("ring")) else emptyList(), center,
                    o.optDouble("radius", 0.0), kind, o.optString("label"), o.optString("color", Palette.DEFAULT), o.optString("feature"),
                    // Before version 3 every shape here was a shared one of the server.
                    o.optBoolean("shared", true), o.optString("updated"), o.optString("by"))
                    .takeIf { it.id.isNotEmpty() && (it.center != null || it.ring.size >= 3) }
            }
        }
    }
}
