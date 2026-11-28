package io.github.sentinel6systems.fieldmap.ui

import io.github.sentinel6systems.fieldmap.geo.Arrows
import io.github.sentinel6systems.fieldmap.geo.Shapes
import org.maplibre.android.geometry.LatLng

/**
 * Drawing an arrow, circle, rectangle or polygon chosen in the Add menu (a long press on the
 * map), as on the map in the browser. The pressed spot is the first point: the arrow's start,
 * the circle's center, the rectangle's first corner, the polygon's first corner. Then each tap on
 * the map is the next one: the arrow's head, the circle's edge, the rectangle's opposite corner,
 * the polygon's next corner (Finish Shape, or a tap on its first corner, closes it). A dashed
 * line shows what there is so far. Cancel, Back or another panel drops it.
 */
class Drawer(private val a: MainActivity) {
    enum class Kind(val title: String) { ARROW("Arrow"), CIRCLE("Circle"), RECT("Rectangle"), POLYGON("Polygon") }

    var kind: Kind? = null
        private set
    /** The points so far (lat to lon). */
    private val points = ArrayList<Pair<Double, Double>>()

    val active get() = kind != null
    val canFinish get() = kind == Kind.POLYGON && Shapes.canFinish(points.size)

    fun start(k: Kind, first: Pair<Double, Double>) {
        kind = k
        points.clear()
        points += first
        a.panels.show(Screen.DRAW)
        preview()
    }

    /** What the panel says to do now, as on the map in the browser. */
    val hint: String get() = when (kind) {
        Kind.ARROW -> "Tap the map at the end of the arrow."
        Kind.CIRCLE -> "Tap the edge to set the radius."
        Kind.RECT -> "Tap the opposite corner."
        Kind.POLYGON -> if (points.size < 3) "Tap the corners of the polygon. Corners so far: ${points.size}."
            else "${points.size} corners. To finish the shape, tap the first corner or press Finish Shape."
        null -> ""
    } + " You can move and zoom the map first."

    /** A tap on the map: the next point. `onFirst`: the tap is on the polygon's first corner. */
    fun tap(at: LatLng, onFirst: Boolean) {
        val k = kind ?: return
        val p = at.latitude to at.longitude
        when (k) {
            Kind.ARROW -> { val from = points[0]; end(); a.arrow(LatLng(from.first, from.second), at) }
            Kind.CIRCLE -> {
                val c = points[0]
                val radius = Arrows.inverse(c.first, c.second, p.first, p.second).first
                if (radius < 1) return
                end()
                a.addShape("circle", center = c, radius = radius)
            }
            Kind.RECT -> {
                val ring = Shapes.rectRing(points[0], p)
                if (ring[0] == ring[2]) return
                end()
                a.addShape("rect", ring = ring)
            }
            Kind.POLYGON -> {
                if (onFirst && canFinish) { finish(); return }
                if (onFirst) return
                if (!Shapes.canAddCorner(points.size)) { a.toast("A polygon has at most ${Shapes.MAX_CORNERS} corners."); return }
                points += p
                preview()
                a.panels.rebuild(Screen.DRAW)
            }
        }
    }

    /** Finish Shape: the polygon as it is. */
    fun finish() {
        if (!canFinish) return
        val ring = points.toList()
        end()
        a.addShape("polygon", ring = ring)
    }

    /** Cancel, Back or another panel: nothing is made. */
    fun cancel() {
        if (kind == null) return
        kind = null
        points.clear()
        a.sketch(emptyList(), emptyList())
    }

    /** The first point, for a tap near it (a polygon closes there). */
    val first: Pair<Double, Double>? get() = points.firstOrNull()

    private fun end() {
        kind = null
        points.clear()
        a.sketch(emptyList(), emptyList())
    }

    /** The dots of the points so far and, for a polygon, the dashed lines between them. */
    private fun preview() {
        val ll = points.map { LatLng(it.first, it.second) }
        a.sketch(if (kind == Kind.POLYGON && ll.size >= 2) listOf(ll) else emptyList(), ll)
    }
}
